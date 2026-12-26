package vad.dashing.tbox

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.MediaMetadata
import android.media.Rating
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import android.graphics.Bitmap
import android.provider.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import vad.dashing.tbox.ui.launcher.ExperimentalPlayerLaunchMode
import vad.dashing.tbox.ui.launcher.LauncherAppConfigStore
import vad.dashing.tbox.ui.launcher.LauncherBinderStormMonitor
import vad.dashing.tbox.ui.launcher.launchLauncherApp
import vad.dashing.tbox.ui.launcher.removeAppTaskWindow
import vad.dashing.tbox.ui.launcher.stopMbCanRadioIfPlaying
import vad.dashing.tbox.ui.launcher.switchMbCanAudioSourceToRadio
import java.util.LinkedHashSet

const val MUSIC_WIDGET_DATA_KEY = "musicWidget"
internal const val BLUETOOTH_MEDIA_PACKAGE = "com.android.bluetooth"
internal const val STOCK_RADIO_MEDIA_PACKAGE = "mbcan.stock.radio"
internal const val STOCK_RADIO_PACKAGE_LOCAL = "com.wt.multimedia.local"
internal const val STOCK_RADIO_PACKAGE_AUTOPAI = "com.wt.autopai.radio"

internal fun isStockRadioControllerPackage(packageName: String?): Boolean {
    val normalized = packageName?.trim()?.lowercase().orEmpty()
    return normalized == STOCK_RADIO_MEDIA_PACKAGE ||
        normalized == STOCK_RADIO_PACKAGE_LOCAL ||
        normalized == STOCK_RADIO_PACKAGE_AUTOPAI
}

internal fun findPackagesStartingPlayback(
    previousPlayingByPackage: Map<String, Boolean>,
    currentPlayingByPackage: Map<String, Boolean>,
    notifyOnStart: Boolean,
): List<String> {
    if (!notifyOnStart) return emptyList()
    return currentPlayingByPackage.entries
        .filter { (pkg, isPlayingNow) ->
            isPlayingNow &&
                !isStockRadioControllerPackage(pkg) &&
                previousPlayingByPackage[pkg] != true
        }
        .map { it.key }
}

internal fun shouldStopRadioOnSessionStates(
    previousPlayingByPackage: Map<String, Boolean>,
    currentPlayingByPackage: Map<String, Boolean>,
    notifyOnStart: Boolean,
): Boolean = findPackagesStartingPlayback(
    previousPlayingByPackage = previousPlayingByPackage,
    currentPlayingByPackage = currentPlayingByPackage,
    notifyOnStart = notifyOnStart,
).isNotEmpty()

internal fun advancePreviousPlayingSnapshot(
    previousPlayingByPackage: Map<String, Boolean>,
    currentPlayingByPackage: Map<String, Boolean>,
    hasInitialSnapshot: Boolean,
    notifyOnStart: Boolean,
): Map<String, Boolean> {
    if (!hasInitialSnapshot || notifyOnStart) {
        return currentPlayingByPackage
    }
    val merged = LinkedHashMap<String, Boolean>()
    currentPlayingByPackage.forEach { (pkg, isPlayingNow) ->
        if (isPlayingNow &&
            !isStockRadioControllerPackage(pkg) &&
            previousPlayingByPackage[pkg] != true
        ) {
            merged[pkg] = false
        } else {
            merged[pkg] = isPlayingNow
        }
    }
    return merged
}

/**
 * Picks the best media session package to resume or control next/previous track.
 * Keeps affinity to the player that was paused or played most recently instead of
 * falling back to Bluetooth (which `orderedMediaPlayerPackages` sorts first).
 */
internal fun selectPreferredMediaPackageForResume(
    availablePackages: List<String>,
    playingPackages: Set<String>,
    preferredPackage: String? = null,
    lastPausedPackage: String? = null,
    lastPlayingPackage: String? = null,
): String? {
    if (availablePackages.isEmpty()) return null
    val availableSet = availablePackages.toSet()
    availablePackages.firstOrNull { it in playingPackages }?.let { return it }
    val normalizedPreferred = preferredPackage?.let(::canonicalMediaPlayerPackage)
    if (normalizedPreferred != null && normalizedPreferred in availableSet) {
        return normalizedPreferred
    }
    val normalizedLastPaused = lastPausedPackage?.let(::canonicalMediaPlayerPackage)
    if (normalizedLastPaused != null && normalizedLastPaused in availableSet) {
        return normalizedLastPaused
    }
    val normalizedLastPlaying = lastPlayingPackage?.let(::canonicalMediaPlayerPackage)
    if (normalizedLastPlaying != null && normalizedLastPlaying in availableSet) {
        return normalizedLastPlaying
    }
    return availablePackages.firstOrNull { it != BLUETOOTH_MEDIA_PACKAGE } ?: availablePackages.first()
}

/** After [launchPlayerApp] from a cold start, re-send play if session still not playing (matches widget auto-play verify). */
private const val LAUNCH_PLAYER_VERIFY_DELAY_MS = 4000L
/** After manual play button launch: if session exists but still paused, send one more play command. */
private const val LAUNCH_PLAYER_MANUAL_LATE_PLAY_RETRY_DELAY_MS = 7000L
/** Poll cadence for early play/session detection after external player launch. */
private const val PLAYER_LAUNCH_STATE_POLL_MS = 500L
/** Coalescing window for non-transition playback state callbacks (e.g. bursts from Yandex Radio). */
private const val PLAYBACK_STATE_PUBLISH_COALESCE_MS = 250L

internal data class CachedMediaMetadata(
    val track: String = "",
    val artist: String = "",
    val durationMs: Long = 0L,
    val isLiked: Boolean? = null,
)

internal data class CachedPlaybackState(
    val positionMs: Long = 0L,
    val playbackSpeed: Float = 1f,
    val positionUpdateTimeMs: Long = 0L,
    val isPlaying: Boolean = false,
    val supportsLike: Boolean = false,
)

internal fun shouldPublishPlaybackStateImmediately(
    previous: CachedPlaybackState?,
    current: CachedPlaybackState,
): Boolean {
    if (previous == null) return true
    return previous.isPlaying != current.isPlaying ||
        previous.supportsLike != current.supportsLike ||
        previous.playbackSpeed != current.playbackSpeed
}

internal fun shouldSkipRedundantPlaybackStatePublish(
    previous: CachedPlaybackState?,
    current: CachedPlaybackState,
): Boolean {
    if (previous == null) return false
    return previous == current
}

enum class SupportedMediaPlayer(
    val packageName: String,
    val titleRes: Int,
    val iconRes: Int
) {
    BLUETOOTH_PHONE(
        packageName = BLUETOOTH_MEDIA_PACKAGE,
        titleRes = R.string.launcher_vs_bluetooth,
        iconRes = R.drawable.player_bluetooth
    ),
    STOCK_RADIO(
        packageName = STOCK_RADIO_MEDIA_PACKAGE,
        titleRes = R.string.media_player_stock_radio,
        iconRes = R.drawable.radio_vtkb246z55e9
    );

    companion object {
        fun fromPackage(packageName: String): SupportedMediaPlayer? {
            val normalizedPackage = packageName.trim().lowercase()
            if (normalizedPackage.isBlank()) return null
            return entries.firstOrNull { it.packageName == normalizedPackage }
        }
    }
}

data class MediaPlayerState(
    /** Non-null when [packageName] matches a built-in entry; otherwise UI uses a generic icon/label. */
    val player: SupportedMediaPlayer?,
    val artist: String = "",
    val track: String = "",
    val durationMs: Long = 0L,
    val positionMs: Long = 0L,
    val playbackSpeed: Float = 1f,
    val positionUpdateTimeMs: Long = 0L,
    val isPlaying: Boolean = false,
    val hasSession: Boolean = false,
    val isLiked: Boolean? = null,
    val supportsLike: Boolean = false,
)

