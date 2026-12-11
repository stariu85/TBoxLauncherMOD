package vad.dashing.tbox.ui.launcher

import android.content.Context
import android.os.IBinder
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

    fun probe(context: Context, waitForBoot: Boolean = false): RootSvcDclwmProbe {
        val result = if (waitForBoot) {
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
            return RootSvcDclwmProbe(
                compatible = false,
                allowFallback = FallbackContract.shouldFallback(result, RootSvcProtocol.CMD_VD_ENSURE_AGENT),
                detail = result.err ?: result.reason ?: result.msg ?: "hello failed",
            )
        }
        return parseRootSvcDclwmHello(result.raw)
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
    val json = runCatching { JSONObject(raw.orEmpty()) }.getOrElse {
        return RootSvcDclwmProbe(false, false, "invalid hello response")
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
