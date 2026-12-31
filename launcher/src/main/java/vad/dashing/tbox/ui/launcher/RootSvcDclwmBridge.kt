package vad.dashing.tbox.ui.launcher

import android.content.Context
import android.os.IBinder
import android.os.SystemClock
import android.util.Log
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONObject
import vad.dashing.dclwm.Protocol
import vad.dashing.rootsvc.client.FallbackContract
import vad.dashing.rootsvc.client.RootSvcClient
import vad.dashing.rootsvc.client.RootSvcProtocol
import vad.dashing.rootsvc.client.RootSvcResult
import vad.dashing.tbox.BuildConfig
import vad.dashing.tbox.DclLogRecorder

internal data class RootSvcDclwmProbe(
    val compatible: Boolean,
    val allowFallback: Boolean,
    val detail: String,
    val caps: Set<String> = emptySet(),
)

internal object RootSvcDclwmBridge {
    private const val TAG = "RootSvcDclwmBridge"
    private const val PROVIDER_METHOD_GET = "getVdAgent"
    private const val PROVIDER_TIMEOUT_MS = 2_000L
    private const val VD_AGENT_RECOVERY_COOLDOWN_MS = 15_000L
    private const val VD_AGENT_RESTART_SETTLE_MS = 350L
    private const val VD_AGENT_KILL_SCRIPT_TIMEOUT_MS = 5_000L

    private val bootstrapScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val bootstrapStarted = AtomicBoolean(false)
    private val recoveryLock = Any()

    @Volatile
    private var lastVdAgentRecoveryAtMs: Long = 0L

    @Volatile
    private var vdAgentUnhealthy: Boolean = false

    @Volatile
    private var compatibleCached: Boolean = false

    @Volatile
    private var capsCached: Set<String> = emptySet()

    fun isCompatibleCached(): Boolean = compatibleCached

    fun cachedCaps(): Set<String> = capsCached

    fun isVdAgentUnhealthy(): Boolean = vdAgentUnhealthy

    fun clearCachedCompatibility() {
        compatibleCached = false
        capsCached = emptySet()
    }

    /**
     * Starts the rootsvc handshake as soon as the HOME frame is ready, without blocking
     * the UI thread. If the package is absent we do not spend the boot-wait window on
     * failed PING attempts — the legacy paths remain fully usable in that case.
     */
    fun bootstrap(context: Context) {
        if (!bootstrapStarted.compareAndSet(false, true)) return
        val appCtx = context.applicationContext
        bootstrapScope.launch {
            if (!isPackageInstalled(appCtx)) {
                clearCachedCompatibility()
                return@launch
            }
            runCatching { probe(appCtx, waitForBoot = true) }
        }
    }

    fun isPackageInstalled(context: Context): Boolean = runCatching {
        context.packageManager.getApplicationInfo(RootSvcProtocol.PACKAGE, 0)
    }.isSuccess

    fun probe(context: Context, waitForBoot: Boolean = false): RootSvcDclwmProbe {
        val result = if (waitForBoot && isPackageInstalled(context)) {
            RootSvcClient.callWithBootWait(
                RootSvcProtocol.CMD_HELLO,
                null,
                RootSvcProtocol.DEFAULT_RESULT_TIMEOUT_MS,
                context.packageName,
                BuildConfig.VERSION_NAME,
            )
        } else {
            RootSvcClient.call(
                RootSvcProtocol.CMD_HELLO,
                null,
                RootSvcProtocol.DEFAULT_RESULT_TIMEOUT_MS,
                context.packageName,
                BuildConfig.VERSION_NAME,
            )
        }
        if (!result.isOk) {
            compatibleCached = false
            capsCached = emptySet()
            return RootSvcDclwmProbe(
                compatible = false,
                allowFallback = FallbackContract.shouldFallback(result, RootSvcProtocol.CMD_HELLO),
                detail = formatRootSvcFailureDetail(result).ifBlank { "hello failed" },
            )
        }
        val probe = parseRootSvcDclwmHello(result.raw)
        compatibleCached = probe.compatible
        capsCached = probe.caps
        return probe
    }