data class MediaWidgetState(
    val player: SupportedMediaPlayer? = null,
    val artist: String = "",
    val track: String = "",
    val durationMs: Long = 0L,
    val positionMs: Long = 0L,
    val playbackSpeed: Float = 1f,
    val positionUpdateTimeMs: Long = 0L,
    val isPlaying: Boolean = false,
    val controlsAvailable: Boolean = false,
    val notificationAccessGranted: Boolean = false,
    val isLiked: Boolean? = null,
    val supportsLike: Boolean = false,
)

/**
 * Canonical package name for media widget selection and MediaSession matching.
 * Accepts any plausible Android package id (launcher apps); known players use enum aliases.
 */
fun canonicalMediaPlayerPackage(raw: String): String? {
    val trimmed = raw.trim().lowercase()
    if (trimmed.isBlank()) return null
    val mapped = when (trimmed) {
        "ru.yandex.radio" -> "ru.yandex.mobile.fmradio"
        else -> trimmed
    }
    SupportedMediaPlayer.fromPackage(mapped)?.packageName?.let { return it }
    if (!mapped.contains('.')) return null
    if (mapped.length > 200) return null
    if (mapped.any { ch ->
            ch !in 'a'..'z' && ch !in '0'..'9' && ch != '.' && ch != '_'
        }
    ) {
        return null
    }
    return mapped
}

fun normalizeMediaPlayerPackages(rawPackages: Collection<String>): Set<String> {
    val out = LinkedHashSet<String>()
    for (raw in rawPackages) {
        canonicalMediaPlayerPackage(raw)?.let { out.add(it) }
    }
    return out
}

fun defaultMediaPlayerPackages(): Set<String> = emptySet()

fun orderedMediaPlayerPackages(rawPackages: Collection<String>): List<String> {
    val orderedUnique = LinkedHashSet<String>()
    for (raw in rawPackages) {
        canonicalMediaPlayerPackage(raw)?.let { orderedUnique.add(it) }
    }
    if (orderedUnique.isEmpty()) return emptyList()
    val knownOrdered = SupportedMediaPlayer.entries
        .map { it.packageName }
        .filter { it in orderedUnique }
    val knownSet = knownOrdered.toSet()
    val extras = orderedUnique.filter { it !in knownSet }
    return knownOrdered + extras
}

fun resolveMediaPlayersForWidget(config: FloatingDashboardWidgetConfig): Set<String> {
    if (config.dataKey != MUSIC_WIDGET_DATA_KEY) return emptySet()
    val selected = normalizeMediaPlayerPackages(config.mediaPlayers)
    return if (selected.isEmpty()) defaultMediaPlayerPackages() else selected
}

fun resolveSelectedMediaPlayerForWidget(config: FloatingDashboardWidgetConfig): String {
    return canonicalMediaPlayerPackage(config.mediaSelectedPlayer).orEmpty()
}

fun collectMediaPlayersFromWidgetConfigs(
    configs: List<FloatingDashboardWidgetConfig>
): Set<String> {
    return configs
        .asSequence()
        .filter { it.dataKey == MUSIC_WIDGET_DATA_KEY }
        .flatMap { resolveMediaPlayersForWidget(it).asSequence() }
        .toSet()
}

object SharedMediaControlService {
    private val launchPlayerVerifyExceptionHandler = CoroutineExceptionHandler { _, throwable ->
        runCatching {
            TboxRepository.addLog("ERROR", "MediaControl", "Launch verify error: ${throwable.message}")
        }
    }
    private val launchPlayerVerifyScope =
        CoroutineScope(SupervisorJob() + Dispatchers.Default + launchPlayerVerifyExceptionHandler)
    private val callbackHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var appContext: Context? = null
    private var mediaSessionManager: MediaSessionManager? = null
    private var activeSessionsListenerRegistered: Boolean = false
    private var listenerComponent: ComponentName? = null
    private var notificationAccessGranted: Boolean = false

    private val sourceSelections = mutableMapOf<String, Set<String>>()
    private var requestedPackages: Set<String> = emptySet()

    private val controllers = mutableMapOf<String, MediaController>()
    private val controllerCallbacks = mutableMapOf<String, MediaController.Callback>()
    private val radioMonitorControllers = mutableMapOf<String, MediaController>()
    private val radioMonitorCallbacks = mutableMapOf<String, MediaController.Callback>()
    private val metadataByPackage = mutableMapOf<String, CachedMediaMetadata>()
    private val playbackStateByPackage = mutableMapOf<String, CachedPlaybackState>()
    private val albumArtByPackage = mutableMapOf<String, Bitmap?>()
    private val albumArtKeyByPackage = mutableMapOf<String, String?>()
    private var pendingPublishScheduled: Boolean = false
    private val coalescedPublishRunnable = Runnable {
        synchronized(this@SharedMediaControlService) {
            if (!pendingPublishScheduled) return@synchronized
            pendingPublishScheduled = false
            publishPlayerStatesLocked()
        }
    }

    private val coldStartRetryJobs = mutableMapOf<String, Job>()
    private val lateSessionRetryJobs = mutableMapOf<String, Job>()
    private var previousActivePlayingByPackage: Map<String, Boolean> = emptyMap()
    private var lastPlayingPackage: String? = null
    private var lastPausedPackage: String? = null
    private var hasInitialSessionSnapshot: Boolean = false

    private val _playerStates = MutableStateFlow<Map<String, MediaPlayerState>>(emptyMap())
    val playerStates: StateFlow<Map<String, MediaPlayerState>> = _playerStates.asStateFlow()

    fun refreshActiveSessions(context: Context) {
        var shouldStopRadio = false
        synchronized(this) {
            initializeLocked(context)
            updateNotificationAccessLocked()
            if (!notificationAccessGranted) return
            startMonitoringLocked()
            shouldStopRadio = syncControllersLocked(
                notifyOnStart = hasInitialSessionSnapshot,
                refreshExistingSnapshots = requestedPackages.isNotEmpty(),
            )
            publishPlayerStatesLocked()
        }
        if (shouldStopRadio) {
            stopMbCanRadioIfPlaying(context)
        }
    }

    internal fun scheduleRapidCloseTaskWindow(appContext: Context, packageName: String) {
        launchPlayerVerifyScope.launch {
            delay(300L)
            removeAppTaskWindow(appContext, packageName)
        }
    }

    private val activeSessionsListener = MediaSessionManager.OnActiveSessionsChangedListener {
            activeControllers ->
        var ctxForRadioStop: Context? = null
        val shouldStopRadio = synchronized(this) {
            if (!notificationAccessGranted) return@OnActiveSessionsChangedListener
            val stopRadio = syncControllersLocked(
                activeControllers = activeControllers.orEmpty(),
                notifyOnStart = true,
            )
            if (requestedPackages.isNotEmpty()) {
                publishPlayerStatesLocked()
            }
            ctxForRadioStop = appContext
            stopRadio
        }
        if (shouldStopRadio) {
            stopMbCanRadioIfPlaying(ctxForRadioStop)
        }
    }

    fun updateSourceSelection(
        context: Context,
        sourceId: String,
        mediaPackages: Set<String>
    ) {
        if (sourceId.isBlank()) return
        synchronized(this) {
            initializeLocked(context)
            val normalized = normalizeMediaPlayerPackages(mediaPackages)
            if (normalized.isEmpty()) {
                sourceSelections.remove(sourceId)
            } else {
                sourceSelections[sourceId] = normalized
            }
            refreshRequestedPackagesLocked()
        }
    }

    fun clearSourceSelection(sourceId: String) {
        if (sourceId.isBlank()) return
        synchronized(this) {
            sourceSelections.remove(sourceId)
            refreshRequestedPackagesLocked()
        }
    }

