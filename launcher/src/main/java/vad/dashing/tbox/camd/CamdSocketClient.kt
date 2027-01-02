package vad.dashing.tbox.camd

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import vad.dashing.tbox.PackagePresenceCache
import java.io.IOException
import java.net.ConnectException
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.resume

/**
 * Representation of a preset exposed by the Camd service (camd >= 0.5.0).
 *
 * @param cameraId camera id associated with this preset (e.g. 0, 1, 3, 4, 5, 8, 9)
 * @param name preset name (e.g. "full_left", "left_top", "left_bottom", "full_front", etc.)
 * @param isBuiltin true if builtin preset in Camd, false if created by user in Camd UI
 */
data class CamdPreset(
    val cameraId: Int,
    val name: String,
    val isBuiltin: Boolean,
)

sealed class CamdConnectionStatus {
    data object NotInstalled : CamdConnectionStatus()
    data class Connected(
        val openWindows: List<Int>,
        val avmState: String,
        val keepAvm: Boolean,
        val rawStatus: String,
        val presets: List<CamdPreset> = emptyList(),
        val recEnabled: Boolean = false,
        val recActive: Boolean = false,
        val recSos: Boolean = false,
        val recSegSeconds: Int? = null,
    ) : CamdConnectionStatus()
    data class NoConnection(val errorMessage: String) : CamdConnectionStatus()

    fun resolveRecIndicatorState(): CamdRecIndicatorState {
        val connected = this as? Connected ?: return CamdRecIndicatorState.OFF
        return when {
            connected.recActive -> CamdRecIndicatorState.ACTIVE
            connected.recEnabled -> CamdRecIndicatorState.STANDBY
            else -> CamdRecIndicatorState.OFF
        }
    }
}

/**
 * Three-state visual representation for the DVR REC indicator:
 * - [ACTIVE]: recording is actively writing (`rec_active=1`) -> red
 * - [STANDBY]: recorder master switch is enabled, but not actively recording (`rec_enabled=1`, `rec_active=0`) -> blue
 * - [OFF]: recorder is disabled or disconnected -> idle/muted
 */
enum class CamdRecIndicatorState {
    OFF,
    STANDBY,
    ACTIVE,
}

/**
 * Metadata for a single JPEG frame returned by `SNAP` (camd >= 0.9.24).
 */
data class CamdShot(
    val path: String,
    val bytes: Long,
    val width: Int,
    val height: Int,
    val timestampMs: Long,
)

/**
 * Parsed response from `SNAP` (camd >= 0.9.24).
 */
sealed class CamdSnapResult {
    data class Shot(
        val reqId: Int?,
        val input: Int?,
        val total: Int,
        val ttlSeconds: Int?,
        val shots: List<CamdShot>,
        val rawResponse: String,
    ) : CamdSnapResult()

    data class Partial(
        val reqId: Int?,
        val input: Int?,
        val total: Int,
        val ttlSeconds: Int?,
        val errorCode: String,
        val shots: List<CamdShot>,
        val rawResponse: String,
    ) : CamdSnapResult()

    data class Error(
        val errorCode: String,
        val rawResponse: String,
    ) : CamdSnapResult()
}

/**
 * Communicates with the local `vad.dashing.camd` service via TCP socket on 127.0.0.1:8770.
 * Specifications: CAMD_RU.md & DCL_CAMD_CAMERA_API_FOR_VENDOR_RU.md
 */
object CamdSocketClient {
    private const val TAG = "CamdSocketClient"
    const val CAMD_PACKAGE_NAME = "vad.dashing.camd"
    const val CAMD_WAKE_ACTION = "vad.dashing.camd.WAKE"
    const val CAMD_START_ACTION = "vad.dashing.camd.START"
    const val HOST = "127.0.0.1"
    const val PORT = 8770
    const val SNAP_MIN_COUNT = 1
    const val SNAP_MAX_COUNT = 10
    const val SNAP_DEFAULT_INTERVAL_MS = 1000
    const val SNAP_MIN_INTERVAL_MS = 200
    const val SNAP_MAX_INTERVAL_MS = 5000
    const val SNAP_MAX_SPAN_MS = 20_000
    private const val SNAP_PER_FRAME_TIMEOUT_MS = 15_000
    private const val SNAP_TIMEOUT_SLACK_MS = 7_000
    private const val SNAP_MAX_READ_TIMEOUT_MS = 180_000

