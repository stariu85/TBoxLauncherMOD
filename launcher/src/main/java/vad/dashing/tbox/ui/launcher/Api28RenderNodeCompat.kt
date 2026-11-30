package vad.dashing.tbox.ui.launcher

import android.content.Context
import android.os.Build
import android.provider.Settings
import android.util.Log
import android.view.View
import android.view.ViewGroup
import java.lang.reflect.Method
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Unblocks Compose's `GraphicsLayerV23` (`android.view.RenderNode` / `DisplayListCanvas`) on
 * Android 9 (API 28) when the app targets SDK 28+.
 *
 * Background:
 * - On Android 10+ (API 29+), Jetpack Compose uses public `android.graphics.RenderNode`
 *   (`GraphicsLayerV29`).
 * - On Android 9 (API 28), Compose falls back to `GraphicsLayerV23`, which probes hidden
 *   `android.view.RenderNode` & `android.view.DisplayListCanvas` methods (including
 *   `getAmbientShadowColor` / `setAmbientShadowColor`).
 * - Android 9 hidden-API restrictions block those methods for apps targeting API 28+, forcing
 *   `AndroidGraphicsContext` onto `GraphicsViewLayer`.
 * - Every `GraphicsViewLayer.record()` toggles `viewLayer.visibility = INVISIBLE -> VISIBLE`
 *   inside `AndroidComposeView.dispatchDraw()`, which causes `ViewRootImpl` on API 28 to schedule
 *   a phantom `CALLBACK_INPUT` + `CALLBACK_TRAVERSAL` + `RenderThread::DrawFrame` on the very
 *   next VSYNC (~16.7 ms later) — doubling the real frame rate (15 FPS -> 30 FPS, 27 FPS -> 53 FPS).
 *
 * Exempting only the three RenderNode/Canvas prefixes via `VMRuntime.setHiddenApiExemptions`
 * before the first `ComposeView` is created lets Compose use native `RenderNode` display lists
 * on API 28 without `ViewLayer` visibility toggling. Completely no-op on API != 28.
 */
internal object Api28RenderNodeCompat {
    private const val TAG = "Api28RenderNodeCompat"
    private const val SETTING_HIDDEN_API_EXEMPTIONS = "hidden_api_blacklist_exemptions"

    internal val RENDER_NODE_EXEMPTION_PREFIXES: List<String> = listOf(
        "Landroid/view/RenderNode;",
        "Landroid/view/DisplayListCanvas;",
        "Landroid/graphics/Canvas;",
    )

    private data class InstallState(
        val sdkInt: Int = Build.VERSION.SDK_INT,
        val enabledByUser: Boolean = false,
        val installRequested: Boolean = false,
        val exemptionsApplied: Boolean = false,
        val renderNodeCallsVerified: Boolean = false,
        val prefixes: List<String> = emptyList(),
        val error: String? = null,
    )

    private val installed = AtomicBoolean(false)

    @Volatile
    private var installState = InstallState()

    internal fun shouldApplyRenderNodeExemption(
        sdkInt: Int,
        enabledByUser: Boolean = true,
    ): Boolean = enabledByUser && sdkInt == Build.VERSION_CODES.P

    private fun isEnabledByConfig(context: Context): Boolean = runCatching {
        LauncherFirstInstallDefaults.ensureApi28RenderNodeCompatMigration(context)
        LauncherAppConfigStore.experimentalEnableApi28RenderNodeCompat(context)
    }.getOrDefault(true)

    internal fun mergeExemptionPrefixes(
        existingRaw: String?,
        required: List<String> = RENDER_NODE_EXEMPTION_PREFIXES,
    ): Array<String> {
        val merged = LinkedHashSet<String>()
        if (!existingRaw.isNullOrBlank()) {
            for (token in existingRaw.split(',')) {
                val trimmed = token.trim()
                if (trimmed.isNotEmpty()) {
                    merged.add(trimmed)
                }
            }
        }
        if ("L" !in merged && "*" !in merged) {
            merged.addAll(required)
        }
        return merged.toTypedArray()
    }