    fun resolveWidgetState(
        selectedPackages: Set<String>,
        currentStates: Map<String, MediaPlayerState> = playerStates.value,
        preferredPackage: String = ""
    ): MediaWidgetState {
        val refreshedStates = synchronized(this) {
            updateNotificationAccessLocked()
            if (requestedPackages.isNotEmpty() &&
                notificationAccessGranted &&
                _playerStates.value.isEmpty()
            ) {
                startMonitoringLocked()
                syncControllersLocked()
                publishPlayerStatesLocked()
            }
            _playerStates.value
        }
        val effectiveStates = if (refreshedStates.isNotEmpty() || currentStates.isEmpty()) {
            refreshedStates
        } else {
            currentStates
        }
        val orderedSelected = orderedMediaPlayerPackages(selectedPackages)
        if (orderedSelected.isEmpty()) {
            return MediaWidgetState(notificationAccessGranted = isNotificationAccessGranted())
        }

        val normalizedPreferred = normalizeMediaPlayerPackages(listOf(preferredPackage)).firstOrNull()
        val prioritizedPackages = if (normalizedPreferred != null && normalizedPreferred in orderedSelected) {
            listOf(normalizedPreferred) + orderedSelected.filterNot { it == normalizedPreferred }
        } else {
            orderedSelected
        }

        val selectedState = if (normalizedPreferred != null) {
            effectiveStates[normalizedPreferred]
        } else {
            val candidates = prioritizedPackages.mapNotNull { effectiveStates[it] }
            candidates.firstOrNull { it.isPlaying }
                ?: candidates.firstOrNull { it.track.isNotBlank() || it.artist.isNotBlank() }
                ?: candidates.firstOrNull { it.hasSession }
        }

        val fallbackPlayer = selectedState?.player
            ?: SupportedMediaPlayer.fromPackage(prioritizedPackages.firstOrNull().orEmpty())

        return MediaWidgetState(
            player = fallbackPlayer,
            artist = selectedState?.artist.orEmpty(),
            track = selectedState?.track.orEmpty(),
            durationMs = selectedState?.durationMs ?: 0L,
            positionMs = selectedState?.positionMs ?: 0L,
            playbackSpeed = selectedState?.playbackSpeed ?: 1f,
            positionUpdateTimeMs = selectedState?.positionUpdateTimeMs ?: 0L,
            isPlaying = selectedState?.isPlaying == true,
            controlsAvailable = selectedState?.hasSession == true,
            notificationAccessGranted = isNotificationAccessGranted(),
            isLiked = selectedState?.isLiked,
            supportsLike = selectedState?.supportsLike == true,
        )
    }

    fun albumArtFor(packageName: String): Bitmap? = synchronized(this) {
        albumArtByPackage[packageName]
    }

    fun skipToPrevious(selectedPackages: Set<String>, preferredPackage: String = "") {
        synchronized(this) {
            syncControllersLocked()
            resolveControllerLocked(
                selectedPackages = selectedPackages,
                preferredPackage = preferredPackage,
                strictPreferred = preferredPackage.isNotBlank()
            )
                ?.transportControls
                ?.skipToPrevious()
        }
    }

    fun playPause(
        context: Context,
        selectedPackages: Set<String>,
        preferredPackage: String = "",
        keepPlayerForeground: Boolean = false,
        launchAppIfNeeded: Boolean = true,
    ) {
        if (canonicalMediaPlayerPackage(preferredPackage) == STOCK_RADIO_MEDIA_PACKAGE) {
            switchMbCanAudioSourceToRadio(context)
            return
        }
        var controllerHandled = false
        var startedOtherPlayback = false
        synchronized(this) {
            syncControllersLocked()
            val controller = resolveControllerLocked(
                selectedPackages = selectedPackages,
                preferredPackage = preferredPackage,
                strictPreferred = preferredPackage.isNotBlank() && launchAppIfNeeded,
            ) ?: if (!launchAppIfNeeded) {
                resolveControllerLocked(
                    selectedPackages = selectedPackages,
                    preferredPackage = preferredPackage,
                    strictPreferred = false,
                )
            } else {
                null
            }
            if (controller != null) {
                val isPlaying = controller.playbackState.isPlayingState()
                if (isPlaying) {
                    canonicalMediaPlayerPackage(controller.packageName)?.let { lastPausedPackage = it }
                    controller.transportControls.pause()
                } else {
                    canonicalMediaPlayerPackage(controller.packageName)?.let { lastPlayingPackage = it }
                    controller.transportControls.play()
                    startedOtherPlayback = !isStockRadioControllerPackage(controller.packageName)
                }
                controllerHandled = true
            }
        }
        if (startedOtherPlayback) {
            stopMbCanRadioIfPlaying(context)
        }
        if (controllerHandled) return

        val targetPackage = resolveTargetPackage(
            selectedPackages = selectedPackages,
            preferredPackage = preferredPackage
        ) ?: return
        if (!isStockRadioControllerPackage(targetPackage)) {
            stopMbCanRadioIfPlaying(context)
        }
        val appContext = context.applicationContext
        sendMediaPlayKeyEvent(appContext, targetPackage)
        if (!launchAppIfNeeded) {
            scheduleLateSessionPlayRetryIfNeeded(appContext, targetPackage)
            return
        }
        launchPlayerApp(
            appContext,
            targetPackage,
            scheduleColdStartPlayRetry = true,
            keepPlayerForeground = keepPlayerForeground,
            scheduleLateSessionPlayRetry = true
        )
    }

    fun toggleLike(selectedPackages: Set<String>, preferredPackage: String = "") {
        synchronized(this) {
            syncControllersLocked()
            val controller = resolveControllerLocked(
                selectedPackages = selectedPackages,
                preferredPackage = preferredPackage,
                strictPreferred = preferredPackage.isNotBlank(),
            ) ?: return
            val playbackState = controller.playbackState
            val canRate = ((playbackState?.actions ?: 0L) and PlaybackState.ACTION_SET_RATING) != 0L
            if (canRate) {
                val metadata = controller.metadata
                val current = metadata.extractUserRating()
                val likedNow = current?.isRated == true &&
                    current.ratingStyle == Rating.RATING_HEART &&
                    current.hasHeart()
                controller.transportControls.setRating(Rating.newHeartRating(!likedNow))
                return
            }
            playbackState.likeCustomAction()?.let { action ->
                controller.transportControls.sendCustomAction(action.action, action.extras)
            }
        }
    }

    fun play(
        context: Context,
        selectedPackages: Set<String>,
        preferredPackage: String = "",
        keepPlayerForeground: Boolean = false // anymani: опция для отключения возврата лаунчера
    ) {
        if (canonicalMediaPlayerPackage(preferredPackage) == STOCK_RADIO_MEDIA_PACKAGE) {
            switchMbCanAudioSourceToRadio(context)
            return
        }
        var controllerHandled = false
        var startedOtherPlayback = false
        synchronized(this) {
            syncControllersLocked()
            val controller = resolveControllerLocked(
                selectedPackages = selectedPackages,
                preferredPackage = preferredPackage,
                strictPreferred = preferredPackage.isNotBlank()
            )
            if (controller != null) {
                if (!controller.playbackState.isPlayingState()) {
                    controller.transportControls.play()
                }
                startedOtherPlayback = !isStockRadioControllerPackage(controller.packageName)
                controllerHandled = true
            }
        }
        if (startedOtherPlayback) {
            stopMbCanRadioIfPlaying(context)
        }
        if (controllerHandled) return

        val targetPackage = resolveTargetPackage(
            selectedPackages = selectedPackages,
            preferredPackage = preferredPackage
        ) ?: return
        if (!isStockRadioControllerPackage(targetPackage)) {
            stopMbCanRadioIfPlaying(context)
        }
        sendMediaPlayKeyEvent(context.applicationContext, targetPackage)
        launchPlayerApp(
            context.applicationContext,
            targetPackage, scheduleColdStartPlayRetry = true,
            keepPlayerForeground = keepPlayerForeground, // anymani: передаём флаг в launchPlayerApp
            scheduleLateSessionPlayRetry = true
        )
    }