    fun acquireVdAgent(context: Context): IBinder {
        var recoveryAttempted = false
        var ensureResult = callEnsureVdAgent(context)
        if (!ensureResult.isOk) {
            val detail = formatRootSvcFailureDetail(ensureResult)
            if (isDeadSystemBinderFailure(detail) &&
                tryRecoverStaleVdAgentViaScript(context, "vd_ensure_agent:$detail")
            ) {
                recoveryAttempted = true
                Thread.sleep(VD_AGENT_RESTART_SETTLE_MS)
                ensureResult = callEnsureVdAgent(context)
            }
            if (!ensureResult.isOk) {
                vdAgentUnhealthy = true
                val finalDetail = formatRootSvcFailureDetail(ensureResult)
                throw IllegalStateException("rootsvc vd.ensure_agent failed: $finalDetail")
            }
        }

        val firstAttempt = readVdAgentFromProvider(context)
        if (firstAttempt.isSuccess) {
            vdAgentUnhealthy = false
            return firstAttempt.getOrThrow()
        }
        val firstError = firstAttempt.exceptionOrNull()?.message.orEmpty()
        if (!recoveryAttempted &&
            isDeadSystemBinderFailure(firstError) &&
            tryRecoverStaleVdAgentViaScript(context, "getVdAgent:$firstError")
        ) {
            Thread.sleep(VD_AGENT_RESTART_SETTLE_MS)
            val retryEnsure = callEnsureVdAgent(context)
            if (!retryEnsure.isOk) {
                vdAgentUnhealthy = true
                throw IllegalStateException(
                    "rootsvc vd.ensure_agent failed after recovery: ${formatRootSvcFailureDetail(retryEnsure)}",
                )
            }
            val secondAttempt = readVdAgentFromProvider(context)
            if (secondAttempt.isSuccess) {
                vdAgentUnhealthy = false
                return secondAttempt.getOrThrow()
            }
            vdAgentUnhealthy = true
            throw IllegalStateException(
                "rootsvc getVdAgent failed after recovery: ${secondAttempt.exceptionOrNull()?.message}",
            )
        }
        vdAgentUnhealthy = true
        throw IllegalStateException("rootsvc getVdAgent failed: $firstError")
    }

    private fun callEnsureVdAgent(context: Context): RootSvcResult = RootSvcClient.call(
        RootSvcProtocol.CMD_VD_ENSURE_AGENT,
        null,
        RootSvcProtocol.HELPER_TIMEOUT_MS,
        context.packageName,
        BuildConfig.VERSION_NAME,
    )

    private fun readVdAgentFromProvider(context: Context): Result<IBinder> {
        val deadline = System.currentTimeMillis() + PROVIDER_TIMEOUT_MS
        var lastError = "VdAgent not registered"
        while (System.currentTimeMillis() < deadline) {
            val provider = runCatching {
                context.contentResolver.acquireUnstableContentProviderClient(RootSvcProtocol.PROVIDER_AUTHORITY)
            }.getOrNull()
            if (provider != null) {
                try {
                    val response = provider.call(PROVIDER_METHOD_GET, null, null)
                    val binder = response?.getBinder("vd_binder")
                    val version = response?.getInt("version", -1) ?: -1
                    if (response?.getString("status") == "ok" && binder != null && version == Protocol.VERSION) {
                        return Result.success(binder)
                    }
                    lastError = response?.getString("message") ?: "invalid rootsvc provider response"
                } catch (error: Exception) {
                    lastError = error.message ?: error.javaClass.simpleName
                } finally {
                    provider.close()
                }
            }
            Thread.sleep(50L)
        }
        return Result.failure(IllegalStateException(lastError))
    }

    /**
     * After a soft reboot (SurfaceFlinger / system_server restart), rootsvc.daemon and VdAgent
     * survive outside zygote, leaving VdAgent with a permanently cached dead system_server Binder.
     * On rootsvc builds that still treat socket PING=OK as healthy, restarting the stale VdAgent
     * process via script.run lets the next vd.ensure_agent spawn a fresh agent bound to the new
     * system_server without rebooting the head unit.
     */
    private fun tryRecoverStaleVdAgentViaScript(context: Context, reason: String): Boolean {
        if (!capsCached.contains(RootSvcProtocol.CMD_SCRIPT_RUN)) {
            Log.w(TAG, "Cannot restart stale VdAgent: script.run not in rootsvc caps (reason=$reason)")
            return false
        }
        val now = SystemClock.elapsedRealtime()
        synchronized(recoveryLock) {
            if (!shouldAttemptVdAgentRecovery(lastVdAgentRecoveryAtMs, now, VD_AGENT_RECOVERY_COOLDOWN_MS)) {
                Log.i(TAG, "Skipping stale VdAgent restart: cooldown active (reason=$reason)")
                return false
            }
            lastVdAgentRecoveryAtMs = now
        }
        val script = buildRestartStaleVdAgentScript()
        Log.w(TAG, "Attempting stale VdAgent restart via rootsvc script.run (reason=$reason)")
        DclLogRecorder.log("DCLWM", "Restarting stale VdAgent after dead system binder (reason=$reason)")
        return runCatching {
            val args = JSONObject()
                .put("body", script)
                .put("timeoutMs", VD_AGENT_KILL_SCRIPT_TIMEOUT_MS)
            val result = RootSvcClient.call(
                RootSvcProtocol.CMD_SCRIPT_RUN,
                args,
                VD_AGENT_KILL_SCRIPT_TIMEOUT_MS,
                context.packageName,
                BuildConfig.VERSION_NAME,
            )
            val detail = if (result.isOk) {
                result.stdout?.trim().orEmpty()
            } else {
                formatRootSvcFailureDetail(result)
            }
            Log.w(TAG, "Stale VdAgent restart script finished: ok=${result.isOk} detail=$detail")
            DclLogRecorder.log("DCLWM", "Stale VdAgent restart result: ok=${result.isOk} detail=$detail")
            result.isOk
        }.getOrElse { error ->
            Log.w(TAG, "Stale VdAgent restart script threw: ${error.message}")
            DclLogRecorder.log("DCLWM", "Stale VdAgent restart error: ${error.message}")
            false
        }
    }
}