    fun installIfNeeded(
        context: Context,
        sdkInt: Int = Build.VERSION.SDK_INT,
        enabledByUser: Boolean = isEnabledByConfig(context),
    ): Boolean {
        if (!installed.get()) {
            installState = InstallState(
                sdkInt = sdkInt,
                enabledByUser = enabledByUser,
                installRequested = true,
            )
        }
        if (sdkInt == Build.VERSION_CODES.P && !enabledByUser) {
            Log.i(TAG, "Skipped API 28 RenderNode hidden-API exemption (disabled in settings)")
            return false
        }
        if (!shouldApplyRenderNodeExemption(sdkInt, enabledByUser)) return false
        if (!installed.compareAndSet(false, true)) {
            return installState.exemptionsApplied && installState.renderNodeCallsVerified
        }

        val existingRaw = runCatching {
            Settings.Global.getString(context.contentResolver, SETTING_HIDDEN_API_EXEMPTIONS)
        }.getOrNull()
        val prefixes = mergeExemptionPrefixes(existingRaw)
        installState = installState.copy(prefixes = prefixes.toList())

        val exempted = runCatching {
            val classArrayType = emptyArray<Class<*>>().javaClass
            val stringArrayType = emptyArray<String>().javaClass
            val forName = Class::class.java.getDeclaredMethod("forName", String::class.java)
            val getDeclaredMethod = Class::class.java.getDeclaredMethod(
                "getDeclaredMethod",
                String::class.java,
                classArrayType,
            )
            val vmRuntimeClass = forName.invoke(null, "dalvik.system.VMRuntime") as Class<*>
            val getRuntime = getDeclaredMethod.invoke(
                vmRuntimeClass,
                "getRuntime",
                emptyArray<Class<*>>(),
            ) as Method
            val setHiddenApiExemptions = getDeclaredMethod.invoke(
                vmRuntimeClass,
                "setHiddenApiExemptions",
                arrayOf<Class<*>>(stringArrayType),
            ) as Method
            val vmRuntime = getRuntime.invoke(null)
            setHiddenApiExemptions.invoke(vmRuntime, prefixes)
            true
        }.onFailure { error ->
            installState = installState.copy(error = error.toString())
            Log.w(TAG, "Failed to install API 28 RenderNode hidden-API exemption: ${error.message}")
        }.getOrDefault(false)

        installState = installState.copy(exemptionsApplied = exempted)
        if (!exempted) return false

        val verified = verifyRenderNodeAccess()
        installState = installState.copy(renderNodeCallsVerified = verified)
        Log.i(
            TAG,
            "Installed API 28 RenderNode hidden-API exemption (verified=$verified, prefixes=${prefixes.joinToString(",")})",
        )
        return verified
    }

    @Suppress("PrivateApi", "DiscouragedPrivateApi")
    private fun verifyRenderNodeAccess(): Boolean = runCatching {
        val renderNodeClass = Class.forName("android.view.RenderNode")
        val createRenderNode = renderNodeClass.getDeclaredMethod(
            "create",
            String::class.java,
            View::class.java,
        )
        val renderNode = createRenderNode.invoke(null, "Api28RenderNodeCompatProbe", null)
            ?: error("RenderNode.create returned null")
        val getAmbientShadowColor = renderNodeClass.getDeclaredMethod("getAmbientShadowColor")
        val setAmbientShadowColor = renderNodeClass.getDeclaredMethod(
            "setAmbientShadowColor",
            Int::class.javaPrimitiveType,
        )
        val ambientShadowColor = getAmbientShadowColor.invoke(renderNode) as Int
        setAmbientShadowColor.invoke(renderNode, ambientShadowColor)
        val scaleX = renderNodeClass.getDeclaredMethod("getScaleX").invoke(renderNode) as Float
        renderNodeClass.getDeclaredMethod("setScaleX", Float::class.javaPrimitiveType)
            .invoke(renderNode, scaleX)
        val displayListCanvasClass = Class.forName("android.view.DisplayListCanvas")
        displayListCanvasClass.getDeclaredMethod("drawRenderNode", renderNodeClass)
        true
    }.onFailure { error ->
        installState = installState.copy(error = error.toString())
        Log.w(TAG, "API 28 RenderNode access verification failed: ${error.message}")
    }.getOrDefault(false)

    internal fun logDiagnostics(root: View? = null) {
        val state = installState
        val viewLayers = root?.let(::observeViewLayers)
        val backend = when {
            viewLayers == null -> "NOT_MEASURED"
            viewLayers.containers > 0 || viewLayers.views > 0 -> "GRAPHICS_VIEW_LAYER_OBSERVED"
            state.renderNodeCallsVerified -> "NATIVE_ACCESS_VERIFIED_NO_VIEW_FALLBACK"
            else -> "NO_VIEW_FALLBACK_OBSERVED"
        }
        vad.dashing.tbox.DclLogRecorder.log(
            "RenderNodeCompat",
            buildString(384) {
                append("API28_COMPAT sdk=")
                append(state.sdkInt)
                append(" enabled=")
                append(state.enabledByUser)
                append(" installRequested=")
                append(state.installRequested)
                append(" exemptionsApplied=")
                append(state.exemptionsApplied)
                append(" renderNodeCallsVerified=")
                append(state.renderNodeCallsVerified)
                append(" backend=")
                append(backend)
                append(" viewLayerContainers=")
                append(viewLayers?.containers ?: -1)
                append(" viewLayers=")
                append(viewLayers?.views ?: -1)
                append(" prefixes=")
                append(state.prefixes.joinToString(","))
                append(" error=")
                append(state.error?.replace('\n', ' ') ?: "none")
            },
        )
    }

    private data class ViewLayerObservation(val containers: Int, val views: Int)

    private fun observeViewLayers(root: View): ViewLayerObservation {
        var containers = 0
        var views = 0
        val pending = ArrayDeque<View>()
        pending.add(root)
        while (pending.isNotEmpty()) {
            val view = pending.removeFirst()
            val classNames = generateSequence(view.javaClass as Class<*>) { it.superclass }
                .map { it.simpleName }
                .toList()
            if ("ViewLayerContainer" in classNames || "DrawChildContainer" in classNames) {
                containers++
            }
            if ("ViewLayer" in classNames) {
                views++
            }
            if (view is ViewGroup) {
                for (index in 0 until view.childCount) {
                    pending.add(view.getChildAt(index))
                }
            }
        }
        return ViewLayerObservation(containers, views)
    }
}