    fun skipToNext(selectedPackages: Set<String>, preferredPackage: String = "") {
        synchronized(this) {
            syncControllersLocked()
            resolveControllerLocked(
                selectedPackages = selectedPackages,
                preferredPackage = preferredPackage,
                strictPreferred = preferredPackage.isNotBlank()
            )
                ?.transportControls
                ?.skipToNext()
        }
    }

    /**
     * Explicitly pauses currently playing media without toggling a paused session into play.
     * Remembers the paused package so a subsequent [resumeActive] targets the same player.
     */
    fun pauseActive(context: Context): String? {
        return synchronized(this) {
            initializeLocked(context)
            val activeControllers = queryActiveControllersLocked()
            syncControllersLocked(activeControllers = activeControllers)
            val candidates = collectAssistantMediaCandidatesLocked(activeControllers)
            val playingEntry = candidates.entries.firstOrNull { (_, controller) ->
                controller.playbackState.isPlayingState()
            } ?: return@synchronized null
            val (pkg, controller) = playingEntry
            lastPausedPackage = pkg
            lastPlayingPackage = pkg
            controller.transportControls.pause()
            pkg
        }
    }

    /**
     * Explicitly resumes playback, preferring the currently playing player, then the player
     * most recently paused/played, instead of defaulting to Bluetooth audio.
     */
    fun resumeActive(context: Context, preferredPackage: String = ""): String? {
        var startedOtherPlayback = false
        val targetPackage = synchronized(this) {
            initializeLocked(context)
            val activeControllers = queryActiveControllersLocked()
            syncControllersLocked(activeControllers = activeControllers)
            val candidates = collectAssistantMediaCandidatesLocked(activeControllers)
            val playingPackages = candidates
                .filterValues { it.playbackState.isPlayingState() }
                .keys
            val chosenPackage = selectPreferredMediaPackageForResume(
                availablePackages = candidates.keys.toList(),
                playingPackages = playingPackages,
                preferredPackage = preferredPackage,
                lastPausedPackage = lastPausedPackage,
                lastPlayingPackage = lastPlayingPackage,
            ) ?: return@synchronized null
            val controller = candidates[chosenPackage] ?: return@synchronized null
            if (!controller.playbackState.isPlayingState()) {
                controller.transportControls.play()
                startedOtherPlayback = !isStockRadioControllerPackage(chosenPackage)
            }
            lastPlayingPackage = chosenPackage
            chosenPackage
        }
        if (startedOtherPlayback) {
            stopMbCanRadioIfPlaying(context)
        }
        return targetPackage
    }

    fun skipToNextActive(context: Context): String? {
        return synchronized(this) {
            val (pkg, controller) = resolveAssistantMediaControllerLocked(context) ?: return@synchronized null
            controller.transportControls.skipToNext()
            pkg
        }
    }

    fun skipToPreviousActive(context: Context): String? {
        return synchronized(this) {
            val (pkg, controller) = resolveAssistantMediaControllerLocked(context) ?: return@synchronized null
            controller.transportControls.skipToPrevious()
            pkg
        }
    }

    fun toggleLikeActive(context: Context): String? {
        return synchronized(this) {
            val (pkg, controller) = resolveAssistantMediaControllerLocked(context) ?: return@synchronized null
            val playbackState = controller.playbackState
            val canRate = ((playbackState?.actions ?: 0L) and PlaybackState.ACTION_SET_RATING) != 0L
            if (canRate) {
                val metadata = controller.metadata
                val current = metadata.extractUserRating()
                val likedNow = current?.isRated == true &&
                    current.ratingStyle == Rating.RATING_HEART &&
                    current.hasHeart()
                controller.transportControls.setRating(Rating.newHeartRating(!likedNow))
                return@synchronized pkg
            }
            val customAction = playbackState.likeCustomAction() ?: return@synchronized null
            controller.transportControls.sendCustomAction(customAction.action, customAction.extras)
            pkg
        }
    }

    private fun resolveAssistantMediaControllerLocked(context: Context): Pair<String, MediaController>? {
        initializeLocked(context)
        val activeControllers = queryActiveControllersLocked()
        syncControllersLocked(activeControllers = activeControllers)
        val candidates = collectAssistantMediaCandidatesLocked(activeControllers)
        val playingPackages = candidates
            .filterValues { it.playbackState.isPlayingState() }
            .keys
        val chosenPackage = selectPreferredMediaPackageForResume(
            availablePackages = candidates.keys.toList(),
            playingPackages = playingPackages,
            lastPausedPackage = lastPausedPackage,
            lastPlayingPackage = lastPlayingPackage,
        ) ?: return null
        val controller = candidates[chosenPackage] ?: return null
        return chosenPackage to controller
    }

    private fun collectAssistantMediaCandidatesLocked(
        activeControllers: List<MediaController>,
    ): LinkedHashMap<String, MediaController> {
        val grouped = LinkedHashMap<String, MutableList<MediaController>>()
        // Include tracked widget controllers first, then any other active media sessions
        // (e.g. Yandex Music even if it wasn't configured in a launcher music widget).
        for (pkg in orderedMediaPlayerPackages(requestedPackages)) {
            controllers[pkg]?.let { grouped.getOrPut(pkg) { mutableListOf() }.add(it) }
        }
        for (controller in activeControllers) {
            val canonical = canonicalMediaPlayerPackage(controller.packageName) ?: continue
            grouped.getOrPut(canonical) { mutableListOf() }.add(controller)
        }
        val result = LinkedHashMap<String, MediaController>()
        grouped.forEach { (pkg, list) ->
            result[pkg] = selectPreferredController(list)
        }
        return result
    }

    internal fun scheduleColdStartPlayRetryIfNeeded(appContext: Context, targetPackage: String) {
        synchronized(coldStartRetryJobs) {
            coldStartRetryJobs.remove(targetPackage)?.cancel()
            coldStartRetryJobs[targetPackage] = launchPlayerVerifyScope.launch {
                try {
                    delay(LAUNCH_PLAYER_VERIFY_DELAY_MS)
                    val needsRetry = synchronized(this@SharedMediaControlService) {
                        initializeLocked(appContext)
                        syncControllersLocked()
                        val controller = resolveControllerLocked(
                            selectedPackages = setOf(targetPackage),
                            preferredPackage = targetPackage,
                            strictPreferred = true
                        )
                        controller == null || !controller.playbackState.isPlayingState()
                    }
                    if (!needsRetry) return@launch
                    sendMediaPlayKeyEvent(appContext, targetPackage)
                } catch (e: Exception) {
                    TboxRepository.addLog("ERROR", "MediaControl", "Cold start retry failed: ${e.message}")
                }
            }
        }
    }

    internal fun scheduleLateSessionPlayRetryIfNeeded(appContext: Context, targetPackage: String) {
        synchronized(lateSessionRetryJobs) {
            lateSessionRetryJobs.remove(targetPackage)?.cancel()
            lateSessionRetryJobs[targetPackage] = launchPlayerVerifyScope.launch {
                try {
                    val timeoutMs = LAUNCH_PLAYER_MANUAL_LATE_PLAY_RETRY_DELAY_MS
                    val deadline = SystemClock.elapsedRealtime() + timeoutMs
                    var shouldSendFallbackKey = false
                    while (SystemClock.elapsedRealtime() < deadline) {
                        var shouldExit = false
                        synchronized(this@SharedMediaControlService) {
                            initializeLocked(appContext)
                            syncControllersLocked()
                            val controller = resolveControllerLocked(
                                selectedPackages = setOf(targetPackage),
                                preferredPackage = targetPackage,
                                strictPreferred = true
                            )
                            when {
                                controller == null -> Unit
                                controller.playbackState.isPlayingState() -> {
                                    shouldExit = true
                                }
                                else -> {
                                    controller.transportControls.play()
                                    shouldSendFallbackKey = true
                                    shouldExit = true
                                }
                            }
                        }
                        if (shouldExit) break
                        delay(PLAYER_LAUNCH_STATE_POLL_MS)
                    }
                    if (shouldSendFallbackKey) {
                        sendMediaPlayKeyEvent(appContext, targetPackage)
                    }
                } catch (e: Exception) {
                    TboxRepository.addLog("ERROR", "MediaControl", "Late play retry failed: ${e.message}")
                }
            }
        }
    }

