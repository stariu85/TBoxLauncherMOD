package vad.dashing.tbox.assistant

import android.content.Context
import android.media.AudioManager
import android.util.Log
import kotlin.math.roundToInt
import vad.dashing.tbox.AdayoSettingsService
import vad.dashing.tbox.DclLogRecorder
import vad.dashing.tbox.mbcan.MbCanAvailability
import vad.dashing.tbox.mbcan.MbCanEngineFacade
import vad.dashing.tbox.mbcan.MbCanKnownAudioPropertyId
import vad.dashing.tbox.ui.launcher.HeadUnitDayNightMapping
import vad.dashing.tbox.ui.launcher.PlatformVolumeChannel
import vad.dashing.tbox.ui.launcher.resolveA9NavigationStream

/**
 * Ducks media (including Android 9 stock radio CAN volume), navigation (e.g. Yandex Navigator),
 * and alert streams directly via volume instead of calling `AudioManager.requestAudioFocus(...)`,
 * which causes players and head-unit firmware to pause or mute playback completely and is often
 * ignored by navigation guidance.
 *
 * Phone calls (`STREAM_VOICE_CALL`) and assistant/TTS streams (`STREAM_TTS = 9`,
 * `STREAM_ASSISTANT = 11`) are intentionally excluded.
 */
internal object AssistantAudioDucker {
    private const val TAG = "AssistantAudioDucker"
    private const val STREAM_TTS_HIDDEN = 9
    private const val STREAM_ASSISTANT_HIDDEN = 11
    private const val STREAM_ACCESSIBILITY_ID = 10

    internal const val MEDIA_DUCK_RATIO = 0.25f
    internal const val MEDIA_DUCK_CAP_RATIO = 0.20f
    internal const val MEDIA_MIN_WHEN_AUDIBLE = 1
    internal const val ALERT_DUCK_RATIO = 0.15f
    internal const val ALERT_DUCK_CAP_RATIO = 0.10f
    internal const val ALERT_MIN_WHEN_AUDIBLE = 0

    internal data class SavedStreamVolume(
        val stream: Int,
        val label: String,
        val originalVolume: Int,
    )

    private data class SavedAdayoVolume(
        val streamType: Int,
        val label: String,
        val originalVolume: Int,
    )

    private var activeDucks: Int = 0
    private var savedStreams: List<SavedStreamVolume> = emptyList()
    private var savedAdayo: List<SavedAdayoVolume> = emptyList()
    private var savedCanVolume: Int? = null

    /**
     * Computes a ducked volume level capped by [capRatio] of [maxVolume], never raising the
     * volume, keeping 0 unchanged, and respecting [minWhenAudible] when [originalVolume] > 0.
     */
    internal fun computeDuckVolume(
        originalVolume: Int,
        maxVolume: Int,
        targetRatio: Float,
        capRatio: Float,
        minWhenAudible: Int = MEDIA_MIN_WHEN_AUDIBLE,
    ): Int {
        if (originalVolume <= 0 || maxVolume <= 0) return 0
        val byOriginal = (originalVolume * targetRatio).roundToInt()
        val byMaxCap = (maxVolume * capRatio).roundToInt()
        val candidate = minOf(byOriginal, byMaxCap)
        val floor = minWhenAudible.coerceIn(0, originalVolume)
        return candidate.coerceIn(floor, originalVolume)
    }