    private class CamdConnectException(cause: Throwable) :
        IOException("Camd connect failed: ${cause.message}", cause)

    fun isInstalled(context: Context): Boolean {
        return PackagePresenceCache.isInstalled(context, CAMD_PACKAGE_NAME)
    }

    /**
     * Wakes up the camd service (spec CAMD_RU.md / §2):
     * 1. Attempts startForegroundService to vad.dashing.camd.CamdService (if signature permission matches)
     * 2. Broadcasts explicit vad.dashing.camd.WAKE (no signature permission; for third-party signatures like DCL)
     * 3. Broadcasts vad.dashing.camd.START to StartReceiver (for same-signature builds)
     */
    fun wakeUpService(context: Context) {
        try {
            val serviceIntent = Intent().setClassName(CAMD_PACKAGE_NAME, "$CAMD_PACKAGE_NAME.CamdService")
            try {
                context.startForegroundService(serviceIntent)
                Log.i(TAG, "Sent startForegroundService to $CAMD_PACKAGE_NAME.CamdService")
                vad.dashing.tbox.DclLogRecorder.log("CamdSocketClient", "Sent startForegroundService to CamdService")
            } catch (t: Throwable) {
                // Expected if signature differs
                Log.d(TAG, "startForegroundService to CamdService failed: ${t.message}")
            }

            val wakeIntent = Intent(CAMD_WAKE_ACTION).setPackage(CAMD_PACKAGE_NAME)
            context.sendBroadcast(wakeIntent)
            Log.i(TAG, "Sent wakeUp broadcast $CAMD_WAKE_ACTION")
            vad.dashing.tbox.DclLogRecorder.log("CamdSocketClient", "Sent wakeUp broadcast $CAMD_WAKE_ACTION")

            val startIntent = Intent(CAMD_START_ACTION).setPackage(CAMD_PACKAGE_NAME)
            context.sendBroadcast(startIntent)
            Log.i(TAG, "Sent wakeUp broadcast $CAMD_START_ACTION")
            vad.dashing.tbox.DclLogRecorder.log("CamdSocketClient", "Sent wakeUp broadcast $CAMD_START_ACTION")
        } catch (t: Throwable) {
            Log.w(TAG, "wakeUpService failed", t)
            vad.dashing.tbox.DclLogRecorder.log("CamdSocketClient", "wakeUpService failed: ${t.message}")
        }
    }

    /**
     * Specification §4: Success response starts with OK and does NOT contain state=error.
     */
    fun isSuccessResponse(response: String): Boolean =
        response.startsWith("OK") && !response.contains("state=error")

    /**
     * Specification §4: Error response starts with ERR or contains state=error.
     */
    fun isErrorResponse(response: String): Boolean =
        response.startsWith("ERR") || response.contains("state=error")

    /**
     * Extracts human-readable error description from response line.
     */
    fun extractErrorDetail(response: String): String {
        if (response.startsWith("ERR")) return response
        val errorPrefix = "error="
        val idx = response.indexOf(errorPrefix)
        if (idx != -1) {
            return response.substring(idx + errorPrefix.length).trim()
        }
        return response
    }

