package vad.dashing.tbox.ui.launcher

import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Surface
import vad.dashing.tbox.DclLogRecorder
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

internal class VdRoundedGlRenderer(
    private val slot: VirtualDisplaySlot,
    private val onInputSurfaceReady: (surface: Surface, width: Int, height: Int) -> Unit,
    private val onError: (Throwable) -> Unit,
    private val holdFirstRealFrame: Boolean = false,
    private val onFirstRealFrameShown: (() -> Unit)? = null,
    private val onSnapshotCaptured: ((Bitmap) -> Unit)? = null,
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val glThread = HandlerThread("VdGl_${slot.name}").apply { start() }
    private val glHandler = Handler(glThread.looper)

    private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
    private var eglConfig: EGLConfig? = null
    private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var boundOutputSurface: Surface? = null

    private var currentWidth = 0
    private var currentHeight = 0
    private var cornerRadiusPx = 0f

    private var oesTexId = 0
    private var surfaceTexture: SurfaceTexture? = null
    private var vdInputSurface: Surface? = null

    private var program = 0
    private var aPosLoc = -1
    private var uTexMatrixLoc = -1
    private var uViewSizeLoc = -1
    private var uRadiusLoc = -1
    private var uTextureLoc = -1

    private val texMatrix = FloatArray(16)
    @Volatile
    private var hasReceivedFrame = false
    @Volatile
    private var hasPresentedRealFrame = !holdFirstRealFrame
    private var firstFrameAvailableAtMs = 0L
    private var hasCapturedInitialSnapshot = false
    @Volatile
    private var snapshotUpToDate = false
    @Volatile
    private var pendingTextureUpdate = false
    private var drawScheduled = false
    @Volatile
    private var outputDetached = false
    @Volatile
    private var released = false

    private var snapshotFboId = 0
    private var snapshotTexId = 0
    private var snapshotFboWidth = 0
    private var snapshotFboHeight = 0
    private var snapshotPixelBuffer: ByteBuffer? = null

    private val vertexBuffer: FloatBuffer = ByteBuffer
        .allocateDirect(QUAD_VERTICES.size * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .apply {
            put(QUAD_VERTICES)
            position(0)
        }

    private val snapshotVertexBuffer: FloatBuffer = ByteBuffer
        .allocateDirect(SNAPSHOT_QUAD_VERTICES.size * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .apply {
            put(SNAPSHOT_QUAD_VERTICES)
            position(0)
        }

    fun attachOrResize(
        outputSurface: Surface,
        width: Int,
        height: Int,
        radiusPx: Float,
        bufferWidth: Int = width,
        bufferHeight: Int = height,
        onReady: ((Int, Int) -> Unit)? = null,
    ) {
        if (released || outputDetached || !outputSurface.isValid || width <= 0 || height <= 0) return
        val targetBufW = bufferWidth.coerceAtLeast(1)
        val targetBufH = bufferHeight.coerceAtLeast(1)
        glHandler.post {
            if (released || outputDetached || !outputSurface.isValid) return@post
            try {
                val firstInit = eglContext == EGL14.EGL_NO_CONTEXT
                currentWidth = width
                currentHeight = height
                cornerRadiusPx = radiusPx

                if (firstInit) {
                    initEglAndGl(outputSurface, width, height, targetBufW, targetBufH)
                    val inputSurface = vdInputSurface ?: return@post
                    mainHandler.post {
                        if (!released && !outputDetached) {
                            onInputSurfaceReady(inputSurface, targetBufW, targetBufH)
                        }
                    }
                } else {
                    ensureWindowSurfaceMatches(outputSurface, width, height)
                    surfaceTexture?.setDefaultBufferSize(targetBufW, targetBufH)
                    scheduleDrawLocked()
                    if (onReady != null) {
                        mainHandler.post {
                            if (!released && !outputDetached) {
                                onReady(targetBufW, targetBufH)
                            }
                        }
                    }
                }
            } catch (t: Throwable) {
                Log.e(TAG, "EGL/GL error on slot=$slot: ${t.message}", t)
                DclLogRecorder.log("VD_GL", "ERROR slot=$slot: ${t.message}")
                mainHandler.post { onError(t) }
            }
        }
    }

    fun updateCornerRadius(radiusPx: Float) {
        if (released || outputDetached) return
        glHandler.post {
            if (released || outputDetached || cornerRadiusPx == radiusPx) return@post
            cornerRadiusPx = radiusPx
            if (eglSurface != EGL14.EGL_NO_SURFACE) {
                scheduleDrawLocked()
            }
        }
    }

    /**
     * Synchronously captures the latest real frame into [onSnapshotCaptured] via the offscreen
     * FBO without touching or clearing the live window surface.
     */
    fun captureSnapshotBlocking(timeoutMs: Long = SNAPSHOT_CAPTURE_TIMEOUT_MS): Boolean {
        if (onSnapshotCaptured == null || released || outputDetached) return false
        if (!hasReceivedFrame || !hasPresentedRealFrame) return false
        if (snapshotUpToDate && !pendingTextureUpdate) return true
        val captured = AtomicBoolean(false)
        val latch = CountDownLatch(1)
        val posted = glHandler.post {
            try {
                if (released || outputDetached || !hasReceivedFrame || !hasPresentedRealFrame) {
                    return@post
                }
                if (eglDisplay != EGL14.EGL_NO_DISPLAY &&
                    eglContext != EGL14.EGL_NO_CONTEXT &&
                    eglSurface != EGL14.EGL_NO_SURFACE &&
                    currentWidth > 0 &&
                    currentHeight > 0
                ) {
                    runCatching {
                        if (EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) {
                            if (pendingTextureUpdate) {
                                pendingTextureUpdate = false
                                runCatching {
                                    surfaceTexture?.updateTexImage()
                                    surfaceTexture?.getTransformMatrix(texMatrix)
                                    hasReceivedFrame = true
                                    snapshotUpToDate = false
                                }
                            }
                            if (snapshotUpToDate) {
                                captured.set(true)
                            } else if (captureSnapshotLocked(
                                    viewW = currentWidth,
                                    viewH = currentHeight,
                                    requireNonBlack = true,
                                )
                            ) {
                                snapshotUpToDate = true
                                hasCapturedInitialSnapshot = true
                                captured.set(true)
                            }
                        }
                    }
                }
            } finally {
                latch.countDown()
            }
        }
        if (posted) {
            runCatching { latch.await(timeoutMs, TimeUnit.MILLISECONDS) }
        }
        return captured.get()
    }

    /**
     * Synchronously detaches the EGL window surface from the dying SurfaceView's SurfaceHolder
     * while keeping the OES [surfaceTexture] alive until VdAgent finishes `setSurface(null)`.
     */
    fun detachOutputSurfaceBlocking(timeoutMs: Long = 500L) {
        outputDetached = true
        if (released) return
        val latch = CountDownLatch(1)
        val posted = glHandler.post {
            try {
                surfaceTexture?.setOnFrameAvailableListener(null)
                if (eglDisplay != EGL14.EGL_NO_DISPLAY &&
                    eglContext != EGL14.EGL_NO_CONTEXT &&
                    eglSurface != EGL14.EGL_NO_SURFACE &&
                    currentWidth > 0 &&
                    currentHeight > 0
                ) {
                    runCatching {
                        if (EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) {
                            if (onSnapshotCaptured != null && hasReceivedFrame && hasPresentedRealFrame) {
                                val hadPendingUpdate = pendingTextureUpdate
                                if (pendingTextureUpdate) {
                                    pendingTextureUpdate = false
                                    runCatching {
                                        surfaceTexture?.updateTexImage()
                                        surfaceTexture?.getTransformMatrix(texMatrix)
                                        snapshotUpToDate = false
                                    }
                                }
                                if (hadPendingUpdate || !snapshotUpToDate) {
                                    runCatching {
                                        if (captureSnapshotLocked(
                                                viewW = currentWidth,
                                                viewH = currentHeight,
                                                requireNonBlack = true,
                                            )
                                        ) {
                                            snapshotUpToDate = true
                                        }
                                    }
                                }
                            }
                            clearTransparentAndSwap(currentWidth, currentHeight)
                        }
                    }
                }
                destroyWindowSurface()
            } finally {
                latch.countDown()
            }
        }
        if (posted) {
            runCatching { latch.await(timeoutMs, TimeUnit.MILLISECONDS) }
        }
    }

    fun releaseAsync() {
        if (released) return
        released = true
        outputDetached = true
        val posted = glHandler.post {
            try {
                releaseInternal()
            } finally {
                runCatching { glThread.quitSafely() }
            }
        }
        if (!posted) {
            runCatching { glThread.quitSafely() }
        }
    }

    fun releaseBlocking(timeoutMs: Long = 1000L) {
        if (released) return
        released = true
        outputDetached = true
        val latch = CountDownLatch(1)
        val posted = glHandler.post {
            try {
                releaseInternal()
            } finally {
                latch.countDown()
            }
        }
        if (posted) {
            runCatching { latch.await(timeoutMs, TimeUnit.MILLISECONDS) }
        }
        runCatching { glThread.quitSafely() }
    }

    private fun initEglAndGl(
        outputSurface: Surface,
        width: Int,
        height: Int,
        bufferWidth: Int = width,
        bufferHeight: Int = height,
    ) {
        val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        check(display != EGL14.EGL_NO_DISPLAY) { "eglGetDisplay failed" }
        val version = IntArray(2)
        check(EGL14.eglInitialize(display, version, 0, version, 1)) {
            "eglInitialize failed: 0x${Integer.toHexString(EGL14.eglGetError())}"
        }
        eglDisplay = display

        val configAttribs = intArrayOf(
            EGL14.EGL_RED_SIZE, 8,
            EGL14.EGL_GREEN_SIZE, 8,
            EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
            EGL14.EGL_NONE,
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val numConfigs = IntArray(1)
        check(
            EGL14.eglChooseConfig(display, configAttribs, 0, configs, 0, 1, numConfigs, 0) &&
                numConfigs[0] > 0 &&
                configs[0] != null,
        ) {
            "eglChooseConfig RGBA8888 failed: 0x${Integer.toHexString(EGL14.eglGetError())}"
        }
        val config = configs[0]!!
        eglConfig = config

        val ctxAttribs = intArrayOf(
            EGL14.EGL_CONTEXT_CLIENT_VERSION, 2,
            EGL14.EGL_NONE,
        )
        val context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, ctxAttribs, 0)
        check(context != EGL14.EGL_NO_CONTEXT) {
            "eglCreateContext failed: 0x${Integer.toHexString(EGL14.eglGetError())}"
        }
        eglContext = context

        createWindowSurface(outputSurface)

        program = createProgram(VERTEX_SHADER, FRAGMENT_SHADER)
        aPosLoc = GLES20.glGetAttribLocation(program, "aPosition")
        uTexMatrixLoc = GLES20.glGetUniformLocation(program, "uTexMatrix")
        uViewSizeLoc = GLES20.glGetUniformLocation(program, "uViewSize")
        uRadiusLoc = GLES20.glGetUniformLocation(program, "uRadius")
        uTextureLoc = GLES20.glGetUniformLocation(program, "uTexture")

        val textures = IntArray(1)
        GLES20.glGenTextures(1, textures, 0)
        oesTexId = textures[0]
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTexId)
        GLES20.glTexParameteri(
            GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
            GLES20.GL_TEXTURE_MIN_FILTER,
            GLES20.GL_LINEAR,
        )
        GLES20.glTexParameteri(
            GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
            GLES20.GL_TEXTURE_MAG_FILTER,
            GLES20.GL_LINEAR,
        )
        GLES20.glTexParameteri(
            GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
            GLES20.GL_TEXTURE_WRAP_S,
            GLES20.GL_CLAMP_TO_EDGE,
        )
        GLES20.glTexParameteri(
            GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
            GLES20.GL_TEXTURE_WRAP_T,
            GLES20.GL_CLAMP_TO_EDGE,
        )

        val st = SurfaceTexture(oesTexId).apply {
            setDefaultBufferSize(bufferWidth, bufferHeight)
            setOnFrameAvailableListener(
                {
                    if (!released && !outputDetached) {
                        pendingTextureUpdate = true
                        scheduleDrawLocked()
                    }
                },
                glHandler,
            )
        }
        surfaceTexture = st
        vdInputSurface = Surface(st)

        // Clear to transparent immediately so no uninitialized buffer is visible before first frame.
        clearTransparentAndSwap(width, height)
    }

    private fun ensureWindowSurfaceMatches(outputSurface: Surface, width: Int, height: Int) {
        val surfaceChanged = boundOutputSurface !== outputSurface
        var sizeMismatch = false
        if (!surfaceChanged && eglSurface != EGL14.EGL_NO_SURFACE) {
            val eglW = IntArray(1)
            val eglH = IntArray(1)
            EGL14.eglQuerySurface(eglDisplay, eglSurface, EGL14.EGL_WIDTH, eglW, 0)
            EGL14.eglQuerySurface(eglDisplay, eglSurface, EGL14.EGL_HEIGHT, eglH, 0)
            sizeMismatch = eglW[0] != width || eglH[0] != height
        }
        if (surfaceChanged || sizeMismatch || eglSurface == EGL14.EGL_NO_SURFACE) {
            destroyWindowSurface()
            createWindowSurface(outputSurface)
        }
    }

    private fun createWindowSurface(outputSurface: Surface) {
        val config = eglConfig ?: return
        val surfAttribs = intArrayOf(EGL14.EGL_NONE)
        val surface = EGL14.eglCreateWindowSurface(eglDisplay, config, outputSurface, surfAttribs, 0)
        check(surface != EGL14.EGL_NO_SURFACE) {
            "eglCreateWindowSurface failed: 0x${Integer.toHexString(EGL14.eglGetError())}"
        }
        check(EGL14.eglMakeCurrent(eglDisplay, surface, surface, eglContext)) {
            "eglMakeCurrent failed: 0x${Integer.toHexString(EGL14.eglGetError())}"
        }
        eglSurface = surface
        boundOutputSurface = outputSurface
    }

    private fun destroyWindowSurface() {
        if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
            EGL14.eglMakeCurrent(
                eglDisplay,
                EGL14.EGL_NO_SURFACE,
                EGL14.EGL_NO_SURFACE,
                EGL14.EGL_NO_CONTEXT,
            )
            if (eglSurface != EGL14.EGL_NO_SURFACE) {
                EGL14.eglDestroySurface(eglDisplay, eglSurface)
            }
        }
        eglSurface = EGL14.EGL_NO_SURFACE
        boundOutputSurface = null
    }

    private fun scheduleDrawLocked() {
        if (released || outputDetached || drawScheduled) return
        drawScheduled = true
        glHandler.post(drawRunnable)
    }

    private val drawRunnable = Runnable {
        drawScheduled = false
        if (!released && !outputDetached) {
            drawFrame()
        }
    }

    private fun drawFrame() {
        val st = surfaceTexture ?: return
        if (eglDisplay == EGL14.EGL_NO_DISPLAY || eglSurface == EGL14.EGL_NO_SURFACE) return

        if (pendingTextureUpdate) {
            pendingTextureUpdate = false
            runCatching {
                st.updateTexImage()
                st.getTransformMatrix(texMatrix)
                hasReceivedFrame = true
                snapshotUpToDate = false
            }
        }

        val w = currentWidth
        val h = currentHeight
        if (w <= 0 || h <= 0) return

        if (!hasReceivedFrame) {
            clearTransparentAndSwap(w, h)
            return
        }

        val nowMs = SystemClock.elapsedRealtime()
        if (holdFirstRealFrame && !hasPresentedRealFrame) {
            if (firstFrameAvailableAtMs == 0L) {
                firstFrameAvailableAtMs = nowMs
            }
            val probeBuf = runCatching {
                renderOesToFboAndReadPixels(PROBE_SIZE, PROBE_SIZE)
            }.getOrNull()
            val isNonBlack = probeBuf == null || isRgbaBufferNonBlack(
                rgbaBuffer = probeBuf,
                pixelCount = PROBE_SIZE * PROBE_SIZE,
                sampleStep = 1,
            )
            val graceElapsed = nowMs - firstFrameAvailableAtMs >= FIRST_REAL_FRAME_BLACK_GRACE_MS
            if (!isNonBlack && !graceElapsed) {
                clearTransparentAndSwap(w, h)
                return
            }
            hasPresentedRealFrame = true
            onFirstRealFrameShown?.let { cb -> mainHandler.post(cb) }
        }

        GLES20.glViewport(0, 0, w, h)
        GLES20.glDisable(GLES20.GL_BLEND)
        GLES20.glClearColor(0f, 0f, 0f, 0f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)

        GLES20.glUseProgram(program)

        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTexId)
        GLES20.glUniform1i(uTextureLoc, 0)

        GLES20.glUniformMatrix4fv(uTexMatrixLoc, 1, false, texMatrix, 0)
        GLES20.glUniform2f(uViewSizeLoc, w.toFloat(), h.toFloat())
        GLES20.glUniform1f(uRadiusLoc, cornerRadiusPx)

        vertexBuffer.position(0)
        GLES20.glEnableVertexAttribArray(aPosLoc)
        GLES20.glVertexAttribPointer(aPosLoc, 4, GLES20.GL_FLOAT, false, 4 * 4, vertexBuffer)

        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

        GLES20.glDisableVertexAttribArray(aPosLoc)
        EGL14.eglSwapBuffers(eglDisplay, eglSurface)

        if (onSnapshotCaptured != null &&
            hasPresentedRealFrame &&
            !hasCapturedInitialSnapshot
        ) {
            runCatching {
                if (captureSnapshotLocked(
                        viewW = w,
                        viewH = h,
                        requireNonBlack = true,
                    )
                ) {
                    hasCapturedInitialSnapshot = true
                    snapshotUpToDate = true
                }
            }
        }
    }

    private fun renderOesToFboAndReadPixels(targetW: Int, targetH: Int): ByteBuffer? {
        if (targetW <= 0 || targetH <= 0 || program == 0 || oesTexId == 0) return null
        if (snapshotFboId == 0) {
            val fbos = IntArray(1)
            GLES20.glGenFramebuffers(1, fbos, 0)
            snapshotFboId = fbos[0]
            if (snapshotFboId == 0) return null
        }
        if (snapshotTexId == 0) {
            val texs = IntArray(1)
            GLES20.glGenTextures(1, texs, 0)
            snapshotTexId = texs[0]
            if (snapshotTexId == 0) return null
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, snapshotTexId)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        }
        return try {
            if (snapshotFboWidth != targetW || snapshotFboHeight != targetH) {
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, snapshotTexId)
                GLES20.glTexImage2D(
                    GLES20.GL_TEXTURE_2D,
                    0,
                    GLES20.GL_RGBA,
                    targetW,
                    targetH,
                    0,
                    GLES20.GL_RGBA,
                    GLES20.GL_UNSIGNED_BYTE,
                    null,
                )
                GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, snapshotFboId)
                GLES20.glFramebufferTexture2D(
                    GLES20.GL_FRAMEBUFFER,
                    GLES20.GL_COLOR_ATTACHMENT0,
                    GLES20.GL_TEXTURE_2D,
                    snapshotTexId,
                    0,
                )
                val status = GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER)
                if (status != GLES20.GL_FRAMEBUFFER_COMPLETE) {
                    snapshotFboWidth = 0
                    snapshotFboHeight = 0
                    return null
                }
                snapshotFboWidth = targetW
                snapshotFboHeight = targetH
            } else {
                GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, snapshotFboId)
            }

            GLES20.glViewport(0, 0, targetW, targetH)
            GLES20.glDisable(GLES20.GL_BLEND)
            GLES20.glClearColor(0f, 0f, 0f, 1f)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)

            GLES20.glUseProgram(program)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTexId)
            GLES20.glUniform1i(uTextureLoc, 0)

            GLES20.glUniformMatrix4fv(uTexMatrixLoc, 1, false, texMatrix, 0)
            GLES20.glUniform2f(uViewSizeLoc, targetW.toFloat(), targetH.toFloat())
            GLES20.glUniform1f(uRadiusLoc, 0f)

            snapshotVertexBuffer.position(0)
            GLES20.glEnableVertexAttribArray(aPosLoc)
            GLES20.glVertexAttribPointer(aPosLoc, 4, GLES20.GL_FLOAT, false, 4 * 4, snapshotVertexBuffer)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            GLES20.glDisableVertexAttribArray(aPosLoc)

            val neededBytes = targetW * targetH * 4
            val buf = snapshotPixelBuffer?.takeIf { it.capacity() >= neededBytes }
                ?: ByteBuffer.allocateDirect(neededBytes).order(ByteOrder.nativeOrder()).also {
                    snapshotPixelBuffer = it
                }
            buf.clear()
            GLES20.glPixelStorei(GLES20.GL_PACK_ALIGNMENT, 1)
            GLES20.glReadPixels(0, 0, targetW, targetH, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, buf)
            buf.rewind()
            buf
        } finally {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
        }
    }

    private fun captureSnapshotLocked(
        viewW: Int,
        viewH: Int,
        requireNonBlack: Boolean,
    ): Boolean {
        val callback = onSnapshotCaptured ?: return false
        val (snapW, snapH) = computeProgramWindowSnapshotDimensions(viewW, viewH, SNAPSHOT_MAX_DIM)
        if (snapW <= 0 || snapH <= 0) return false
        val buf = renderOesToFboAndReadPixels(snapW, snapH) ?: return false
        if (requireNonBlack && !isRgbaBufferNonBlack(buf, snapW * snapH, sampleStep = 16)) {
            return false
        }
        buf.rewind()
        val bitmap = Bitmap.createBitmap(snapW, snapH, Bitmap.Config.ARGB_8888)
        bitmap.copyPixelsFromBuffer(buf)
        callback(bitmap)
        return true
    }

    private fun clearTransparentAndSwap(w: Int, h: Int) {
        if (eglDisplay == EGL14.EGL_NO_DISPLAY || eglSurface == EGL14.EGL_NO_SURFACE) return
        GLES20.glViewport(0, 0, w, h)
        GLES20.glDisable(GLES20.GL_BLEND)
        GLES20.glClearColor(0f, 0f, 0f, 0f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        EGL14.eglSwapBuffers(eglDisplay, eglSurface)
    }

    private fun releaseInternal() {
        surfaceTexture?.setOnFrameAvailableListener(null)

        if (eglDisplay != EGL14.EGL_NO_DISPLAY &&
            eglContext != EGL14.EGL_NO_CONTEXT &&
            eglSurface != EGL14.EGL_NO_SURFACE
        ) {
            if (EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) {
                if (snapshotFboId != 0) {
                    GLES20.glDeleteFramebuffers(1, intArrayOf(snapshotFboId), 0)
                    snapshotFboId = 0
                }
                if (snapshotTexId != 0) {
                    GLES20.glDeleteTextures(1, intArrayOf(snapshotTexId), 0)
                    snapshotTexId = 0
                }
                if (program != 0) {
                    GLES20.glDeleteProgram(program)
                    program = 0
                }
                if (oesTexId != 0) {
                    GLES20.glDeleteTextures(1, intArrayOf(oesTexId), 0)
                    oesTexId = 0
                }
            }
        } else {
            snapshotFboId = 0
            snapshotTexId = 0
            program = 0
            oesTexId = 0
        }
        snapshotFboWidth = 0
        snapshotFboHeight = 0
        snapshotPixelBuffer = null

        destroyWindowSurface()

        if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
            if (eglContext != EGL14.EGL_NO_CONTEXT) {
                EGL14.eglDestroyContext(eglDisplay, eglContext)
                eglContext = EGL14.EGL_NO_CONTEXT
            }
            EGL14.eglTerminate(eglDisplay)
            eglDisplay = EGL14.EGL_NO_DISPLAY
        }
        eglConfig = null

        runCatching { surfaceTexture?.release() }
        surfaceTexture = null
        // vdInputSurface ownership belongs to LauncherVirtualDisplayManager.detachSurfaceIfMatches().
        vdInputSurface = null
    }

    private fun createProgram(vertexSource: String, fragmentSource: String): Int {
        val vs = compileShader(GLES20.GL_VERTEX_SHADER, vertexSource)
        val fs = compileShader(GLES20.GL_FRAGMENT_SHADER, fragmentSource)
        val prog = GLES20.glCreateProgram()
        check(prog != 0) { "glCreateProgram failed" }
        GLES20.glAttachShader(prog, vs)
        GLES20.glAttachShader(prog, fs)
        GLES20.glLinkProgram(prog)
        val linkStatus = IntArray(1)
        GLES20.glGetProgramiv(prog, GLES20.GL_LINK_STATUS, linkStatus, 0)
        if (linkStatus[0] != GLES20.GL_TRUE) {
            val info = GLES20.glGetProgramInfoLog(prog)
            GLES20.glDeleteProgram(prog)
            GLES20.glDeleteShader(vs)
            GLES20.glDeleteShader(fs)
            error("glLinkProgram failed: $info")
        }
        GLES20.glDeleteShader(vs)
        GLES20.glDeleteShader(fs)
        return prog
    }

    private fun compileShader(type: Int, source: String): Int {
        val shader = GLES20.glCreateShader(type)
        check(shader != 0) { "glCreateShader($type) failed" }
        GLES20.glShaderSource(shader, source)
        GLES20.glCompileShader(shader)
        val compileStatus = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, compileStatus, 0)
        if (compileStatus[0] != GLES20.GL_TRUE) {
            val info = GLES20.glGetShaderInfoLog(shader)
            GLES20.glDeleteShader(shader)
            error("glCompileShader($type) failed: $info")
        }
        return shader
    }

    companion object {
        private const val TAG = "VdRoundedGlRenderer"
        private const val PROBE_SIZE = 32
        private const val SNAPSHOT_MAX_DIM = 480
        private const val SNAPSHOT_CAPTURE_TIMEOUT_MS = 150L
        private const val FIRST_REAL_FRAME_BLACK_GRACE_MS = 2_000L

        private val QUAD_VERTICES = floatArrayOf(
            -1f, -1f, 0f, 0f,
            1f, -1f, 1f, 0f,
            -1f, 1f, 0f, 1f,
            1f, 1f, 1f, 1f,
        )

        // Vertically flipped texture coords so glReadPixels (bottom-up) yields a top-down Android Bitmap.
        private val SNAPSHOT_QUAD_VERTICES = floatArrayOf(
            -1f, -1f, 0f, 1f,
            1f, -1f, 1f, 1f,
            -1f, 1f, 0f, 0f,
            1f, 1f, 1f, 0f,
        )

        private const val VERTEX_SHADER = """
            attribute vec4 aPosition;
            uniform mat4 uTexMatrix;
            uniform vec2 uViewSize;
            varying vec2 vTexCoord;
            varying vec2 vViewPos;
            void main() {
                gl_Position = vec4(aPosition.xy, 0.0, 1.0);
                vTexCoord = (uTexMatrix * vec4(aPosition.zw, 0.0, 1.0)).xy;
                vViewPos = aPosition.zw * uViewSize;
            }
        """

        private const val FRAGMENT_SHADER = """
            #extension GL_OES_EGL_image_external : require
            #ifdef GL_FRAGMENT_PRECISION_HIGH
            precision highp float;
            #else
            precision mediump float;
            #endif
            uniform samplerExternalOES uTexture;
            uniform vec2 uViewSize;
            uniform float uRadius;
            varying vec2 vTexCoord;
            varying vec2 vViewPos;

            float roundedBoxSdf(vec2 p, vec2 halfSize, float r) {
                vec2 q = abs(p) - halfSize + r;
                return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - r;
            }

            void main() {
                vec4 texColor = texture2D(uTexture, vTexCoord);
                if (uRadius <= 0.5) {
                    gl_FragColor = vec4(texColor.rgb, 1.0);
                    return;
                }
                vec2 halfSize = uViewSize * 0.5;
                float r = min(uRadius, min(halfSize.x, halfSize.y));
                float dist = roundedBoxSdf(vViewPos - halfSize, halfSize, r);
                float alpha = 1.0 - smoothstep(-1.0, 0.0, dist);
                gl_FragColor = vec4(texColor.rgb * alpha, alpha);
            }
        """
    }
}