    @Synchronized
    fun duck(context: Context) {
        activeDucks++
        if (activeDucks > 1) return

        val appContext = context.applicationContext
        val am = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val useAdayo = runCatching { HeadUnitDayNightMapping.usesAdayoKeys() }.getOrDefault(false)

        val newSavedAdayo = ArrayList<SavedAdayoVolume>()
        val newSavedStreams = ArrayList<SavedStreamVolume>()
        val summary = ArrayList<String>()
        val handledAndroidStreams = HashSet<Int>()

        // Read CAN radio/mixer volume before changing STREAM_MUSIC so firmware sync cannot
        // overwrite the original value we need to restore.
        val initialCanVolume = if (!useAdayo && isMbCanAvailable()) {
            runCatching { MbCanEngineFacade.canGetAudioParam(MbCanKnownAudioPropertyId.VOLUME) }.getOrNull()
        } else {
            null
        }

        if (useAdayo) {
            duckAdayoChannel(
                channel = PlatformVolumeChannel.Media,
                label = "A10_MEDIA",
                targetRatio = MEDIA_DUCK_RATIO,
                capRatio = MEDIA_DUCK_CAP_RATIO,
                minWhenAudible = MEDIA_MIN_WHEN_AUDIBLE,
                savedOut = newSavedAdayo,
                summaryOut = summary,
            )?.let { handledAndroidStreams.add(PlatformVolumeChannel.Media.a9FallbackStream) }

            duckAdayoChannel(
                channel = PlatformVolumeChannel.Navi,
                label = "A10_NAVI",
                targetRatio = ALERT_DUCK_RATIO,
                capRatio = ALERT_DUCK_CAP_RATIO,
                minWhenAudible = ALERT_MIN_WHEN_AUDIBLE,
                savedOut = newSavedAdayo,
                summaryOut = summary,
            )?.let { handledAndroidStreams.add(PlatformVolumeChannel.Navi.a9FallbackStream) }
        }

        if (am != null) {
            val naviStream = resolveA9NavigationStream()
            val hasDedicatedNaviStream = hasA9NavigationStreamField()
            val candidates = listOf(
                DuckStreamSpec(AudioManager.STREAM_MUSIC, "MUSIC", MEDIA_DUCK_RATIO, MEDIA_DUCK_CAP_RATIO, MEDIA_MIN_WHEN_AUDIBLE),
                DuckStreamSpec(naviStream, "NAVI", ALERT_DUCK_RATIO, ALERT_DUCK_CAP_RATIO, ALERT_MIN_WHEN_AUDIBLE),
                DuckStreamSpec(AudioManager.STREAM_NOTIFICATION, "NOTIF", ALERT_DUCK_RATIO, ALERT_DUCK_CAP_RATIO, ALERT_MIN_WHEN_AUDIBLE),
                DuckStreamSpec(AudioManager.STREAM_SYSTEM, "SYS", ALERT_DUCK_RATIO, ALERT_DUCK_CAP_RATIO, ALERT_MIN_WHEN_AUDIBLE),
                DuckStreamSpec(AudioManager.STREAM_ALARM, "ALARM", ALERT_DUCK_RATIO, ALERT_DUCK_CAP_RATIO, ALERT_MIN_WHEN_AUDIBLE),
                DuckStreamSpec(AudioManager.STREAM_RING, "RING", ALERT_DUCK_RATIO, ALERT_DUCK_CAP_RATIO, ALERT_MIN_WHEN_AUDIBLE),
            )
            val seen = HashSet<Int>()
            val eligible = candidates.filter { spec ->
                spec.stream != AudioManager.STREAM_VOICE_CALL &&
                    spec.stream != STREAM_TTS_HIDDEN &&
                    spec.stream != STREAM_ASSISTANT_HIDDEN &&
                    !(spec.stream == STREAM_ACCESSIBILITY_ID && !hasDedicatedNaviStream) &&
                    spec.stream !in handledAndroidStreams &&
                    seen.add(spec.stream)
            }
            duckAndroidStreamsAvoidingAliases(
                specs = eligible,
                isMuted = { stream -> runCatching { am.isStreamMute(stream) }.getOrDefault(true) },
                getVolume = { stream -> am.getStreamVolume(stream) },
                getMaxVolume = { stream -> am.getStreamMaxVolume(stream).coerceAtLeast(0) },
                setVolume = { stream, value -> am.setStreamVolume(stream, value, 0) },
                savedOut = newSavedStreams,
                summaryOut = summary,
            )
        }

        var newSavedCanVolume: Int? = null
        if (initialCanVolume != null && initialCanVolume > 0) {
            val targetCan = computeDuckVolume(
                originalVolume = initialCanVolume,
                maxVolume = PlatformVolumeChannel.Media.maxVal,
                targetRatio = MEDIA_DUCK_RATIO,
                capRatio = MEDIA_DUCK_CAP_RATIO,
                minWhenAudible = MEDIA_MIN_WHEN_AUDIBLE,
            )
            if (targetCan < initialCanVolume) {
                runCatching {
                    val result = MbCanEngineFacade.canSetAudioParam(MbCanKnownAudioPropertyId.VOLUME, targetCan)
                    if (result != null && result >= 0) {
                        newSavedCanVolume = initialCanVolume
                        summary.add("CAN_VOL:$initialCanVolume->$targetCan")
                    }
                }.onFailure { e ->
                    Log.w(TAG, "Failed to duck CAN volume $initialCanVolume->$targetCan", e)
                }
            }
        }

        savedAdayo = newSavedAdayo
        savedStreams = newSavedStreams
        savedCanVolume = newSavedCanVolume
        if (summary.isNotEmpty()) {
            val msg = "Audio ducked: ${summary.joinToString(", ")}"
            Log.i(TAG, msg)
            DclLogRecorder.log("Assistant", msg)
        }
    }

    @Synchronized
    fun restore(context: Context) {
        if (activeDucks <= 0) return
        activeDucks--
        if (activeDucks > 0) return

        val appContext = context.applicationContext
        val am = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val summary = ArrayList<String>()

        for (entry in savedAdayo) {
            runCatching {
                val ok = AdayoSettingsService.setInt("setAudioStreamVolume", entry.streamType, entry.originalVolume) ||
                    AdayoSettingsService.setInt("setAudioStreamVolume", entry.streamType, entry.originalVolume, 0)
                if (ok) {
                    summary.add("${entry.label}->${entry.originalVolume}")
                }
            }.onFailure { e ->
                Log.w(TAG, "Failed to restore ${entry.label} (${entry.streamType})", e)
            }
        }

        if (am != null) {
            // Restore in reverse order so higher-priority streams like STREAM_MUSIC win if any alias exists.
            for (entry in savedStreams.asReversed()) {
                runCatching {
                    am.setStreamVolume(entry.stream, entry.originalVolume, 0)
                    summary.add("${entry.label}->${entry.originalVolume}")
                }.onFailure { e ->
                    Log.w(TAG, "Failed to restore ${entry.label} (${entry.stream})", e)
                }
            }
        }

        savedCanVolume?.let { originalCan ->
            runCatching {
                if (isMbCanAvailable()) {
                    val result = MbCanEngineFacade.canSetAudioParam(MbCanKnownAudioPropertyId.VOLUME, originalCan)
                    if (result != null && result >= 0) {
                        summary.add("CAN_VOL->$originalCan")
                    }
                }
            }.onFailure { e ->
                Log.w(TAG, "Failed to restore CAN volume ->$originalCan", e)
            }
        }

        savedAdayo = emptyList()
        savedStreams = emptyList()
        savedCanVolume = null
        if (summary.isNotEmpty()) {
            val msg = "Audio restored: ${summary.joinToString(", ")}"
            Log.i(TAG, msg)
            DclLogRecorder.log("Assistant", msg)
        }
    }