    /**
     * Executes a single command session: connect -> send line -> read line -> close.
     * Cooperatively cancellable: coroutine cancellation immediately closes the underlying socket.
     */
    suspend fun sendCommand(
        line: String,
        connectTimeoutMs: Int = 1500,
        readTimeoutMs: Int = 20_000,
        logToRecorder: Boolean = true,
    ): Result<String> = withContext(Dispatchers.IO) {
        val socketRef = AtomicReference<Socket?>(null)
        val result = try {
            suspendCancellableCoroutine<Result<String>> { cont ->
                cont.invokeOnCancellation {
                    runCatching { socketRef.getAndSet(null)?.close() }
                }
                val res = runCatching {
                    val socket = Socket()
                    socketRef.set(socket)
                    if (!cont.isActive) {
                        socketRef.set(null)
                        runCatching { socket.close() }
                        throw CancellationException("Camd command cancelled before connect")
                    }
                    socket.use { s ->
                        try {
                            s.connect(InetSocketAddress(HOST, PORT), connectTimeoutMs)
                        } catch (e: Throwable) {
                            if (!cont.isActive) throw CancellationException("Camd connect cancelled")
                            throw CamdConnectException(e)
                        }
                        s.soTimeout = readTimeoutMs
                        s.getOutputStream().apply {
                            write("$line\n".toByteArray(Charsets.UTF_8))
                            flush()
                        }
                        val response = s.getInputStream().bufferedReader(Charsets.UTF_8).readLine().orEmpty()
                        if (logToRecorder) {
                            Log.d(TAG, "Camd cmd='$line' -> resp='$response'")
                        }
                        response
                    }
                }
                socketRef.set(null)
                if (cont.isActive) {
                    cont.resume(res)
                }
            }
        } catch (ce: CancellationException) {
            runCatching { socketRef.getAndSet(null)?.close() }
            throw ce
        }
        if (logToRecorder) {
            val response = result.getOrNull()
            if (result.isSuccess && response != null) {
                vad.dashing.tbox.DclLogRecorder.log("CamdSocketClient", "cmd='$line' -> resp='$response'")
            } else {
                val err = result.exceptionOrNull()?.message ?: "unknown"
                vad.dashing.tbox.DclLogRecorder.log("CamdSocketClient", "cmd='$line' -> FAILED: $err")
            }
        }
        result
    }

    private fun isConnectFailure(error: Throwable?): Boolean {
        return error is CamdConnectException || error is ConnectException
    }

    /**
     * Sends a command, waking up the service and retrying if initial connect fails.
     * Does NOT retry on post-write read timeouts to avoid duplicating mutating commands.
     * Per spec §2, §5 & §6.1:
     * - connectMs = 1500..2000
     * - readMs = 20_000
     * - if connection fails: send broadcast vad.dashing.camd.START
     * - retry loop with ~250..300ms intervals up to maxWaitMs (~4s).
     */
    suspend fun sendCommandWithWakeup(
        context: Context,
        line: String,
        connectTimeoutMs: Int = 1500,
        readTimeoutMs: Int = 20_000,
        maxWaitMs: Long = 4000L,
    ): Result<String> = withContext(Dispatchers.IO) {
        val firstAttempt = sendCommand(line, connectTimeoutMs, readTimeoutMs)
        if (firstAttempt.isSuccess) {
            return@withContext firstAttempt
        }
        if (!isConnectFailure(firstAttempt.exceptionOrNull())) {
            return@withContext firstAttempt
        }

        if (!isInstalled(context)) {
            vad.dashing.tbox.DclLogRecorder.log("CamdSocketClient", "sendCommandWithWakeup: Package $CAMD_PACKAGE_NAME not installed")
            return@withContext Result.failure(IllegalStateException("Package $CAMD_PACKAGE_NAME not installed"))
        }

        // Wake up service via broadcast per spec §2
        vad.dashing.tbox.DclLogRecorder.log("CamdSocketClient", "sendCommandWithWakeup: First attempt failed, waking up service for cmd='$line'...")
        wakeUpService(context)
        val startTime = SystemClock.elapsedRealtime()
        var lastError: Throwable? = firstAttempt.exceptionOrNull()

        while (SystemClock.elapsedRealtime() - startTime < maxWaitMs) {
            delay(300L)
            val retry = sendCommand(line, connectTimeoutMs = 1500, readTimeoutMs = readTimeoutMs)
            if (retry.isSuccess) {
                return@withContext retry
            }
            if (!isConnectFailure(retry.exceptionOrNull())) {
                return@withContext retry
            }
            lastError = retry.exceptionOrNull()
        }

        vad.dashing.tbox.DclLogRecorder.log("CamdSocketClient", "sendCommandWithWakeup failed after ${maxWaitMs}ms for cmd='$line': ${lastError?.message}")
        Result.failure(lastError ?: RuntimeException("Camd service did not respond on port $PORT"))
    }

