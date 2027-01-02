package vad.dashing.tbox.ui.launcher

import android.app.Activity
import android.app.ActivityOptions
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.graphics.Rect
import android.net.Uri
import android.os.Process
import android.provider.Settings
import android.util.Log
import android.view.Display
import android.widget.Toast
import vad.dashing.tbox.BackgroundService
import vad.dashing.tbox.R
import vad.dashing.tbox.LastAppTracker
import vad.dashing.tbox.LauncherHomeActivity
import vad.dashing.tbox.LauncherHomeActivityHolder
import vad.dashing.tbox.orderedMediaPlayerPackages

private const val TAG = "LauncherAppLaunch"

internal val LAUNCHER_MEDIA_PACKAGES = listOf(
    "com.wt.multimedia.platform3",
    "com.wt.multimedia.local",
    "com.tencent.wecarflow",
    "com.wt.autopai.radio",
    "com.wt.multimedia",
    "com.tencent.wecarnavi",
)

internal val LAUNCHER_CLIMATE_PACKAGES = listOf(
    "com.wt.airconditioner",
    "com.mengbo.acsettings",
)

private val MEDIA_EXPLICIT_ACTIVITIES = listOf(
    "com.wt.multimedia.local" to "com.wt.multimedia.local.launchercard.LauncherMediaCardActivity",
    "com.wt.multimedia.platform3" to "com.wt.multimedia.platform3.MainActivity",
)

private val OEM_EXPLICIT_ACTIVITIES = mapOf(
    "com.wt.multimedia.local" to listOf(
        "com.wt.multimedia.local.launchercard.LauncherMediaCardActivity",
    ),
    "com.wt.multimedia.platform3" to listOf(
        "com.wt.multimedia.platform3.MainActivity",
    ),
)

private val LAUNCH_CATEGORIES = listOf(
    Intent.CATEGORY_LAUNCHER,
    "android.intent.category.LEANBACK_LAUNCHER",
    "android.intent.category.CAR_LAUNCHER",
    null,
)

internal fun recordAppLaunchForTraining(
    context: Context,
    packageName: String,
    activityName: String? = null,
) {
    if (!vad.dashing.tbox.assistant.AssistantTrainingRecorder.isRecording) return
    val label = runCatching {
        val pm = context.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString()
    }.getOrDefault(packageName)
    vad.dashing.tbox.assistant.AssistantTrainingRecorder.record(
        vad.dashing.tbox.assistant.LearnedAction.LaunchApp(
            packageName = packageName,
            label = label,
            activityName = activityName?.takeIf { it.isNotBlank() },
        ),
    )
}

/** Launch app in full-width mode (between top and bottom panels). */
internal fun launchLauncherAppFullWidth(
    context: Context,
    packageName: String,
    activityName: String? = null,
) {
    if (packageName.isBlank()) return
    if (LauncherAppConfigStore.isForcedFullscreenPackage(packageName)) {
        launchLauncherAppFullscreen(context, packageName, activityName)
        return
    }
    val intent = activityName?.takeIf { it.isNotBlank() }?.let { activity ->
        Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
            setClassName(packageName, activity)
        }
    } ?: resolveLaunchIntent(context, packageName)
    if (intent == null) {
        Toast.makeText(context, "Не удалось найти запуск для $packageName", Toast.LENGTH_SHORT).show()
        return
    }
    recordAppLaunchForTraining(context, packageName, intent.component?.className)
    LauncherRightPanelOverlayWindow.hide()
    if (LauncherNewSettingsOverlayWindow.isShowing() || LauncherVehicleSettingsUiState.open) {
        closeVehicleSettingsOverlay(context, restoreHiddenApps = false)
    }
    if (LauncherDialerOverlayWindow.isShowing()) {
        LauncherDialerOverlayWindow.hide(restoreHiddenApps = false)
    }
    if (LauncherVirtualDisplayManager.isVirtualDisplayModeEffective(context)) {
        cancelPendingMinimizeTasks()
        LauncherHistoryTracker.recordLaunch(
            context,
            LaunchedTarget.SingleApp(packageName, intent.component?.className),
            isExplicit = true,
        )
        LauncherVirtualDisplayManager.launchSingleApp(
            context = context,
            packageName = packageName,
            componentName = intent.component?.flattenToString(),
            fullWidth = true,
        )
        return
    }
    if (LauncherAppConfigStore.experimentalVirtualDisplayMode(context)) {
        LauncherVirtualDisplayManager.notifyLimitedModeWarningOnLaunchIfFallback(context)
    }
    val bounds = LauncherEmbeddedBoundsState.fullWidthBounds()
    tryLaunchIntentInBounds(
        context = context,
        packageName = packageName,
        intent = intent,
        bounds = bounds ?: Rect(0, 51, 1920, 998),
    )
}