internal fun formatRootSvcFailureDetail(result: RootSvcResult): String {
    val primary = result.err?.takeIf { it.isNotBlank() }
        ?: result.reason?.takeIf { it.isNotBlank() }
    val msg = result.msg?.takeIf { it.isNotBlank() }
    return when {
        primary != null && msg != null && !primary.equals(msg, ignoreCase = true) -> "$primary ($msg)"
        primary != null -> primary
        msg != null -> msg
        else -> result.kind.name
    }
}

internal fun isDeadSystemBinderFailure(detail: String?): Boolean {
    if (detail.isNullOrBlank()) return false
    val lower = detail.lowercase()
    return lower.contains("deadobjectexception") ||
        lower.contains("deadsystemexception") ||
        lower.contains("dead_object") ||
        lower.contains("dead_system") ||
        lower.contains("binder died")
}

internal fun shouldAttemptVdAgentRecovery(
    lastAttemptElapsedMs: Long,
    nowElapsedMs: Long,
    cooldownMs: Long,
): Boolean = lastAttemptElapsedMs <= 0L || (nowElapsedMs - lastAttemptElapsedMs) >= cooldownMs

internal fun buildRestartStaleVdAgentScript(): String = """
    killed=0
    for p in /proc/[0-9]*; do
      pid=${'$'}{p#/proc/}
      [ "${'$'}pid" = "${'$'}${'$'}" ] && continue
      cmd=${'$'}(tr '\0' ' ' < "${'$'}p/cmdline" 2>/dev/null)
      case "${'$'}cmd" in
        sh\ *|*/sh\ *) continue ;;
        app_process\ *vad.dashing.dclwm.VdAgent*|*/app_process\ *vad.dashing.dclwm.VdAgent*)
          kill -9 "${'$'}pid" 2>/dev/null && killed=${'$'}((killed + 1))
          ;;
      esac
    done
    echo "killed=${'$'}killed"
""".trimIndent() + "\n"

internal fun parseRootSvcDclwmHello(raw: String?): RootSvcDclwmProbe {
    val trimmed = raw?.trim().orEmpty()
    if (trimmed.isEmpty() || !trimmed.startsWith("{")) {
        return RootSvcDclwmProbe(false, true, "invalid hello response")
    }
    val json = runCatching { JSONObject(trimmed) }.getOrElse {
        return RootSvcDclwmProbe(false, true, "invalid hello response")
    }
    val server = json.optString("server")
    val protocolVersion = json.optInt(RootSvcProtocol.HELLO_DCLWM_PROTOCOL_VERSION, -1)
    val binderVersion = json.optInt(RootSvcProtocol.HELLO_VD_BINDER_VERSION, -1)
    val multiClient = json.optBoolean(RootSvcProtocol.HELLO_VD_MULTI_CLIENT, false)
    val caps = json.optJSONArray("caps")?.let { array ->
        buildSet {
            for (index in 0 until array.length()) add(array.optString(index))
        }
    }.orEmpty()
    val compatible = isRootSvcVersionAtLeast(server, 1, 1, 0) &&
        protocolVersion == Protocol.VERSION &&
        binderVersion == Protocol.VERSION &&
        multiClient &&
        caps.contains("wm.list") &&
        caps.contains("vd.use") &&
        caps.contains("vd.ensure_agent")
    return RootSvcDclwmProbe(
        compatible = compatible,
        allowFallback = !compatible,
        detail = "server=$server dclwm=$protocolVersion binder=$binderVersion multiClient=$multiClient",
        caps = caps,
    )
}

internal fun isRootSvcVersionAtLeast(version: String, major: Int, minor: Int, patch: Int): Boolean {
    val parts = version.split('.', '-', limit = 4)
    val actualMajor = parts.getOrNull(0)?.toIntOrNull() ?: return false
    val actualMinor = parts.getOrNull(1)?.toIntOrNull() ?: return false
    val actualPatch = parts.getOrNull(2)?.toIntOrNull() ?: return false
    return when {
        actualMajor != major -> actualMajor > major
        actualMinor != minor -> actualMinor > minor
        else -> actualPatch >= patch
    }
}