    private fun isMbCanAvailable(): Boolean = runCatching {
        MbCanEngineFacade.isInitialized() && MbCanEngineFacade.availability is MbCanAvailability.Available
    }.getOrDefault(false)

    internal data class DuckStreamSpec(
        val stream: Int,
        val label: String,
        val targetRatio: Float,
        val capRatio: Float,
        val minWhenAudible: Int,
    )

    private fun duckAdayoChannel(
        channel: PlatformVolumeChannel,
        label: String,
        targetRatio: Float,
        capRatio: Float,
        minWhenAudible: Int,
        savedOut: MutableList<SavedAdayoVolume>,
        summaryOut: MutableList<String>,
    ): Int? = runCatching {
        val current = AdayoSettingsService.getInt("getAudioStreamVolume", channel.a10StreamType) ?: return null
        val target = computeDuckVolume(
            originalVolume = current,
            maxVolume = channel.maxVal,
            targetRatio = targetRatio,
            capRatio = capRatio,
            minWhenAudible = minWhenAudible,
        )
        if (target >= current) return current
        val ok = AdayoSettingsService.setInt("setAudioStreamVolume", channel.a10StreamType, target) ||
            AdayoSettingsService.setInt("setAudioStreamVolume", channel.a10StreamType, target, 0)
        if (ok) {
            savedOut.add(SavedAdayoVolume(channel.a10StreamType, label, current))
            summaryOut.add("$label:$current->$target")
            target
        } else {
            null
        }
    }.onFailure { e ->
        Log.w(TAG, "Failed to duck $label (${channel.a10StreamType})", e)
    }.getOrNull()

    /**
     * Snapshots all stream volumes before mutating any stream, then skips any subsequent stream
     * whose live volume already shifted due to a platform stream-volume alias (e.g. AOSP Android 9
     * aliasing `STREAM_ACCESSIBILITY` to `STREAM_MUSIC`, or `NOTIFICATION`/`SYSTEM` to `RING`).
     */
    internal fun duckAndroidStreamsAvoidingAliases(
        specs: List<DuckStreamSpec>,
        isMuted: (Int) -> Boolean,
        getVolume: (Int) -> Int,
        getMaxVolume: (Int) -> Int,
        setVolume: (Int, Int) -> Unit,
        savedOut: MutableList<SavedStreamVolume>,
        summaryOut: MutableList<String>,
    ) {
        data class StreamSnapshot(val spec: DuckStreamSpec, val originalVolume: Int, val maxVolume: Int)

        val snapshots = ArrayList<StreamSnapshot>(specs.size)
        for (spec in specs) {
            runCatching {
                if (isMuted(spec.stream)) return@runCatching
                val original = getVolume(spec.stream)
                val max = getMaxVolume(spec.stream).coerceAtLeast(0)
                snapshots.add(StreamSnapshot(spec, original, max))
            }.onFailure { e ->
                Log.w(TAG, "Failed to read ${spec.label} (stream=${spec.stream}): ${e.message ?: e.javaClass.simpleName}")
            }
        }

        for (snap in snapshots) {
            val spec = snap.spec
            runCatching {
                val liveNow = getVolume(spec.stream)
                if (liveNow != snap.originalVolume) {
                    // Already changed by an earlier stream write via platform volume alias.
                    return@runCatching
                }
                val target = computeDuckVolume(
                    originalVolume = snap.originalVolume,
                    maxVolume = snap.maxVolume,
                    targetRatio = spec.targetRatio,
                    capRatio = spec.capRatio,
                    minWhenAudible = spec.minWhenAudible,
                )
                if (target >= snap.originalVolume) return@runCatching
                setVolume(spec.stream, target)
                savedOut.add(SavedStreamVolume(spec.stream, spec.label, snap.originalVolume))
                summaryOut.add("${spec.label}:${snap.originalVolume}->$target")
            }.onFailure { e ->
                Log.w(TAG, "Failed to duck ${spec.label} (stream=${spec.stream}): ${e.message ?: e.javaClass.simpleName}")
            }
        }
    }

    private fun hasA9NavigationStreamField(): Boolean =
        runCatching { AudioManager::class.java.getField("STREAM_NAVIGATION"); true }.getOrDefault(false)
}