    /**
     * Requests available presets from Camd service (spec §3.1.1, Camd >= 0.5.0):
     * Format: PRESETS
     * Response: OK presets=<camId>:<name>:<builtin|user>,... or OK presets=none
     */
    suspend fun getPresets(): Result<List<CamdPreset>> = withContext(Dispatchers.IO) {
        val res = sendCommand("PRESETS", connectTimeoutMs = 1200, readTimeoutMs = 3000)
        res.mapCatching { response ->
            if (response.startsWith("OK presets=")) {
                val content = response.removePrefix("OK presets=").trim()
                if (content == "none" || content.isEmpty()) {
                    emptyList()
                } else {
                    content.split(",").mapNotNull { entry ->
                        val parts = entry.trim().split(":")
                        if (parts.size >= 2) {
                            val camId = parts[0].toIntOrNull() ?: return@mapNotNull null
                            val name = parts[1]
                            val isBuiltin = parts.getOrNull(2) != "user"
                            CamdPreset(camId, name, isBuiltin)
                        } else null
                    }
                }
            } else {
                emptyList()
            }
        }
    }

    /**
     * Sends AVM command (spec §3.3):
     * AVM ON (or AVM 1) - keep OEM AVM (com.mengbo.avm) stopped
     * AVM OFF (or AVM 0) - restore/start OEM AVM (com.mengbo.avm)
     * AVM (no arg) - query current status
     */
    suspend fun setAvmHold(context: Context, holdOff: Boolean): Result<String> {
        val cmd = if (holdOff) "AVM ON" else "AVM OFF"
        return sendCommandWithWakeup(context, cmd)
    }

    suspend fun setAvm(enabled: Boolean? = null): Result<String> {
        val cmd = if (enabled != null) "AVM ${if (enabled) "1" else "0"}" else "AVM"
        return sendCommand(cmd)
    }

    /**
     * Sends REC command (spec §3.3.1, Camd >= 0.8.2):
     * REC ON (or REC 1) - enable master recorder switch
     * REC OFF (or REC 0) - disable and stop recording
     */
    suspend fun setRecorder(context: Context, enabled: Boolean): Result<String> {
        val cmd = if (enabled) "REC ON" else "REC OFF"
        return sendCommandWithWakeup(context, cmd)
    }

    /**
     * Sends REC SOS command (spec §3.3.1, Camd >= 0.8.6; alias `REC SAVE` on server):
     * Emergency save of current and previous segments to sos folder.
     */
    suspend fun triggerRecorderSos(context: Context): Result<String> {
        return sendCommandWithWakeup(context, "REC SOS")
    }

    /**
     * Formats `SNAP <id> [count=N] [interval=мс]` (camd >= 0.9.24).
     */
    fun formatSnapCommand(
        cameraId: Int,
        count: Int = 1,
        intervalMs: Int = SNAP_DEFAULT_INTERVAL_MS,
    ): String {
        val safeCount = count.coerceIn(SNAP_MIN_COUNT, SNAP_MAX_COUNT)
        if (safeCount <= 1) {
            return "SNAP $cameraId"
        }
        val safeInterval = clampSnapIntervalMs(safeCount, intervalMs)
        return "SNAP $cameraId count=$safeCount interval=$safeInterval"
    }

    /**
     * Formats `SNAP preset=<name> [count=N] [interval=мс]` (camd >= 0.9.24).
     */
    fun formatSnapPresetCommand(
        presetName: String,
        count: Int = 1,
        intervalMs: Int = SNAP_DEFAULT_INTERVAL_MS,
    ): String {
        val cleanName = presetName.trim()
        require(cleanName.isNotEmpty() && cleanName.none { it.isWhitespace() }) {
            "Invalid camd preset name: '$presetName'"
        }
        val safeCount = count.coerceIn(SNAP_MIN_COUNT, SNAP_MAX_COUNT)
        if (safeCount <= 1) {
            return "SNAP preset=$cleanName"
        }
        val safeInterval = clampSnapIntervalMs(safeCount, intervalMs)
        return "SNAP preset=$cleanName count=$safeCount interval=$safeInterval"
    }