    private fun initializeLocked(context: Context) {
        if (appContext == null) {
            appContext = context.applicationContext
        }
        val contextRef = appContext ?: return
        if (mediaSessionManager == null) {
            mediaSessionManager = contextRef.getSystemService(MediaSessionManager::class.java)
        }
        if (listenerComponent == null) {
            listenerComponent = ComponentName(contextRef, MediaControlNotificationListenerService::class.java)
        }
        updateNotificationAccessLocked()
    }

    private fun refreshRequestedPackagesLocked() {
        requestedPackages = sourceSelections.values
            .flatMap { it }
            .toSet()
        updateNotificationAccessLocked()

        if (!notificationAccessGranted) {
            stopMonitoringLocked()
            return
        }

        startMonitoringLocked()
        syncControllersLocked()
        publishPlayerStatesLocked()
    }

    private fun startMonitoringLocked() {
        if (activeSessionsListenerRegistered) return
        if (!notificationAccessGranted) return
        val manager = mediaSessionManager ?: return
        val component = listenerComponent ?: return
        try {
            manager.addOnActiveSessionsChangedListener(activeSessionsListener, component)
            activeSessionsListenerRegistered = true
        } catch (_: SecurityException) {
            activeSessionsListenerRegistered = false
        }
    }

    private fun stopMonitoringLocked() {
        if (activeSessionsListenerRegistered) {
            try {
                mediaSessionManager?.removeOnActiveSessionsChangedListener(activeSessionsListener)
            } catch (_: SecurityException) {
                // Ignore
            } finally {
                activeSessionsListenerRegistered = false
            }
        }

        cancelCoalescedPublishLocked()
        controllers.keys.toList().forEach { packageName ->
            unregisterControllerLocked(packageName)
        }
        radioMonitorControllers.keys.toList().forEach { packageName ->
            unregisterRadioMonitorLocked(packageName)
        }
        metadataByPackage.clear()
        playbackStateByPackage.clear()
        albumArtByPackage.clear()
        albumArtKeyByPackage.clear()
        previousActivePlayingByPackage = emptyMap()
        hasInitialSessionSnapshot = false
        _playerStates.value = emptyMap()
    }

    private fun syncControllersLocked(
        activeControllers: List<MediaController> = queryActiveControllersLocked(),
        notifyOnStart: Boolean = false,
        refreshExistingSnapshots: Boolean = false,
    ): Boolean {
        val currentPlayingByPackage = LinkedHashMap<String, Boolean>()
        activeControllers.forEach { controller ->
            val canonical = canonicalMediaPlayerPackage(controller.packageName) ?: return@forEach
            val playing = controller.playbackState.isPlayingState()
            if (playing || currentPlayingByPackage[canonical] != true) {
                currentPlayingByPackage[canonical] = playing
            }
        }
        currentPlayingByPackage.forEach { (pkg, isPlayingNow) ->
            val wasPlaying = previousActivePlayingByPackage[pkg] == true
            if (isPlayingNow) {
                lastPlayingPackage = pkg
            } else if (wasPlaying) {
                lastPausedPackage = pkg
            }
        }
        val effectiveNotifyOnStart = notifyOnStart && hasInitialSessionSnapshot
        val startingPackages = findPackagesStartingPlayback(
            previousPlayingByPackage = previousActivePlayingByPackage,
            currentPlayingByPackage = currentPlayingByPackage,
            notifyOnStart = effectiveNotifyOnStart,
        )
        val shouldStopRadio = startingPackages.isNotEmpty()
        if (shouldStopRadio) {
            DclLogRecorder.log(
                "MEDIA_RADIO",
                "[sync] starting=$startingPackages initial=$hasInitialSessionSnapshot requested=${requestedPackages.size}",
            )
        }
        previousActivePlayingByPackage = advancePreviousPlayingSnapshot(
            previousPlayingByPackage = previousActivePlayingByPackage,
            currentPlayingByPackage = currentPlayingByPackage,
            hasInitialSnapshot = hasInitialSessionSnapshot,
            notifyOnStart = notifyOnStart,
        )
        hasInitialSessionSnapshot = true

        val activeByPackage = activeControllers
            .mapNotNull { controller ->
                val canonical = canonicalMediaPlayerPackage(controller.packageName)
                    ?: return@mapNotNull null
                if (canonical !in requestedPackages) {
                    null
                } else {
                    canonical to controller
                }
            }
            .groupBy(keySelector = { it.first }, valueTransform = { it.second })
            .mapValues { (_, candidates) ->
                selectPreferredController(candidates)
            }

        val packagesToRemove = controllers.keys
            .filter { packageName ->
                packageName !in requestedPackages || activeByPackage[packageName] == null
            }
        packagesToRemove.forEach { unregisterControllerLocked(it) }

        activeByPackage.forEach { (packageName, controller) ->
            val existing = controllers[packageName]
            if (existing?.sessionToken != controller.sessionToken) {
                unregisterControllerLocked(packageName)
                registerControllerLocked(packageName, controller)
            } else if (refreshExistingSnapshots ||
                packageName !in metadataByPackage ||
                packageName !in playbackStateByPackage
            ) {
                cacheControllerSnapshotLocked(packageName, controller, forceAlbumArt = refreshExistingSnapshots)
            }
        }

        val radioMonitorByPackage = activeControllers
            .mapNotNull { controller ->
                val canonical = canonicalMediaPlayerPackage(controller.packageName)
                    ?: return@mapNotNull null
                if (canonical in requestedPackages || isStockRadioControllerPackage(canonical)) {
                    null
                } else {
                    canonical to controller
                }
            }
            .groupBy(keySelector = { it.first }, valueTransform = { it.second })
            .mapValues { (_, candidates) ->
                selectPreferredController(candidates)
            }

        val radioMonitorsToRemove = radioMonitorControllers.keys
            .filter { packageName -> radioMonitorByPackage[packageName] == null }
        radioMonitorsToRemove.forEach { unregisterRadioMonitorLocked(it) }

        radioMonitorByPackage.forEach { (packageName, controller) ->
            val existing = radioMonitorControllers[packageName]
            if (existing?.sessionToken != controller.sessionToken) {
                unregisterRadioMonitorLocked(packageName)
                registerRadioMonitorLocked(packageName, controller)
            }
        }
        return shouldStopRadio
    }

    private fun selectPreferredController(candidates: List<MediaController>): MediaController {
        return candidates.firstOrNull { it.playbackState.isPlayingState() }
            ?: candidates.firstOrNull {
                val metadata = it.metadata
                metadata.extractTrackTitle().isNotBlank() || metadata.extractArtistName().isNotBlank()
            }
            ?: candidates.first()
    }

    private fun queryActiveControllersLocked(): List<MediaController> {
        updateNotificationAccessLocked()
        if (!notificationAccessGranted) return emptyList()
        val manager = mediaSessionManager ?: return emptyList()
        val component = listenerComponent ?: return emptyList()
        return try {
            manager.getActiveSessions(component).orEmpty()
        } catch (_: SecurityException) {
            emptyList()
        }
    }