internal fun launchSingleAppInClassicFreeform(
    context: Context,
    packageName: String,
    componentName: String?,
    fullWidth: Boolean,
    customBounds: Rect? = null,
) {
    if (packageName.isBlank()) return
    val component = componentName?.takeIf { it.isNotBlank() }?.let { ComponentName.unflattenFromString(it) }
    if (LauncherAppConfigStore.isForcedFullscreenPackage(packageName)) {
        launchLauncherAppFullscreen(context, packageName, component?.className)
        return
    }
    val launchContext: Context = LauncherHomeActivityHolder.instance
        ?.takeUnless { it.isFinishing || it.isDestroyed }
        ?: context
    val intent = component?.let {
        Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
            setComponent(it)
        }
    } ?: resolveLaunchIntent(launchContext, packageName)
    if (intent == null) {
        Toast.makeText(launchContext, "Не удалось найти запуск для $packageName", Toast.LENGTH_SHORT).show()
        return
    }
    LauncherRightPanelOverlayWindow.hide()
    if (fullWidth) {
        val bounds = LauncherEmbeddedBoundsState.fullWidthBounds() ?: Rect(0, 51, 1920, 998)
        if (tryLaunchIntentInBounds(launchContext, packageName, intent, bounds)) {
            recordAppLaunchForTraining(launchContext, packageName, intent.component?.className)
            return
        }
    } else if (customBounds != null && !customBounds.isEmpty) {
        if (tryLaunchIntentInBounds(launchContext, packageName, intent, customBounds)) {
            recordAppLaunchForTraining(launchContext, packageName, intent.component?.className)
            return
        }
    }
    startResolved(
        context = launchContext,
        packageName = packageName,
        intent = intent,
        preferEmbedded = !fullWidth,
        forceFullscreen = false,
        recordHistory = false,
    )
}

/** Launch app in the small square window covering the ADAS zone. */
internal fun launchLauncherAppInAdas(
    context: Context,
    packageName: String,
    activityName: String? = null,
) {
    if (packageName.isBlank()) return
    if (LauncherAppConfigStore.isForcedFullscreenPackage(packageName)) {
        launchLauncherAppFullscreen(context, packageName, activityName)
        return
    }
    val intent = activityName?.takeIf { it.isNotBlank() }?.let { activity ->
        Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
            setClassName(packageName, activity)
        }
    } ?: resolveLaunchIntent(context, packageName)
    if (intent == null) {
        Toast.makeText(context, "Не удалось найти запуск для $packageName", Toast.LENGTH_SHORT).show()
        return
    }
    LauncherRightPanelOverlayWindow.hide()
    if (LauncherNewSettingsOverlayWindow.isShowing() || LauncherVehicleSettingsUiState.open) {
        closeVehicleSettingsOverlay(context, restoreHiddenApps = false)
    }
    if (LauncherDialerOverlayWindow.isShowing()) {
        LauncherDialerOverlayWindow.hide(restoreHiddenApps = false)
    }
    val bounds = LauncherEmbeddedBoundsState.adasSquareBounds(context)
    if (tryLaunchIntentInBounds(
            context = context,
            packageName = packageName,
            intent = intent,
            bounds = bounds,
        )
    ) {
        LauncherHistoryTracker.recordLaunch(
            context,
            LaunchedTarget.SingleApp(packageName, intent.component?.className),
            isExplicit = true,
        )
        recordAppLaunchForTraining(context, packageName, intent.component?.className)
    }
}

/** Launch app in the right panel zone (left car strip stays visible). */
internal fun launchLauncherAppEmbedded(
    context: Context,
    packageName: String,
    activityName: String? = null,
) {
    launchWithTarget(context, packageName, activityName, embedded = true, fullscreen = false)
}

/** Launch a VD-backed window that can be moved and resized inside the work area. */
internal fun launchLauncherAppFreeWindow(
    context: Context,
    packageName: String,
    activityName: String? = null,
) {
    launchWithTarget(
        context = context,
        packageName = packageName,
        activityName = activityName,
        embedded = true,
        fullscreen = false,
        freeWindow = true,
    )
}

/** Launch app fullscreen above the bottom control strip. */
internal fun launchLauncherAppFullscreen(
    context: Context,
    packageName: String,
    activityName: String? = null,
    recordHistory: Boolean = true,
) {
    launchWithTarget(
        context = context,
        packageName = packageName,
        activityName = activityName,
        embedded = false,
        fullscreen = true,
        recordHistory = recordHistory,
    )
}



/** Launch using per-app preference: freeform embed, free window, full width, or fullscreen. */
internal fun launchLauncherApp(
    context: Context,
    packageName: String,
    activityName: String? = null,
) {
    when (LauncherAppConfigStore.appLaunchMode(context, packageName)) {
        LauncherAppLaunchMode.FULLSCREEN -> launchLauncherAppFullscreen(context, packageName, activityName)
        LauncherAppLaunchMode.FULL_WIDTH -> launchLauncherAppFullWidth(context, packageName, activityName)
        LauncherAppLaunchMode.FREE_WINDOW -> launchLauncherAppFreeWindow(context, packageName, activityName)
        LauncherAppLaunchMode.EMBEDDED -> launchLauncherAppEmbedded(context, packageName, activityName)
    }
}