    /**
     * Formats `SNAP FREE <req>` (camd >= 0.9.24).
     */
    fun formatSnapFreeCommand(reqId: Int): String = "SNAP FREE $reqId"

    private fun clampSnapIntervalMs(count: Int, intervalMs: Int): Int {
        val maxAllowed = if (count > 1) {
            minOf(SNAP_MAX_INTERVAL_MS, SNAP_MAX_SPAN_MS / (count - 1))
        } else {
            SNAP_MAX_INTERVAL_MS
        }
        return intervalMs.coerceIn(SNAP_MIN_INTERVAL_MS, maxOf(SNAP_MIN_INTERVAL_MS, maxAllowed))
    }

    /**
     * Computes socket read timeout for `SNAP`: each frame waits up to 15s (camd >= 0.9.25)
     * plus series intervals and encoding slack.
     */
    fun computeSnapReadTimeoutMs(
        count: Int = 1,
        intervalMs: Int = SNAP_DEFAULT_INTERVAL_MS,
    ): Int {
        val safeCount = count.coerceIn(SNAP_MIN_COUNT, SNAP_MAX_COUNT)
        val safeInterval = clampSnapIntervalMs(safeCount, intervalMs)
        val spanMs = if (safeCount > 1) (safeCount - 1) * safeInterval else 0
        val computed = safeCount * SNAP_PER_FRAME_TIMEOUT_MS + spanMs + SNAP_TIMEOUT_SLACK_MS
        return computed.coerceIn(SNAP_PER_FRAME_TIMEOUT_MS + SNAP_TIMEOUT_SLACK_MS, SNAP_MAX_READ_TIMEOUT_MS)
    }

    /**
     * Parses response lines of `SNAP` (camd >= 0.9.24):
     * - `OK state=shot req=17 input=8 n=2 total=2 ttl=60 shots=<path>|<bytes>|<w>x<h>|<ts>,...`
     * - `OK state=partial req=17 input=8 n=3 total=5 ttl=60 error=frame_timeout shots=...`
     * - `OK state=error error=<code>`
     * - `ERR bad_command`
     */
    fun parseSnapResponse(response: String): CamdSnapResult {
        val trimmed = response.trim()
        if (trimmed.isEmpty()) {
            return CamdSnapResult.Error(errorCode = "empty_response", rawResponse = response)
        }
        if (trimmed.startsWith("ERR")) {
            val code = trimmed.removePrefix("ERR").trim().ifEmpty { "err" }
            return CamdSnapResult.Error(errorCode = code, rawResponse = response)
        }
        if (!trimmed.startsWith("OK")) {
            return CamdSnapResult.Error(errorCode = "unexpected_response", rawResponse = response)
        }

        val tokens = trimmed.split(' ').filter { it.isNotEmpty() }
        var state = ""
        var reqId: Int? = null
        var input: Int? = null
        var total = 0
        var ttlSeconds: Int? = null
        var errorCode = ""
        var shotsRaw = ""

        for (token in tokens) {
            when {
                token.startsWith("state=") -> state = token.removePrefix("state=")
                token.startsWith("req=") -> reqId = token.removePrefix("req=").toIntOrNull()
                token.startsWith("input=") -> input = token.removePrefix("input=").toIntOrNull()
                token.startsWith("total=") -> total = token.removePrefix("total=").toIntOrNull() ?: 0
                token.startsWith("ttl=") -> ttlSeconds = token.removePrefix("ttl=").toIntOrNull()
                token.startsWith("error=") -> errorCode = token.removePrefix("error=")
                token.startsWith("shots=") -> shotsRaw = token.removePrefix("shots=")
            }
        }

        val shots = parseShotsToken(shotsRaw)
        return when (state) {
            "shot" -> {
                if (shots.isEmpty()) {
                    CamdSnapResult.Error(
                        errorCode = errorCode.ifEmpty { "no_shots" },
                        rawResponse = response,
                    )
                } else {
                    CamdSnapResult.Shot(
                        reqId = reqId,
                        input = input,
                        total = if (total > 0) total else shots.size,
                        ttlSeconds = ttlSeconds,
                        shots = shots,
                        rawResponse = response,
                    )
                }
            }
            "partial" -> CamdSnapResult.Partial(
                reqId = reqId,
                input = input,
                total = if (total > 0) total else shots.size,
                ttlSeconds = ttlSeconds,
                errorCode = errorCode.ifEmpty { "partial" },
                shots = shots,
                rawResponse = response,
            )
            "error" -> CamdSnapResult.Error(
                errorCode = errorCode.ifEmpty { "unknown_error" },
                rawResponse = response,
            )
            else -> CamdSnapResult.Error(
                errorCode = errorCode.ifEmpty { "unexpected_state" },
                rawResponse = response,
            )
        }
    }

