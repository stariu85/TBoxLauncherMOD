package vad.dashing.tbox.ui.launcher

import android.content.Context
import android.util.Log
import org.json.JSONObject
import vad.dashing.dclwm.Client as DclwmClient
import vad.dashing.rootsvc.client.FallbackContract
import vad.dashing.rootsvc.client.RootSvcClient
import vad.dashing.rootsvc.client.RootSvcProtocol
import vad.dashing.rootsvc.client.RootSvcResult
import vad.dashing.tbox.BuildConfig

/**
 * Virtual-display commands go through rootsvc first and keep the legacy dclwm helper as a
 * compatibility fallback for devices without rootsvc (or with an older rootsvc build).
 */
internal object RootSvcVdBridge {
    private const val TAG = "RootSvcVdBridge"

    fun launchOnDisplay(
        context: Context,
        displayId: Int,
        packageName: String,
        component: String?,
    ) {
        val appCtx = context.applicationContext
        val componentValue = component.orEmpty()
        if (RootSvcWmBridge.hasCapability(appCtx, RootSvcProtocol.CMD_VD_LAUNCH)) {
            val args = JSONObject()
                .put("displayId", displayId)
                .put("packageName", packageName)
                .put("component", componentValue)
            val result = RootSvcClient.call(
                RootSvcProtocol.CMD_VD_LAUNCH,
                args,
                RootSvcProtocol.HELPER_TIMEOUT_MS,
                appCtx.packageName,
                BuildConfig.VERSION_NAME,
            )
            if (result.isOk) return
            if (!FallbackContract.shouldFallback(result, RootSvcProtocol.CMD_VD_LAUNCH)) {
                throw IllegalStateException(
                    "rootsvc vd.launch failed: ${result.err ?: result.reason ?: result.msg ?: result.kind}",
                )
            }
            Log.w(TAG, "vd.launch fallback to dclwm: kind=${result.kind} err=${result.err} msg=${result.msg}")
        }
        RootSvcWmBridge.callLegacyDclwmWithEnsure(appCtx, "vd.launch") {
            it.launchOnDisplay(displayId, packageName, componentValue)
        }
    }

    fun launchSplitOnDisplays(
        context: Context,
        leftDisplayId: Int,
        leftPackage: String,
        leftComponent: String?,
        rightDisplayId: Int,
        rightPackage: String,
        rightComponent: String?,
    ) {
        val appCtx = context.applicationContext
        val leftComponentValue = leftComponent.orEmpty()
        val rightComponentValue = rightComponent.orEmpty()
        if (RootSvcWmBridge.hasCapability(appCtx, RootSvcProtocol.CMD_VD_LAUNCH_SPLIT)) {
            val args = JSONObject()
                .put("leftDisplayId", leftDisplayId)
                .put("leftPackage", leftPackage)
                .put("leftComponent", leftComponentValue)
                .put("rightDisplayId", rightDisplayId)
                .put("rightPackage", rightPackage)
                .put("rightComponent", rightComponentValue)
            val result = RootSvcClient.call(
                RootSvcProtocol.CMD_VD_LAUNCH_SPLIT,
                args,
                RootSvcProtocol.HELPER_TIMEOUT_MS,
                appCtx.packageName,
                BuildConfig.VERSION_NAME,
            )
            if (result.isOk) return
            if (!FallbackContract.shouldFallback(result, RootSvcProtocol.CMD_VD_LAUNCH_SPLIT)) {
                throw IllegalStateException(
                    "rootsvc vd.launch_split failed: ${result.err ?: result.reason ?: result.msg ?: result.kind}",
                )
            }
            Log.w(TAG, "vd.launch_split fallback to dclwm: kind=${result.kind} err=${result.err} msg=${result.msg}")
        }
        RootSvcWmBridge.callLegacyDclwmWithEnsure(appCtx, "vd.launch_split") {
            it.launchSplitOnDisplays(
                leftDisplayId,
                leftPackage,
                leftComponentValue,
                rightDisplayId,
                rightPackage,
                rightComponentValue,
            )
        }
    }

    fun focusDisplay(context: Context, displayId: Int) {
        val appCtx = context.applicationContext
        if (RootSvcWmBridge.hasCapability(appCtx, RootSvcProtocol.CMD_VD_FOCUS)) {
            val args = JSONObject().put("displayId", displayId)
            val result = RootSvcClient.call(
                RootSvcProtocol.CMD_VD_FOCUS,
                args,
                RootSvcProtocol.DEFAULT_RESULT_TIMEOUT_MS,
                appCtx.packageName,
                BuildConfig.VERSION_NAME,
            )
            if (result.isOk) return
            if (!FallbackContract.shouldFallback(result, RootSvcProtocol.CMD_VD_FOCUS)) {
                throw IllegalStateException(
                    "rootsvc vd.focus failed: ${result.err ?: result.reason ?: result.msg ?: result.kind}",
                )
            }
            Log.w(TAG, "vd.focus fallback to dclwm: kind=${result.kind} err=${result.err} msg=${result.msg}")
        }
        RootSvcWmBridge.callLegacyDclwmWithEnsure(appCtx, "vd.focus") {
            it.focusDisplay(displayId)
        }
    }
}