internal fun launchDestinationShortcut(
    context: Context,
    rawUrl: String,
    openInProgramWindow: Boolean = false,
) {
    val normalizedUrl = normalizeDestinationLink(rawUrl)
    if (normalizedUrl == null) {
        Toast.makeText(context, R.string.launcher_destination_invalid_link, Toast.LENGTH_SHORT).show()
        return
    }
    if (LauncherNewSettingsOverlayWindow.isShowing() || LauncherVehicleSettingsUiState.open) {
        closeVehicleSettingsOverlay(context, restoreHiddenApps = false)
    }
    if (LauncherDialerOverlayWindow.isShowing()) {
        LauncherDialerOverlayWindow.hide(restoreHiddenApps = false)
    }
    val activity = LauncherHomeActivityHolder.instance
        ?.takeUnless { it.isFinishing || it.isDestroyed }
    val packages = listOf("ru.yandex.yandexnavi", "ru.yandex.yandexmaps")

    if (openInProgramWindow && LauncherVirtualDisplayManager.isVirtualDisplayModeEffective(context)) {
        val installedPackages = packages.filter { resolveLaunchIntent(context, it) != null }
        val routedPackage = LauncherVirtualDisplayManager.launchDestinationInProgramWindow(
            context = context,
            packages = installedPackages,
            resolveUrl = { pkg -> resolveDestinationUrlForPackage(context, pkg, normalizedUrl) },
        )
        if (routedPackage != null) {
            LauncherHistoryTracker.recordLaunch(
                context,
                LaunchedTarget.SingleApp(routedPackage),
                isExplicit = true,
            )
            return
        }
    }

    fun recordLaunch(packageName: String, intent: Intent, launchMode: LauncherAppLaunchMode) {
        LauncherHistoryTracker.recordLaunch(
            context,
            LaunchedTarget.SingleApp(packageName, intent.component?.className),
            isExplicit = true,
        )
        LastAppTracker.recordLaunch(context, packageName)
        LauncherActiveAppTracker.recordAppLaunchedAndResolveTaskId(
            context = context,
            packageName = packageName,
            topActivityClass = intent.component?.className,
            isFullscreen = launchMode == LauncherAppLaunchMode.FULLSCREEN,
            launchMode = launchMode,
        )
    }

    fun attemptLaunch(index: Int): Boolean {
        val packageName = packages.getOrNull(index) ?: return false
        if (resolveLaunchIntent(context, packageName) == null) return attemptLaunch(index + 1)
        val packageUrl = resolveDestinationUrlForPackage(context, packageName, normalizedUrl)
        val intent = buildDestinationViewIntent(packageName, packageUrl)
        if (LauncherVirtualDisplayManager.isVirtualDisplayModeEffective(context)) {
            val launched = LauncherVirtualDisplayManager.launchSingleApp(
                context = context,
                packageName = packageName,
                componentName = null,
                fullWidth = false,
                viewUri = packageUrl,
            )
            if (launched) {
                LauncherHistoryTracker.recordLaunch(
                    context,
                    LaunchedTarget.SingleApp(packageName),
                    isExplicit = true,
                )
            }
            return launched || attemptLaunch(index + 1)
        }
        if (activity != null && isFreeformEnabled(context)) {
            val bounds = LauncherEmbeddedBoundsState.embeddedBounds()
            if (bounds != null && tryLaunchIntentInBounds(activity, packageName, intent, bounds)) {
                recordLaunch(packageName, intent, LauncherAppLaunchMode.EMBEDDED)
                return true
            }
        }
        val launched = runCatching {
            (activity ?: context).startActivity(intent)
            recordLaunch(packageName, intent, LauncherAppLaunchMode.FULLSCREEN)
            true
        }.getOrDefault(false)
        return launched || attemptLaunch(index + 1)
    }

    if (!attemptLaunch(0)) {
        Toast.makeText(context, R.string.launcher_destination_open_failed, Toast.LENGTH_SHORT).show()
    }
}

private fun resolveDestinationUrlForPackage(
    context: Context,
    packageName: String,
    normalizedUrl: String,
): String {
    if (packageName != "ru.yandex.yandexmaps") return normalizedUrl
    val fallbackUrl = fallbackYandexMapsUrl(normalizedUrl) ?: return normalizedUrl
    val pm = context.packageManager
    val primaryResolvable = Intent(Intent.ACTION_VIEW, Uri.parse(normalizedUrl))
        .setPackage(packageName)
        .resolveActivity(pm) != null
    if (primaryResolvable) return normalizedUrl
    val fallbackResolvable = Intent(Intent.ACTION_VIEW, Uri.parse(fallbackUrl))
        .setPackage(packageName)
        .resolveActivity(pm) != null
    return if (fallbackResolvable) fallbackUrl else normalizedUrl
}