    private fun registerControllerLocked(packageName: String, controller: MediaController) {
        val callback = object : MediaController.Callback() {
            override fun onMetadataChanged(metadata: MediaMetadata?) {
                LauncherBinderStormMonitor.record("media_meta:$packageName")
                synchronized(this@SharedMediaControlService) {
                    if (controllers[packageName]?.sessionToken != controller.sessionToken) return
                    metadataByPackage[packageName] = metadata.toCachedMetadata()
                    refreshAlbumArtLocked(packageName, metadata, force = true)
                    publishPlayerStatesLocked()
                }
            }

            override fun onPlaybackStateChanged(state: PlaybackState?) {
                LauncherBinderStormMonitor.record("media_state:$packageName")
                var ctxForRadioStop: Context? = null
                val shouldStopRadio = synchronized(this@SharedMediaControlService) {
                    if (controllers[packageName]?.sessionToken != controller.sessionToken) {
                        return@synchronized false
                    }
                    val prevCachedState = playbackStateByPackage[packageName]
                    val nextCachedState = state.toCachedPlaybackState()
                    playbackStateByPackage[packageName] = nextCachedState
                    val nowPlaying = nextCachedState.isPlaying
                    val stopRadio = evaluateRadioStopOnPlaybackStateLocked(
                        packageName = packageName,
                        nowPlaying = nowPlaying,
                        rawPackageName = controller.packageName,
                        rawState = state?.state,
                        source = "callback",
                    )
                    when {
                        shouldPublishPlaybackStateImmediately(prevCachedState, nextCachedState) ->
                            publishPlayerStatesLocked()
                        !shouldSkipRedundantPlaybackStatePublish(prevCachedState, nextCachedState) ->
                            scheduleCoalescedPublishLocked()
                    }
                    ctxForRadioStop = appContext
                    stopRadio
                }
                if (shouldStopRadio) {
                    stopMbCanRadioIfPlaying(ctxForRadioStop)
                }
            }

            override fun onSessionDestroyed() {
                synchronized(this@SharedMediaControlService) {
                    if (controllers[packageName]?.sessionToken != controller.sessionToken) return
                    unregisterControllerLocked(packageName)
                    syncControllersLocked()
                    publishPlayerStatesLocked()
                }
            }
        }
        controller.registerCallback(callback, callbackHandler)
        controllers[packageName] = controller
        controllerCallbacks[packageName] = callback
        cacheControllerSnapshotLocked(packageName, controller, forceAlbumArt = true)
    }

    private fun registerRadioMonitorLocked(packageName: String, controller: MediaController) {
        val callback = object : MediaController.Callback() {
            override fun onPlaybackStateChanged(state: PlaybackState?) {
                var ctxForRadioStop: Context? = null
                val shouldStopRadio = synchronized(this@SharedMediaControlService) {
                    if (radioMonitorControllers[packageName]?.sessionToken != controller.sessionToken) {
                        return@synchronized false
                    }
                    val stopRadio = evaluateRadioStopOnPlaybackStateLocked(
                        packageName = packageName,
                        nowPlaying = state.isPlayingState(),
                        rawPackageName = controller.packageName,
                        rawState = state?.state,
                        source = "radio_monitor",
                    )
                    ctxForRadioStop = appContext
                    stopRadio
                }
                if (shouldStopRadio) {
                    stopMbCanRadioIfPlaying(ctxForRadioStop)
                }
            }

            override fun onSessionDestroyed() {
                synchronized(this@SharedMediaControlService) {
                    if (radioMonitorControllers[packageName]?.sessionToken != controller.sessionToken) return
                    unregisterRadioMonitorLocked(packageName)
                }
            }
        }
        controller.registerCallback(callback, callbackHandler)
        radioMonitorControllers[packageName] = controller
        radioMonitorCallbacks[packageName] = callback
    }

    private fun evaluateRadioStopOnPlaybackStateLocked(
        packageName: String,
        nowPlaying: Boolean,
        rawPackageName: String,
        rawState: Int?,
        source: String,
    ): Boolean {
        val wasPlaying = previousActivePlayingByPackage[packageName] == true
        val updated = previousActivePlayingByPackage.toMutableMap()
        updated[packageName] = nowPlaying
        previousActivePlayingByPackage = updated
        if (nowPlaying) {
            lastPlayingPackage = packageName
        } else if (wasPlaying) {
            lastPausedPackage = packageName
        }
        val stopRadio = hasInitialSessionSnapshot &&
            !isStockRadioControllerPackage(packageName) &&
            nowPlaying &&
            !wasPlaying
        if (stopRadio || (!hasInitialSessionSnapshot && nowPlaying && !isStockRadioControllerPackage(packageName))) {
            DclLogRecorder.log(
                "MEDIA_RADIO",
                "[$source] pkg=$packageName raw=$rawPackageName state=$rawState " +
                    "wasPlaying=$wasPlaying nowPlaying=$nowPlaying " +
                    "initial=$hasInitialSessionSnapshot -> stopRadio=$stopRadio",
            )
        }
        return stopRadio
    }

    private fun unregisterRadioMonitorLocked(packageName: String) {
        val controller = radioMonitorControllers.remove(packageName) ?: return
        radioMonitorCallbacks.remove(packageName)?.let { callback ->
            try {
                controller.unregisterCallback(callback)
            } catch (_: Exception) {
                // Ignore stale callback failures.
            }
        }
    }

    private fun cacheControllerSnapshotLocked(
        packageName: String,
        controller: MediaController,
        forceAlbumArt: Boolean,
    ) {
        val metadata = controller.metadata
        metadataByPackage[packageName] = metadata.toCachedMetadata()
        playbackStateByPackage[packageName] = controller.playbackState.toCachedPlaybackState()
        refreshAlbumArtLocked(packageName, metadata, force = forceAlbumArt)
    }

    private fun refreshAlbumArtLocked(packageName: String, metadata: MediaMetadata?, force: Boolean = false) {
        val key = metadata.albumArtCacheKey()
        if (!force && albumArtByPackage.containsKey(packageName) && albumArtKeyByPackage[packageName] == key) {
            return
        }
        albumArtKeyByPackage[packageName] = key
        albumArtByPackage[packageName] = metadata.extractAlbumArt()
    }

    private fun unregisterControllerLocked(packageName: String) {
        val controller = controllers.remove(packageName) ?: return
        metadataByPackage.remove(packageName)
        playbackStateByPackage.remove(packageName)
        albumArtByPackage.remove(packageName)
        albumArtKeyByPackage.remove(packageName)
        controllerCallbacks.remove(packageName)?.let { callback ->
            try {
                controller.unregisterCallback(callback)
            } catch (_: Exception) {
                // Ignore stale callback failures.
            }
        }
    }

    private fun resolveControllerLocked(
        selectedPackages: Set<String>,
        preferredPackage: String = "",
        strictPreferred: Boolean = false
    ): MediaController? {
        val selected = orderedMediaPlayerPackages(selectedPackages)
        val effectiveSelection = selected.ifEmpty {
            orderedMediaPlayerPackages(requestedPackages)
        }
        val normalizedPreferred = normalizeMediaPlayerPackages(listOf(preferredPackage)).firstOrNull()
        val prioritizedSelection = if (normalizedPreferred != null && normalizedPreferred in effectiveSelection) {
            listOf(normalizedPreferred) + effectiveSelection.filterNot { it == normalizedPreferred }
        } else {
            effectiveSelection
        }
        val candidates = prioritizedSelection.mapNotNull { packageName ->
            controllers[packageName]
        }
        if (candidates.isEmpty()) return null
        if (normalizedPreferred != null) {
            val preferredController = candidates.firstOrNull {
                canonicalMediaPlayerPackage(it.packageName) == normalizedPreferred
            }
            if (strictPreferred) {
                return preferredController
            }
            return preferredController
                ?: candidates.firstOrNull { it.playbackState.isPlayingState() }
                ?: candidates.first()
        }
        return candidates.firstOrNull { it.playbackState.isPlayingState() } ?: candidates.first()
    }

