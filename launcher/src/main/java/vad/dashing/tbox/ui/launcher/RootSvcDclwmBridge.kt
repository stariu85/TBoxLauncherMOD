package vad.dashing.tbox.ui.launcher

import android.content.Context
import android.os.IBinder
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
import vad.dashing.tbox.BuildConfig

internal data class RootSvcDclwmProbe(
    val compatible: Boolean,
    val allowFallback: Boolean,
    val detail: String,
    val caps: Set<String> = emptySet(),
)

internal object RootSvcDclwmBridge {
    private const val PROVIDER_METHOD_GET = "getVdAgent"
    private const val PROVIDER_TIMEOUT_MS = 2_000L

    private val bootstrapScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val bootstrapStarted = AtomicBoolean(false)

    @Volatile
    private var compatibleCached: Boolean = false

    @Volatile
    private var capsCached: Set<String> = emptySet()

    fun isCompatibleCached(): Boolean = compatibleCached

    fun cachedCaps(): Set<String> = capsCached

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
                detail = result.err ?: result.reason ?: result.msg ?: "hello failed",
            )
        }
        val probe = parseRootSvcDclwmHello(result.raw)
        compatibleCached = probe.compatible
        capsCached = probe.caps
        return probe
    }

    fun acquireVdAgent(context: Context): IBinder {
        val ensureResult = RootSvcClient.call(
            RootSvcProtocol.CMD_VD_ENSURE_AGENT,
            null,
            RootSvcProtocol.HELPER_TIMEOUT_MS,
            context.packageName,
            BuildConfig.VERSION_NAME,
        )
        if (!ensureResult.isOk) {
            throw IllegalStateException(
                "rootsvc vd.ensure_agent failed: ${ensureResult.err ?: ensureResult.reason ?: ensureResult.msg}",
            )
        }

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
                        return binder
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
        throw IllegalStateException("rootsvc getVdAgent failed: $lastError")
    }
}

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