private fun launchWithTarget(
    context: Context,
    packageName: String,
    activityName: String?,
    embedded: Boolean,
    fullscreen: Boolean,
    recordHistory: Boolean = true,
    freeWindow: Boolean = false,
) {
    if (packageName.isBlank()) return
    val forcedFullscreen = LauncherAppConfigStore.isForcedFullscreenPackage(packageName)
    val effectiveFullscreen = fullscreen || forcedFullscreen
    val effectiveEmbedded = embedded && !effectiveFullscreen
    val effectiveFreeWindow = freeWindow && !effectiveFullscreen
    Log.w(
        TAG,
        "launch pkg=$packageName activity=$activityName embedded=$effectiveEmbedded fullscreen=$effectiveFullscreen",
    )
    // Prefer explicit activity (own MainActivity / multi-activity packages) over package default.
    val intent = activityName?.takeIf { it.isNotBlank() }?.let { activity ->
        Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
            setClassName(packageName, activity)
        }
    } ?: resolveLaunchIntent(context, packageName)
    if (intent == null) {
        Log.w(TAG, "No launch intent for $packageName activity=$activityName")
        Toast.makeText(
            context,
            "Не удалось найти запуск для $packageName",
            Toast.LENGTH_SHORT,
        ).show()
        return
    }
    startResolved(
        context = context,
        packageName = packageName,
        intent = intent,
        preferEmbedded = effectiveEmbedded,
        forceFullscreen = effectiveFullscreen,
        recordHistory = recordHistory,
        freeWindow = effectiveFreeWindow,
    )
}

internal fun launchAndroidSettings(context: Context) {
    val pkg = "com.android.settings"
    if (isPackageInstalled(context, pkg) && resolveLaunchIntent(context, pkg) != null) {
        launchLauncherAppEmbedded(context, pkg)
    } else {
        val intent = Intent(Settings.ACTION_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching {
            context.startActivity(intent)
        }.onFailure {
            Toast.makeText(context, "Не удалось открыть настройки Android", Toast.LENGTH_SHORT).show()
        }
    }
}

private fun launchSeatOrMirrorIntent(context: Context, packageName: String, intent: Intent) {
    LauncherAdasQuickSettingsWindow.hide()
    when (LauncherAppConfigStore.seatMirrorLaunchMode(context)) {
        SeatAndMirrorLaunchMode.EMBEDDED -> {
            startResolved(
                context = context,
                packageName = packageName,
                intent = intent,
                preferEmbedded = true,
                forceFullscreen = false,
            )
        }
        SeatAndMirrorLaunchMode.FULLSCREEN -> {
            startResolved(
                context = context,
                packageName = packageName,
                intent = intent,
                preferEmbedded = false,
                forceFullscreen = true,
            )
        }
        SeatAndMirrorLaunchMode.OVERLAY -> {
            val overlayIntent = Intent(intent).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching {
                context.startActivity(overlayIntent)
            }.onFailure { err ->
                Log.w(TAG, "Failed to launch overlay intent for $packageName", err)
                startResolved(
                    context = context,
                    packageName = packageName,
                    intent = intent,
                    preferEmbedded = true,
                    forceFullscreen = false,
                )
            }
        }
    }
}

internal fun launchSeatSettingsEmbedded(context: Context) {
    val packageName = "com.mengbo.carsettings"
    val activityName = "com.mengbo.carsettings.ui.activity_dialog.SeatDialogActivity"
    val intent = Intent("com.mengbo.carsettings.seat_settings").apply {
        setClassName(packageName, activityName)
        addCategory(Intent.CATEGORY_DEFAULT)
    }
    launchSeatOrMirrorIntent(context, packageName, intent)
}

internal fun launchMirrorAdjustSettingsEmbedded(context: Context) {
    val packageName = "com.mengbo.carsettings"
    val activityName = "com.mengbo.carsettings.ui.activity_dialog.RearviewMirrorAngleAdjustmentDialogActivity"
    val intent = Intent("com.mengbo.carsettings.mirror_adjust").apply {
        setClassName(packageName, activityName)
        addCategory(Intent.CATEGORY_DEFAULT)
    }
    launchSeatOrMirrorIntent(context, packageName, intent)
}

internal fun launchFirstResolvableApp(
    context: Context,
    packages: List<String>,
    explicitActivities: List<Pair<String, String>> = emptyList(),
) {
    for ((pkg, activity) in explicitActivities) {
        if (!isPackageInstalled(context, pkg)) continue
        val intent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
            setClassName(pkg, activity)
        }
        if (intent.resolveActivity(context.packageManager) != null) {
            startResolved(context, pkg, intent)
            return
        }
    }
    for (pkg in packages) {
        resolveLaunchIntent(context, pkg)?.let { intent ->
            startResolved(context, pkg, intent)
            return
        }
    }
    Log.w(TAG, "No launch intent for packages=$packages")
}

internal fun launchMediaPlayer(context: Context, preferredPackage: String? = null) {
    val defaultPackage = preferredPackage
        ?: LauncherAppConfigStore.defaultMediaPackage(context)
    if (!defaultPackage.isNullOrBlank() && isPackageInstalled(context, defaultPackage)) {
        launchLauncherApp(context, defaultPackage)
        return
    }
    val candidates = discoverInstalledMediaPackages(context, defaultPackage)
    launchFirstResolvableApp(
        context = context,
        packages = candidates,
        explicitActivities = MEDIA_EXPLICIT_ACTIVITIES,
    )
}