    private fun resolveTargetPackage(
        selectedPackages: Set<String>,
        preferredPackage: String
    ): String? {
        val normalizedPreferred = normalizeMediaPlayerPackages(listOf(preferredPackage)).firstOrNull()
        if (normalizedPreferred != null) return normalizedPreferred
        return orderedMediaPlayerPackages(selectedPackages).firstOrNull()
    }

    private fun cancelCoalescedPublishLocked() {
        if (pendingPublishScheduled) {
            pendingPublishScheduled = false
            callbackHandler.removeCallbacks(coalescedPublishRunnable)
        }
    }

    private fun scheduleCoalescedPublishLocked() {
        if (pendingPublishScheduled) return
        pendingPublishScheduled = true
        callbackHandler.postDelayed(coalescedPublishRunnable, PLAYBACK_STATE_PUBLISH_COALESCE_MS)
    }

    private fun publishPlayerStatesLocked() {
        cancelCoalescedPublishLocked()
        if (requestedPackages.isEmpty()) {
            _playerStates.value = emptyMap()
            metadataByPackage.clear()
            playbackStateByPackage.clear()
            albumArtByPackage.clear()
            albumArtKeyByPackage.clear()
            return
        }

        val orderedPackages = orderedMediaPlayerPackages(requestedPackages)
        val updatedStates = mutableMapOf<String, MediaPlayerState>()
        val activePackages = orderedPackages.toSet()
        metadataByPackage.keys.retainAll(activePackages)
        playbackStateByPackage.keys.retainAll(activePackages)
        albumArtByPackage.keys.retainAll(activePackages)
        albumArtKeyByPackage.keys.retainAll(activePackages)
        val fallbackUpdateTimeMs = SystemClock.elapsedRealtime()
        orderedPackages.forEach { packageName ->
            val player = SupportedMediaPlayer.fromPackage(packageName)
            val hasSession = controllers[packageName] != null
            val cachedMetadata = if (hasSession) metadataByPackage[packageName] else null
            val cachedPlayback = if (hasSession) playbackStateByPackage[packageName] else null
            updatedStates[packageName] = MediaPlayerState(
                player = player,
                artist = cachedMetadata?.artist.orEmpty(),
                track = cachedMetadata?.track.orEmpty(),
                durationMs = cachedMetadata?.durationMs ?: 0L,
                positionMs = cachedPlayback?.positionMs ?: 0L,
                playbackSpeed = cachedPlayback?.playbackSpeed ?: 1f,
                positionUpdateTimeMs = cachedPlayback?.positionUpdateTimeMs
                    ?.takeIf { it > 0L } ?: fallbackUpdateTimeMs,
                isPlaying = cachedPlayback?.isPlaying == true,
                hasSession = hasSession,
                isLiked = cachedMetadata?.isLiked,
                supportsLike = cachedPlayback?.supportsLike == true,
            )
        }

        _playerStates.value = updatedStates
    }

    private fun isNotificationAccessGranted(): Boolean {
        return synchronized(this) { notificationAccessGranted }
    }

    private fun updateNotificationAccessLocked() {
        val context = appContext
        val component = listenerComponent
        notificationAccessGranted = if (context == null || component == null) {
            false
        } else {
            hasNotificationListenerAccess(context, component)
        }
    }
}

private fun PlaybackState?.isPlayingState(): Boolean {
    return when (this?.state) {
        PlaybackState.STATE_PLAYING,
        PlaybackState.STATE_BUFFERING,
        PlaybackState.STATE_CONNECTING -> true
        else -> false
    }
}

private fun PlaybackState?.likeCustomAction(): PlaybackState.CustomAction? {
    return this?.customActions.orEmpty().firstOrNull { action ->
        val hay = "${action.action} ${action.name}".lowercase()
        listOf("like", "unlike", "favourite", "favorite", "heart", "love", "thumb").any { token ->
            hay.contains(token)
        }
    }
}

private fun PlaybackState?.supportsLike(): Boolean {
    if (((this?.actions ?: 0L) and PlaybackState.ACTION_SET_RATING) != 0L) return true
    return likeCustomAction() != null
}

private fun MediaMetadata?.extractUserRating(): Rating? {
    if (this == null) return null
    return getRating(MediaMetadata.METADATA_KEY_USER_RATING)
        ?: getRating(MediaMetadata.METADATA_KEY_RATING)
}

private fun MediaMetadata?.extractLikedState(): Boolean? {
    val rating = extractUserRating() ?: return null
    if (!rating.isRated) return false
    return when (rating.ratingStyle) {
        Rating.RATING_HEART -> rating.hasHeart()
        Rating.RATING_THUMB_UP_DOWN -> rating.isThumbUp
        else -> null
    }
}

private fun MediaMetadata?.albumArtCacheKey(): String? {
    if (this == null) return null
    val title = extractTrackTitle()
    val artist = extractArtistName()
    val album = getString(MediaMetadata.METADATA_KEY_ALBUM).orEmpty()
    val uri = getString(MediaMetadata.METADATA_KEY_ALBUM_ART_URI)
        ?: getString(MediaMetadata.METADATA_KEY_ART_URI)
        ?: getString(MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI)
        ?: ""
    val mediaId = getString(MediaMetadata.METADATA_KEY_MEDIA_ID).orEmpty()
    val duration = extractDurationMs()
    return "$mediaId|$title|$artist|$album|$uri|$duration"
}

private fun MediaMetadata?.extractAlbumArt(maxPx: Int = 256): Bitmap? {
    if (this == null) return null
    return runCatching {
        val raw = getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
            ?: return null
        val software = raw.toSoftwareBitmap()
        val maxSide = maxOf(software.width, software.height)
        if (maxSide <= maxPx) return software
        val scale = maxPx.toFloat() / maxSide.toFloat()
        val w = (software.width * scale).toInt().coerceAtLeast(1)
        val h = (software.height * scale).toInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(software, w, h, true)
        if (software !== raw && scaled !== software && !software.isRecycled) {
            software.recycle()
        }
        scaled
    }.getOrNull()
}

private fun Bitmap.toSoftwareBitmap(): Bitmap {
    if (config != Bitmap.Config.HARDWARE) return this
    return copy(Bitmap.Config.ARGB_8888, false) ?: this
}

private fun MediaMetadata?.extractTrackTitle(): String {
    if (this == null) return ""
    val title = getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty()
    if (title.isNotBlank()) return title
    return getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE).orEmpty()
}

private fun MediaMetadata?.extractArtistName(): String {
    if (this == null) return ""
    val artist = getString(MediaMetadata.METADATA_KEY_ARTIST).orEmpty()
    if (artist.isNotBlank()) return artist
    return getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST).orEmpty()
}

private fun MediaMetadata?.extractDurationMs(): Long {
    if (this == null) return 0L
    val duration = getLong(MediaMetadata.METADATA_KEY_DURATION)
    return if (duration > 0L) duration else 0L
}

private fun PlaybackState?.extractPositionMs(): Long {
    val position = this?.position ?: 0L
    return if (position > 0L) position else 0L
}

private fun PlaybackState?.extractPlaybackSpeed(): Float {
    return this?.playbackSpeed?.takeIf { it > 0f } ?: 1f
}

private fun MediaMetadata?.toCachedMetadata(): CachedMediaMetadata = CachedMediaMetadata(
    track = extractTrackTitle(),
    artist = extractArtistName(),
    durationMs = extractDurationMs(),
    isLiked = extractLikedState(),
)

private fun PlaybackState?.toCachedPlaybackState(): CachedPlaybackState = CachedPlaybackState(
    positionMs = extractPositionMs(),
    playbackSpeed = extractPlaybackSpeed(),
    positionUpdateTimeMs = this?.lastPositionUpdateTime?.takeIf { it > 0L } ?: 0L,
    isPlaying = isPlayingState(),
    supportsLike = supportsLike(),
)