    private fun parseShotsToken(raw: String): List<CamdShot> {
        if (raw.isBlank() || raw == "none") return emptyList()
        return raw.split(',').mapNotNull { entry ->
            val parts = entry.trim().split('|')
            if (parts.size < 4) return@mapNotNull null
            val path = parts[0].trim()
            if (path.isEmpty()) return@mapNotNull null
            val bytes = parts[1].trim().toLongOrNull() ?: 0L
            val dims = parts[2].trim().split('x', 'X')
            val width = dims.getOrNull(0)?.toIntOrNull() ?: 0
            val height = dims.getOrNull(1)?.toIntOrNull() ?: 0
            val timestampMs = parts[3].trim().toLongOrNull() ?: 0L
            CamdShot(
                path = path,
                bytes = bytes,
                width = width,
                height = height,
                timestampMs = timestampMs,
            )
        }
    }

    /**
     * Captures one or more JPEG snapshots for a raw/stock camera ID without opening an overlay window.
     * Requires camd >= 0.9.24 (15s per-frame wait in camd >= 0.9.25). Only A9 is supported by camd.
     */
    suspend fun snapCamera(
        context: Context,
        cameraId: Int,
        count: Int = 1,
        intervalMs: Int = SNAP_DEFAULT_INTERVAL_MS,
    ): Result<CamdSnapResult> {
        val cmd = formatSnapCommand(cameraId, count, intervalMs)
        val timeoutMs = computeSnapReadTimeoutMs(count, intervalMs)
        return sendCommandWithWakeup(context, cmd, readTimeoutMs = timeoutMs)
            .map { parseSnapResponse(it) }
    }

    /**
     * Captures one or more JPEG snapshots using a preset's rotation, flip, crop, and corrections.
     * Requires camd >= 0.9.24 (15s per-frame wait in camd >= 0.9.25). Only A9 is supported by camd.
     */
    suspend fun snapPreset(
        context: Context,
        presetName: String,
        count: Int = 1,
        intervalMs: Int = SNAP_DEFAULT_INTERVAL_MS,
    ): Result<CamdSnapResult> {
        val cmd = formatSnapPresetCommand(presetName, count, intervalMs)
        val timeoutMs = computeSnapReadTimeoutMs(count, intervalMs)
        return sendCommandWithWakeup(context, cmd, readTimeoutMs = timeoutMs)
            .map { parseSnapResponse(it) }
    }

    /**
     * Frees temporary JPEG files for a previously completed `SNAP` request earlier than TTL 60s.
     */
    suspend fun freeSnap(reqId: Int): Result<String> {
        return sendCommand(
            line = formatSnapFreeCommand(reqId),
            connectTimeoutMs = 1200,
            readTimeoutMs = 3000,
        )
    }