internal fun launchClimateApp(context: Context) {
    for (pkg in LAUNCHER_CLIMATE_PACKAGES) {
        if (resolveLaunchIntent(context, pkg) != null) {
            launchLauncherApp(context, pkg)
            return
        }
    }
}

internal fun launchClimateAppEmbedded(context: Context) {
    for (pkg in LAUNCHER_CLIMATE_PACKAGES) {
        if (resolveLaunchIntent(context, pkg) != null) {
            launchLauncherAppEmbedded(context, pkg)
            return
        }
    }
}

internal fun discoverAllMediaPlayerPackages(
    context: Context,
    preferredPackage: String? = LauncherAppConfigStore.defaultMediaPackage(context),
): List<String> {
    val pm = context.packageManager
    val packages = linkedSetOf<String>()

    runCatching {
        val browseIntent = Intent("android.media.browse.MediaBrowserService")
        pm.queryIntentServices(browseIntent, PackageManager.GET_META_DATA)
            .forEach { packages.add(it.serviceInfo.packageName) }
    }

    runCatching {
        val musicIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_APP_MUSIC)
        }
        pm.queryIntentActivities(musicIntent, PackageManager.MATCH_ALL)
            .forEach { packages.add(it.activityInfo.packageName) }
    }

    packages.addAll(discoverInstalledMediaPackages(context, null))

    runCatching {
        pm.getInstalledApplications(PackageManager.GET_META_DATA)
            .forEach { info ->
                val pkg = info.packageName
                if (pkg.contains("music", true) ||
                    pkg.contains("media", true) ||
                    pkg.contains("radio", true) ||
                    pkg.contains("player", true) ||
                    pkg.contains("audio", true) ||
                    pkg.contains("spotify", true) ||
                    pkg.contains("yandex", true)
                ) {
                    packages.add(pkg)
                }
            }
    }

    val installed = packages.filter { isPackageInstalled(context, it) }
    val labelsByPkg = installed.associateWith { pkg ->
        runCatching {
            pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString().lowercase()
        }.getOrDefault(pkg)
    }
    return installed
        .sortedBy { pkg -> labelsByPkg[pkg] ?: pkg }
        .prioritize(preferredPackage)
}

internal fun discoverInstalledMediaPackages(
    context: Context,
    preferredPackage: String? = LauncherAppConfigStore.defaultMediaPackage(context),
): List<String> {
    val ordered = orderedMediaPlayerPackages(LAUNCHER_MEDIA_PACKAGES)
    val installedOrdered = ordered.filter { isPackageInstalled(context, it) }
        .prioritize(preferredPackage)
    if (installedOrdered.isNotEmpty()) return installedOrdered

    val fromOem = LauncherOemAppSort.loadPriorityPackages(context)
        .filter { pkg ->
            isPackageInstalled(context, pkg) && (
                pkg.contains("multimedia") ||
                    pkg.contains("media") ||
                    pkg.contains("radio") ||
                    pkg.contains("wecarflow") ||
                    pkg.contains("music")
                )
        }
        .prioritize(preferredPackage)
    if (fromOem.isNotEmpty()) return fromOem

    return LAUNCHER_MEDIA_PACKAGES.filter { isPackageInstalled(context, it) }
        .prioritize(preferredPackage)
}

private fun List<String>.prioritize(preferredPackage: String?): List<String> {
    if (preferredPackage.isNullOrBlank() || preferredPackage !in this) return this
    return listOf(preferredPackage) + filterNot { it == preferredPackage }
}

internal fun resolveLaunchIntent(context: Context, packageName: String): Intent? {
    if (!isPackageInstalled(context, packageName)) return null

    context.packageManager.getLaunchIntentForPackage(packageName)
        ?.also { Log.d(TAG, "Resolved $packageName via getLaunchIntentForPackage: ${it.component}") }
        ?.let { return it }

    context.packageManager.getLeanbackLaunchIntentForPackage(packageName)
        ?.also { Log.d(TAG, "Resolved $packageName via getLeanbackLaunchIntentForPackage: ${it.component}") }
        ?.let { return it }

    OEM_EXPLICIT_ACTIVITIES[packageName]?.forEach { activity ->
        val intent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
            setClassName(packageName, activity)
        }
        if (intent.resolveActivity(context.packageManager) != null) {
            Log.d(TAG, "Resolved $packageName via explicit fallback: $activity")
            return intent
        }
    }

    val queryFlags = PackageManager.MATCH_DISABLED_COMPONENTS
    for (category in LAUNCH_CATEGORIES) {
        val probe = Intent(Intent.ACTION_MAIN).apply {
            category?.let { addCategory(it) }
            setPackage(packageName)
        }
        val match = context.packageManager.queryIntentActivities(probe, queryFlags)
            .bestLaunchMatch()
            ?.activityInfo
            ?: continue
        val resolved = Intent(Intent.ACTION_MAIN).apply {
            category?.let { addCategory(it) }
            setClassName(match.packageName, match.name)
            setPackage(packageName)
        }
        Log.d(TAG, "Resolved $packageName via category=$category: ${match.packageName}/${match.name}")
        return resolved
    }
    Log.w(TAG, "Unable to resolve launch intent for installed package=$packageName")
    return null
}