private fun hasNotificationListenerAccess(
    context: Context,
    listenerComponent: ComponentName
): Boolean {
    val enabledListeners = Settings.Secure.getString(
        context.contentResolver,
        "enabled_notification_listeners"
    ).orEmpty()
    if (enabledListeners.isBlank()) return false

    return enabledListeners
        .split(':')
        .mapNotNull { ComponentName.unflattenFromString(it) }
        .any { it == listenerComponent }
}

private fun sendMediaPlayKeyEvent(context: Context, packageName: String) {
    try {
        val down = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY)
        val up = KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PLAY)
        fun broadcast(component: ComponentName?) {
            val keyDown = Intent(Intent.ACTION_MEDIA_BUTTON).apply {
                if (component != null) setComponent(component) else setPackage(packageName)
                putExtra(Intent.EXTRA_KEY_EVENT, down)
            }
            val keyUp = Intent(Intent.ACTION_MEDIA_BUTTON).apply {
                if (component != null) setComponent(component) else setPackage(packageName)
                putExtra(Intent.EXTRA_KEY_EVENT, up)
            }
            context.sendOrderedBroadcast(keyDown, null)
            context.sendOrderedBroadcast(keyUp, null)
        }
        val receivers = runCatching {
            val query = Intent(Intent.ACTION_MEDIA_BUTTON).setPackage(packageName)
            context.packageManager.queryBroadcastReceivers(query, 0)
        }.getOrDefault(emptyList())
        if (receivers.isNotEmpty()) {
            receivers.forEach { info ->
                val ri = info.activityInfo ?: return@forEach
                broadcast(ComponentName(ri.packageName, ri.name))
            }
        } else {
            broadcast(null)
        }
    } catch (e: Exception) {
        TboxRepository.addLog("ERROR", "MediaControl", "Media play key broadcast failed: ${e.message}")
    }
}

private fun tryConnectMediaBrowserService(context: Context, packageName: String) {
    val appCtx = context.applicationContext
    val mainHandler = Handler(Looper.getMainLooper())
    val connectAction = Runnable {
        try {
            val pm = appCtx.packageManager
            val browseIntent = Intent("android.media.browse.MediaBrowserService").apply { setPackage(packageName) }
            val services = pm.queryIntentServices(browseIntent, 0)
            val serviceInfo = services.firstOrNull()?.serviceInfo
            if (serviceInfo != null) {
                val component = ComponentName(serviceInfo.packageName, serviceInfo.name)
                var browser: android.media.browse.MediaBrowser? = null
                fun safeDisconnect() {
                    runCatching { browser?.disconnect() }
                    browser = null
                }
                browser = android.media.browse.MediaBrowser(
                    appCtx,
                    component,
                    object : android.media.browse.MediaBrowser.ConnectionCallback() {
                        override fun onConnected() {
                            try {
                                val token = browser?.sessionToken
                                if (token != null) {
                                    val controller = MediaController(appCtx, token)
                                    controller.transportControls.play()
                                }
                            } catch (e: Exception) {
                                TboxRepository.addLog("ERROR", "MediaControl", "MediaBrowser play failed: ${e.message}")
                            } finally {
                                mainHandler.postDelayed({ safeDisconnect() }, 1_000L)
                            }
                        }

                        override fun onConnectionSuspended() {
                            safeDisconnect()
                        }

                        override fun onConnectionFailed() {
                            safeDisconnect()
                        }
                    },
                    null
                )
                browser?.connect()
            }
        } catch (e: Exception) {
            TboxRepository.addLog("ERROR", "MediaControl", "tryConnectMediaBrowserService failed: ${e.message}")
        }
    }
    if (Looper.myLooper() == Looper.getMainLooper()) {
        connectAction.run()
    } else {
        mainHandler.post(connectAction)
    }
}

private fun sendDirectMediaButtonBroadcast(context: Context, packageName: String) {
    try {
        val down = Intent(Intent.ACTION_MEDIA_BUTTON).apply {
            setPackage(packageName)
            putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY))
        }
        val up = Intent(Intent.ACTION_MEDIA_BUTTON).apply {
            setPackage(packageName)
            putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PLAY))
        }
        context.sendOrderedBroadcast(down, null)
        context.sendOrderedBroadcast(up, null)
    } catch (e: Exception) {
        TboxRepository.addLog("ERROR", "MediaControl", "sendDirectMediaButtonBroadcast failed: ${e.message}")
    }
}

private fun launchPlayerApp(
    context: Context,
    packageName: String,
    scheduleColdStartPlayRetry: Boolean = true,
    keepPlayerForeground: Boolean = false, // anymani: флаг для контроля возврата лаунчера
    scheduleLateSessionPlayRetry: Boolean = false
) {
    if (packageName == STOCK_RADIO_MEDIA_PACKAGE) {
        switchMbCanAudioSourceToRadio(context)
        return
    }
    if (packageName == BLUETOOTH_MEDIA_PACKAGE) {
        sendDirectMediaButtonBroadcast(context, packageName)
        if (scheduleColdStartPlayRetry) {
            SharedMediaControlService.scheduleColdStartPlayRetryIfNeeded(context.applicationContext, packageName)
        }
        if (scheduleLateSessionPlayRetry) {
            SharedMediaControlService.scheduleLateSessionPlayRetryIfNeeded(context.applicationContext, packageName)
        }
        return
    }
    val expMode = LauncherAppConfigStore.experimentalPlayerLaunchMode(context)
    if (expMode != ExperimentalPlayerLaunchMode.DISABLED) {
        DiagFileLog.i("MediaLaunch", "launchPlayerApp expMode=$expMode pkg=$packageName")
        when (expMode) {
            ExperimentalPlayerLaunchMode.MICRO_WINDOW -> {
                val intent = vad.dashing.tbox.ui.launcher.resolveLaunchIntent(context, packageName)
                if (intent != null) {
                    vad.dashing.tbox.ui.launcher.tryLaunchIntentInBounds(
                        context,
                        packageName,
                        intent,
                        android.graphics.Rect(-1000, -1000, -999, -999)
                    )
                }
                SharedMediaControlService.scheduleLateSessionPlayRetryIfNeeded(context.applicationContext, packageName)
            }
            ExperimentalPlayerLaunchMode.MEDIA_BROWSER_SERVICE -> {
                tryConnectMediaBrowserService(context, packageName)
                sendMediaPlayKeyEvent(context.applicationContext, packageName)
            }
            ExperimentalPlayerLaunchMode.MEDIA_BUTTON_BROADCAST -> {
                sendDirectMediaButtonBroadcast(context, packageName)
            }
            ExperimentalPlayerLaunchMode.NO_ANIMATION_RAPID_CLOSE -> {
                val intent = vad.dashing.tbox.ui.launcher.resolveLaunchIntent(context, packageName)?.apply {
                    addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION)
                }
                if (intent != null) {
                    vad.dashing.tbox.ui.launcher.tryLaunchIntentInBounds(
                        context,
                        packageName,
                        intent,
                        android.graphics.Rect(-500, -500, -400, -400)
                    )
                    sendMediaPlayKeyEvent(context.applicationContext, packageName)
                    SharedMediaControlService.scheduleRapidCloseTaskWindow(context.applicationContext, packageName)
                }
            }
            ExperimentalPlayerLaunchMode.DISABLED -> Unit
        }
        return
    }

    val launched = runCatching {
        launchLauncherApp(context, packageName)
    }.isSuccess
    DiagFileLog.i(
        "MediaLaunch",
        "launchPlayerApp pkg=$packageName ok=$launched keepFg=$keepPlayerForeground",
    )
    if (!launched) return

    if (scheduleColdStartPlayRetry) {
        SharedMediaControlService.scheduleColdStartPlayRetryIfNeeded(context.applicationContext, packageName)
    }
    if (scheduleLateSessionPlayRetry) {
        SharedMediaControlService.scheduleLateSessionPlayRetryIfNeeded(context.applicationContext, packageName)
    }
}