    /**
     * Checks connection status without waking up the service on STATUS (per spec: STATUS doesn't wake).
     * If connected, also fetches available presets.
     */
    suspend fun checkStatus(
        context: Context,
        fetchPresets: Boolean = true,
        existingPresets: List<CamdPreset> = emptyList(),
        logToRecorder: Boolean = true,
    ): CamdConnectionStatus = withContext(Dispatchers.IO) {
        if (!isInstalled(context)) {
            return@withContext CamdConnectionStatus.NotInstalled
        }

        val result = sendCommand(
            line = "STATUS",
            connectTimeoutMs = 1200,
            readTimeoutMs = 2000,
            logToRecorder = logToRecorder,
        )
        val status = result.fold(
            onSuccess = { response ->
                if (response.startsWith("OK")) {
                    val st = parseStatusResponse(response)
                    val presets = if (fetchPresets) {
                        getPresets().getOrDefault(existingPresets)
                    } else {
                        existingPresets
                    }
                    st.copy(presets = presets)
                } else {
                    CamdConnectionStatus.NoConnection("Ответ службы: $response")
                }
            },
            onFailure = { error ->
                CamdConnectionStatus.NoConnection(error.message ?: "Порт $PORT недоступен")
            }
        )
        if (logToRecorder) {
            when (status) {
                is CamdConnectionStatus.Connected -> {
                    val recInfo = if (status.recActive || status.recEnabled) {
                        " rec(enabled=${status.recEnabled}, active=${status.recActive}, sos=${status.recSos}, seg=${status.recSegSeconds}s)"
                    } else ""
                    vad.dashing.tbox.DclLogRecorder.log(
                        "CamdSocketClient",
                        "checkStatus: Connected openWindows=${status.openWindows} avm=${status.avmState} keepAvm=${status.keepAvm}$recInfo presets=${status.presets.map { "${it.name}(#${it.cameraId})" }}"
                    )
                }
                is CamdConnectionStatus.NoConnection -> {
                    vad.dashing.tbox.DclLogRecorder.log("CamdSocketClient", "checkStatus: NoConnection err='${status.errorMessage}'")
                }
                is CamdConnectionStatus.NotInstalled -> {
                    vad.dashing.tbox.DclLogRecorder.log("CamdSocketClient", "checkStatus: NotInstalled")
                }
            }
        }
        status
    }

    private fun parseStatusResponse(response: String): CamdConnectionStatus.Connected {
        // Example: OK windows=8,4 avm=stopped keep_avm=0 rec_enabled=0 rec_active=0 rec_sos=0 rec_seg=180
        val tokens = response.split(" ")
        var openWindows: List<Int> = emptyList()
        var avmState = "unknown"
        var keepAvm = false
        var recEnabled = false
        var recActive = false
        var recSos = false
        var recSegSeconds: Int? = null

        for (token in tokens) {
            when {
                token.startsWith("windows=") -> {
                    val rawWins = token.removePrefix("windows=")
                    if (rawWins != "none" && rawWins.isNotBlank()) {
                        openWindows = rawWins.split(",")
                            .mapNotNull { it.trim().toIntOrNull() }
                    }
                }
                token.startsWith("avm=") -> {
                    avmState = token.removePrefix("avm=")
                }
                token.startsWith("keep_avm=") -> {
                    keepAvm = token.removePrefix("keep_avm=") == "1"
                }
                token.startsWith("rec_enabled=") -> {
                    recEnabled = token.removePrefix("rec_enabled=") == "1"
                }
                token.startsWith("rec_active=") -> {
                    recActive = token.removePrefix("rec_active=") == "1"
                }
                token.startsWith("rec_sos=") -> {
                    recSos = token.removePrefix("rec_sos=") == "1"
                }
                token.startsWith("rec_seg=") -> {
                    recSegSeconds = token.removePrefix("rec_seg=").toIntOrNull()
                }
            }
        }

        return CamdConnectionStatus.Connected(
            openWindows = openWindows,
            avmState = avmState,
            keepAvm = keepAvm,
            rawStatus = response,
            presets = emptyList(),
            recEnabled = recEnabled,
            recActive = recActive,
            recSos = recSos,
            recSegSeconds = recSegSeconds,
        )
    }
}