private fun List<ResolveInfo>.bestLaunchMatch(): ResolveInfo? =
    firstOrNull { it.activityInfo?.exported == true } ?: firstOrNull()

internal fun isPackageInstalled(context: Context, packageName: String): Boolean =
    runCatching {
        context.packageManager.getPackageInfo(packageName, 0)
        true
    }.getOrDefault(false)

/**
 * HOME launcher must start apps in a new task. With [flags]=0 the target activity was joining
 * [LauncherHomeActivity]'s singleTask stack and never surfaced on the head unit.
 */
private fun applyHomeLauncherLaunchFlags(intent: Intent) {
    intent.addFlags(
        Intent.FLAG_ACTIVITY_NEW_TASK or
            Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED,
    )
}

private fun startResolved(
    context: Context,
    packageName: String,
    intent: Intent,
    preferEmbedded: Boolean = true,
    forceFullscreen: Boolean = false,
    recordHistory: Boolean = true,
    freeWindow: Boolean = false,
) {
    cancelPendingMinimizeTasks()
    val activity = context.findLauncherActivity()
    val launchIntent = Intent(intent).apply {
        if (action.isNullOrBlank()) action = Intent.ACTION_MAIN
        if (categories?.isEmpty() != false) addCategory(Intent.CATEGORY_LAUNCHER)
    }
    val component = launchIntent.component
    val forcedFullscreen = LauncherAppConfigStore.isForcedFullscreenPackage(packageName)
    val effectiveFullscreen = forceFullscreen || forcedFullscreen
    val effectiveEmbedded = preferEmbedded && !effectiveFullscreen
    val effectiveFreeWindow = freeWindow && !effectiveFullscreen
    val modeStr = when {
        effectiveFullscreen -> "FULLSCREEN"
        effectiveFreeWindow -> "FREE_WINDOW"
        effectiveEmbedded -> "EMBEDDED"
        else -> "FULL_WIDTH"
    }
    Log.w(
        TAG,
        "startResolved pkg=$packageName component=$component embedded=$effectiveEmbedded fullscreen=$effectiveFullscreen mode=$modeStr",
    )

    val flagsHex = "0x" + Integer.toHexString(launchIntent.flags)
    val targetBounds = if (effectiveFullscreen) {
        LauncherEmbeddedBoundsState.fullScreenBounds()
    } else if (effectiveEmbedded || effectiveFreeWindow) {
        LauncherEmbeddedBoundsState.embeddedBounds()
    } else {
        LauncherEmbeddedBoundsState.fullWidthBounds()
    }
    val extrasMap = launchIntent.extras?.let { bundle ->
        runCatching {
            bundle.keySet().associateWith { bundle.get(it)?.toString().orEmpty() }
        }.getOrNull()
    }

    vad.dashing.tbox.DclLogRecorder.logAppLaunch(
        packageName = packageName,
        component = component?.flattenToString(),
        intentAction = launchIntent.action,
        intentCategories = launchIntent.categories,
        intentFlags = flagsHex,
        preferEmbedded = effectiveEmbedded,
        forceFullscreen = effectiveFullscreen,
        bounds = targetBounds,
        extras = extrasMap,
    )

    LauncherNavLogger.logAppLaunch(
        packageName = packageName,
        component = component?.flattenToString(),
        intentAction = launchIntent.action,
        intentFlags = flagsHex,
        mode = modeStr,
        bounds = targetBounds,
        strategy = "startResolved (freeformEnabled=${isFreeformEnabled(context)})",
        success = true,
    )
    recordAppLaunchForTraining(context, packageName, component?.className)

    LauncherRightPanelOverlayWindow.hide()
    if (LauncherNewSettingsOverlayWindow.isShowing() || LauncherVehicleSettingsUiState.open) {
        closeVehicleSettingsOverlay(context, restoreHiddenApps = false)
    }
    if (LauncherDialerOverlayWindow.isShowing()) {
        LauncherDialerOverlayWindow.hide(restoreHiddenApps = false)
    }
    if (recordHistory && !isStockAvmPackage(packageName)) {
        LauncherHistoryTracker.recordLaunch(
            context,
            LaunchedTarget.SingleApp(packageName, component?.className),
            isExplicit = true,
        )
    }

    if (LauncherVirtualDisplayManager.isVirtualDisplayModeEffective(context)) {
        if (!effectiveFullscreen) {
            LauncherVirtualDisplayManager.launchSingleApp(
                context = context,
                packageName = packageName,
                componentName = component?.flattenToString(),
                fullWidth = !effectiveEmbedded,
                freeWindow = effectiveFreeWindow,
            )
            return
        }
        if (shouldPrepareVirtualDisplaysForFullscreenLaunch(packageName)) {
            // FULLSCREEN in Virtual Display mode: hide VDs and launch on default display (display 0) over the launcher.
            LauncherVirtualDisplayManager.prepareForDefaultDisplayFullscreen(context, packageName) {
                launchFullscreenOnDefaultDisplay(
                    context = context,
                    activity = activity,
                    packageName = packageName,
                    launchIntent = launchIntent,
                    component = component,
                    targetBounds = targetBounds,
                )
            }
        } else {
            // Stock AVM (com.mengbo.avm) is coordinated by LauncherAvmRepository via avm_state;
            // avoid hiding/clearing VD state before AVM actually activates.
            launchFullscreenOnDefaultDisplay(
                context = context,
                activity = activity,
                packageName = packageName,
                launchIntent = launchIntent,
                component = component,
                targetBounds = targetBounds,
            )
        }
        return
    }
    if (forcedFullscreen) {
        launchFullscreenOnDefaultDisplay(
            context = context,
            activity = activity,
            packageName = packageName,
            launchIntent = launchIntent,
            component = component,
            targetBounds = targetBounds,
        )
        return
    }
    if (LauncherAppConfigStore.experimentalVirtualDisplayMode(context)) {
        LauncherVirtualDisplayManager.notifyLimitedModeWarningOnLaunchIfFallback(context)
    }

    // Default: freeform in the right-panel zone. Optional per-app fullscreen.
    if (activity != null && isFreeformEnabled(context)) {
        val bounds = when {
            forceFullscreen -> LauncherEmbeddedBoundsState.fullScreenBounds()
            preferEmbedded -> LauncherEmbeddedBoundsState.embeddedBounds()
            else -> LauncherEmbeddedBoundsState.fullWidthBounds()
        }
        if (bounds != null && tryLaunchIntentInBounds(activity, packageName, launchIntent, bounds)) {
            return
        }
    }

    if (activity is LauncherHomeActivity) {
        if (dispatchLaunchViaService(
                context = context,
                packageName = packageName,
                component = component,
                preferEmbedded = preferEmbedded,
                forceFullscreen = forceFullscreen,
            )
        ) {
            return
        }
        showLaunchFailed(context, packageName, component, null)
        return
    }

    if (isFreeformEnabled(context)) {
        val bounds = when {
            forceFullscreen -> LauncherEmbeddedBoundsState.fullScreenBounds()
            preferEmbedded -> LauncherEmbeddedBoundsState.embeddedBounds()
            else -> LauncherEmbeddedBoundsState.fullWidthBounds()
        }
        if (bounds != null && tryLaunchIntentInBounds(context, packageName, launchIntent, bounds)) {
            return
        }
    }

    val resolvedMode = when {
        forceFullscreen -> LauncherAppLaunchMode.FULLSCREEN
        freeWindow -> LauncherAppLaunchMode.FREE_WINDOW
        preferEmbedded -> LauncherAppLaunchMode.EMBEDDED
        else -> LauncherAppLaunchMode.FULL_WIDTH
    }

    if (component != null && tryStartMainActivity(context, packageName, component, activity)) {
        if (shouldTrackFullscreenExternalApp(packageName)) {
            LastAppTracker.recordLaunch(context, packageName)
            LauncherActiveAppTracker.recordAppLaunchedAndResolveTaskId(
                context = context,
                packageName = packageName,
                topActivityClass = component.className,
                isFullscreen = forceFullscreen,
                launchMode = resolvedMode,
            )
        }
        return
    }

    val fallbackIntent = Intent(launchIntent).apply {
        applyHomeLauncherLaunchFlags(this)
    }
    runCatching { (activity ?: context).startActivity(fallbackIntent) }
        .onSuccess {
            if (shouldTrackFullscreenExternalApp(packageName)) {
                LastAppTracker.recordLaunch(context, packageName)
                LauncherActiveAppTracker.recordAppLaunchedAndResolveTaskId(
                    context = context,
                    packageName = packageName,
                    topActivityClass = component?.className,
                    isFullscreen = forceFullscreen,
                    launchMode = resolvedMode,
                )
            }
            Log.w(TAG, "startActivity OK pkg=$packageName")
            LauncherNavLogger.logAppLaunch(
                packageName = packageName,
                component = component?.flattenToString(),
                intentAction = fallbackIntent.action,
                intentFlags = "0x" + Integer.toHexString(fallbackIntent.flags),
                mode = modeStr,
                bounds = targetBounds,
                strategy = "fallback startActivity",
                success = true,
            )
            return
        }
        .onFailure { err ->
            Log.w(TAG, "startActivity failed pkg=$packageName", err)
            showLaunchFailed(context, packageName, component, err)
        }
}

private fun dispatchLaunchViaService(
    context: Context,
    packageName: String = "",
    component: ComponentName? = null,
    preferEmbedded: Boolean = true,
    forceFullscreen: Boolean = false,
): Boolean =
    runCatching {
        val app = context.applicationContext
        val serviceIntent = Intent(app, BackgroundService::class.java).apply {
            action = BackgroundService.ACTION_LAUNCH_APP
            putExtra(BackgroundService.EXTRA_LAUNCH_PACKAGE, packageName)
            putExtra(BackgroundService.EXTRA_LAUNCH_EMBEDDED, preferEmbedded && !forceFullscreen)
            putExtra(BackgroundService.EXTRA_LAUNCH_FULLSCREEN, forceFullscreen)
            component?.let {
                putExtra(BackgroundService.EXTRA_LAUNCH_COMPONENT, it.flattenToString())
            }
        }
        app.startService(serviceIntent)
        Log.w(
            TAG,
            "service dispatch action=${serviceIntent.action} pkg=$packageName embedded=${preferEmbedded && !forceFullscreen} fullscreen=$forceFullscreen",
        )
        true
    }.onFailure {
        Log.w(TAG, "service dispatch failed pkg=$packageName", it)
    }.isSuccess

private fun Context.findLauncherActivity(): Activity? {
    var ctx: Context? = this
    while (ctx is android.content.ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return this as? Activity
}

private fun showLaunchFailed(
    context: Context,
    packageName: String,
    component: ComponentName?,
    error: Throwable?,
) {
    Log.e(TAG, "All launch strategies failed for $packageName component=$component", error)
    LauncherNavLogger.logNavError(
        action = "APP_LAUNCH",
        source = "showLaunchFailed",
        reason = "All launch strategies failed for package=$packageName component=$component",
        error = error,
    )
    Toast.makeText(
        context,
        "Не удалось открыть ${packageName.substringAfterLast('.')}",
        Toast.LENGTH_LONG,
    ).show()
}

internal fun isStockAvmPackage(packageName: String?): Boolean =
    packageName == LauncherAppConfigStore.STOCK_AVM_PACKAGE

/**
 * Stock OEM AVM (`com.mengbo.avm`) is managed by [LauncherAvmRepository] via
 * `Settings.Global.avm_state` and may exit immediately without creating a long-lived task.
 * Tracking it as a fullscreen external app sets `hiddenForExternalApp = true` and can wedge
 * Virtual Display focus on [LauncherVdPauseActivity] if AVM does not activate.
 */
internal fun shouldTrackFullscreenExternalApp(packageName: String): Boolean =
    !isStockAvmPackage(packageName)

internal fun shouldPrepareVirtualDisplaysForFullscreenLaunch(packageName: String): Boolean =
    !isStockAvmPackage(packageName)

private fun launchFullscreenOnDefaultDisplay(
    context: Context,
    activity: Activity?,
    packageName: String,
    launchIntent: Intent,
    component: ComponentName?,
    targetBounds: Rect?,
) {
    val defaultDisplayOpts = ActivityOptions.makeBasic()
        .setLaunchDisplayId(Display.DEFAULT_DISPLAY)
        .toBundle()
    val fallbackIntent = Intent(launchIntent).apply {
        applyHomeLauncherLaunchFlags(this)
    }
    val launched = runCatching {
        (activity ?: context).startActivity(fallbackIntent, defaultDisplayOpts)
        true
    }.onFailure { err ->
        Log.w(TAG, "launchFullscreenOnDefaultDisplay startActivity failed pkg=$packageName", err)
    }.getOrDefault(false)

    if (launched || (component != null && tryStartMainActivity(context, packageName, component, activity))) {
        val trackExternalApp = shouldTrackFullscreenExternalApp(packageName)
        if (trackExternalApp) {
            LastAppTracker.recordLaunch(context, packageName)
            LauncherActiveAppTracker.recordAppLaunchedAndResolveTaskId(
                context = context,
                packageName = packageName,
                topActivityClass = component?.className,
                isFullscreen = true,
                launchMode = LauncherAppLaunchMode.FULLSCREEN,
            )
        }
        LauncherNavLogger.logAppLaunch(
            packageName = packageName,
            component = component?.flattenToString(),
            intentAction = fallbackIntent.action,
            intentFlags = "0x" + Integer.toHexString(fallbackIntent.flags),
            mode = "FULLSCREEN",
            bounds = targetBounds,
            strategy = if (trackExternalApp) {
                "virtualDisplay->defaultDisplayFullscreen"
            } else {
                "virtualDisplay->defaultDisplayFullscreen(stockAvm)"
            },
            success = true,
        )
        return
    }
    showLaunchFailed(context, packageName, component, null)
}

private fun tryStartMainActivity(
    context: Context,
    packageName: String,
    component: ComponentName,
    activity: Activity?,
): Boolean {
    val launcherApps = context.getSystemService(LauncherApps::class.java) ?: return false
    val options = activity?.let {
        ActivityOptions.makeBasic().toBundle()
    }
    return runCatching {
        launcherApps.startMainActivity(component, Process.myUserHandle(), null, options)
    }.onSuccess {
        Log.w(TAG, "LauncherApps.startMainActivity OK pkg=$packageName component=$component")
    }.onFailure {
        Log.w(TAG, "LauncherApps.startMainActivity failed pkg=$packageName component=$component", it)
    }.isSuccess
}
