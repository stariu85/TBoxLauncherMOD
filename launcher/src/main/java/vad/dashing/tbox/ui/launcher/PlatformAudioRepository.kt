package vad.dashing.tbox.ui.launcher

import android.content.Context
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import vad.dashing.tbox.AdayoSettingsService
import vad.dashing.tbox.AppContextHolder
import vad.dashing.tbox.LauncherHomeActivityHolder
import vad.dashing.tbox.PlatformAudioDomain
import vad.dashing.tbox.mbcan.MbCanEngineFacade
import vad.dashing.tbox.mbcan.MbCanKnownAudioPropertyId
import vad.dashing.tbox.mbcan.UniversalCanRepository
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

enum class PlatformVolumeChannel(
    val title: String,
    val minVal: Int,
    val maxVal: Int,
    val a9Usage: Int,
    val a10StreamType: Int,
    val a9FallbackStream: Int,
) {
    Media(
        title = "Громкость Медиа",
        minVal = 0,
        maxVal = 31,
        a9Usage = 1, // USAGE_MEDIA
        a10StreamType = 3,
        a9FallbackStream = AudioManager.STREAM_MUSIC,
    ),
    Phone(
        title = "Громкость Звонков",
        minVal = 1,
        maxVal = 31,
        a9Usage = 2, // USAGE_VOICE_COMMUNICATION
        a10StreamType = 6,
        a9FallbackStream = AudioManager.STREAM_VOICE_CALL,
    ),
    Navi(
        title = "Громкость Навигации",
        minVal = 0,
        maxVal = 10,
        a9Usage = 12, // USAGE_ASSISTANCE_NAVIGATION_GUIDANCE
        a10StreamType = 7,
        a9FallbackStream = resolveA9NavigationStream(),
    ),
    Voice(
        title = "Громкость Голоса",
        minVal = 2,
        maxVal = 10,
        a9Usage = 16, // USAGE_ASSISTANT
        a10StreamType = 9,
        a9FallbackStream = 9,
    ),
}

internal object PlatformAudioRepository {
    private const val TAG = "PlatformAudioRepo"
    private const val VOLUME_POLL_MS = 500L

    private val _mediaVolume = MutableStateFlow(15)
    val mediaVolume: StateFlow<Int> = _mediaVolume.asStateFlow()

    private val _phoneVolume = MutableStateFlow(15)
    val phoneVolume: StateFlow<Int> = _phoneVolume.asStateFlow()

    private val _naviVolume = MutableStateFlow(5)
    val naviVolume: StateFlow<Int> = _naviVolume.asStateFlow()

    private val _voiceVolume = MutableStateFlow(5)
    val voiceVolume: StateFlow<Int> = _voiceVolume.asStateFlow()

    private val _headrestMode = MutableStateFlow(PlatformAudioDomain.HEADREST_OFF) // 1: ONLY, 2: ASSIST, 3: OFF
    val headrestMode: StateFlow<Int> = _headrestMode.asStateFlow()

    private val mainHandler = Handler(Looper.getMainLooper())
    private val pollScope = CoroutineScope(SupervisorJob() + LauncherCpuAffinity.lightPollersDispatcher)
    private val canMediaVolumeRequests = Channel<Int>(Channel.CONFLATED)
    private val canMediaVolumeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var pollJob: Job? = null
    @Volatile private var isObserving = false
    @Volatile private var appContext: Context? = null
    private var observeRefCount = 0

    init {
        canMediaVolumeScope.launch {
            for (target in canMediaVolumeRequests) {
                runCatching { UniversalCanRepository.setAudioVolume(target) }
                    .onFailure { Log.w(TAG, "Failed to set CAN media volume to $target", it) }
            }
        }
    }

    @Synchronized
    fun startObserving(context: Context) {
        appContext = context.applicationContext
        observeRefCount++
        if (isObserving && pollJob?.isActive == true) return
        isObserving = true
        pollJob?.cancel()
        pollJob = pollScope.launch {
            while (isActive && isObserving) {
                runCatching { updateAllVolumes() }
                delay(VOLUME_POLL_MS)
            }
        }
    }

    @Synchronized
    fun stopObserving() {
        observeRefCount = (observeRefCount - 1).coerceAtLeast(0)
        if (observeRefCount > 0) return
        isObserving = false
        pollJob?.cancel()
        pollJob = null
    }

    fun updateAllVolumes() {
        val volumes = callOnMain(emptyMap<PlatformVolumeChannel, Int?>()) {
            PlatformVolumeChannel.entries.associateWith { channel ->
                readChannelVolume(channel)
            }
        }
        volumes.forEach { (channel, value) ->
            value?.let { publishChannelVolume(channel, it) }
        }

        // Sync Headrest speaker state
        val hr = if (HeadUnitDayNightMapping.usesAdayoKeys()) {
            readHeadrestAdayo()
        } else {
            readHeadrestMbCan()
        }
        if (hr != null && hr in PlatformAudioDomain.headrestUiValues) {
            _headrestMode.value = hr
        }
    }

    fun readChannelVolume(channel: PlatformVolumeChannel): Int? {
        val raw = if (HeadUnitDayNightMapping.usesAdayoKeys()) {
            readA10Volume(channel)
        } else {
            readA9Volume(channel)
        }
        return raw?.coerceIn(channel.minVal, channel.maxVal)
    }

    fun setChannelVolume(context: Context, channel: PlatformVolumeChannel, value: Int) {
        appContext = context.applicationContext
        val target = value.coerceIn(channel.minVal, channel.maxVal)

        // Publish only what the mixer actually accepted. The optimistic update used to
        // leave the slider showing a value that the navigation channel never received.
        val written = callOnMain(false) { writeChannelVolume(channel, target) }
        if (written) {
            publishChannelVolume(channel, target)
            if (channel == PlatformVolumeChannel.Media) {
                // The stock radio/mixer volume on Android 9 is driven through the CAN
                // audio volume as well as the Android media stream. Without this sync the
                // slider changes STREAM_MUSIC but the radio keeps its old volume.
                canMediaVolumeRequests.trySend(target)
            }
            return
        }
        Log.w(TAG, "Failed to set volume for channel ${channel.name} to $target; re-reading actual value")
        callOnMain<Int?>(null) { readChannelVolume(channel) }
            ?.let { publishChannelVolume(channel, it) }
    }

    private fun publishChannelVolume(channel: PlatformVolumeChannel, value: Int) {
        when (channel) {
            PlatformVolumeChannel.Media -> _mediaVolume.value = value
            PlatformVolumeChannel.Phone -> _phoneVolume.value = value
            PlatformVolumeChannel.Navi -> _naviVolume.value = value
            PlatformVolumeChannel.Voice -> _voiceVolume.value = value
        }
    }

    private fun writeChannelVolume(channel: PlatformVolumeChannel, value: Int): Boolean =
        if (HeadUnitDayNightMapping.usesAdayoKeys()) {
            writeA10Volume(channel, value)
        } else {
            writeA9Volume(channel, value)
        }

    fun cycleHeadrestMode(context: Context): Int {
        appContext = context.applicationContext
        val current = _headrestMode.value
        val next = when (current) {
            PlatformAudioDomain.HEADREST_ONLY -> PlatformAudioDomain.HEADREST_ASSIST
            PlatformAudioDomain.HEADREST_ASSIST -> PlatformAudioDomain.HEADREST_OFF
            else -> PlatformAudioDomain.HEADREST_ONLY
        }
        setHeadrestMode(next)
        return next
    }

    fun setHeadrestMode(uiValue: Int, recordInProfile: Boolean = true): Boolean {
        if (uiValue !in PlatformAudioDomain.headrestUiValues) return false
        _headrestMode.value = uiValue
        val ok = if (HeadUnitDayNightMapping.usesAdayoKeys()) {
            writeHeadrestAdayo(uiValue)
        } else {
            writeHeadrestMbCan(uiValue)
        }
        if (ok && recordInProfile) {
            (appContext ?: AppContextHolder.appContextOrNull)?.let { ctx ->
                LauncherVehicleProfileController.recordHeadrestMode(ctx, uiValue)
            }
            if (vad.dashing.tbox.assistant.AssistantTrainingRecorder.isRecording) {
                vad.dashing.tbox.assistant.AssistantTrainingRecorder.record(
                    vad.dashing.tbox.assistant.LearnedAction.HeadrestMode(uiValue),
                )
            }
        }
        Log.d(TAG, "setHeadrestMode to $uiValue (ok=$ok)")
        return ok
    }

    fun readCurrentHeadrestMode(): Int? {
        val value = if (HeadUnitDayNightMapping.usesAdayoKeys()) {
            readHeadrestAdayo()
        } else {
            readHeadrestMbCan()
        }
        if (value != null && value in PlatformAudioDomain.headrestUiValues) {
            _headrestMode.value = value
            return value
        }
        return null
    }

    private fun readHeadrestAdayo(): Int? =
        AdayoSettingsService.getInt("getHeadrestSpeakerMode")
            ?.let(PlatformAudioDomain::decodeHeadrestVhal)

    private fun writeHeadrestAdayo(uiValue: Int): Boolean =
        AdayoSettingsService.setInt("setHeadrestSpeakerMode", uiValue)

    private fun readHeadrestMbCan(): Int? =
        MbCanEngineFacade.canGetAudioParam(MbCanKnownAudioPropertyId.HEADREST_SPEAKER)
            ?.let(PlatformAudioDomain::decodeHeadrestMbCan)

    private fun writeHeadrestMbCan(uiValue: Int): Boolean {
        val raw = PlatformAudioDomain.encodeHeadrestMbCan(uiValue) ?: return false
        val result = MbCanEngineFacade.canSetAudioParam(MbCanKnownAudioPropertyId.HEADREST_SPEAKER, raw)
        return result != null && result >= 0
    }

    private fun writeA10Volume(channel: PlatformVolumeChannel, value: Int): Boolean {
        val stream = channel.a10StreamType
        if (AdayoSettingsService.setInt("setAudioStreamVolume", stream, value)) return true
        return AdayoSettingsService.setInt("setAudioStreamVolume", stream, value, 0)
    }

    private fun readA10Volume(channel: PlatformVolumeChannel): Int? {
        return AdayoSettingsService.getInt("getAudioStreamVolume", channel.a10StreamType)
    }

    private fun writeA9Volume(channel: PlatformVolumeChannel, value: Int): Boolean {
        val context = audioContext() ?: return false
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
        val stream = channel.a9FallbackStream
        return runCatching {
            val maxStreamVol = am.getStreamMaxVolume(stream).coerceAtLeast(1)
            val streamTarget = mapUiVolumeToStream(channel, value, maxStreamVol)
            am.setStreamVolume(stream, streamTarget, 0)
            true
        }.getOrDefault(false)
    }

    private fun readA9Volume(channel: PlatformVolumeChannel): Int? {
        val context = audioContext() ?: return null
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return null
        val stream = channel.a9FallbackStream
        return runCatching {
            val streamVol = am.getStreamVolume(stream)
            val maxStreamVol = am.getStreamMaxVolume(stream).coerceAtLeast(1)
            mapStreamVolumeToUi(channel, streamVol, maxStreamVol)
        }.getOrNull()
    }

    private fun audioContext(): Context? =
        appContext ?: AppContextHolder.appContextOrNull ?: LauncherHomeActivityHolder.instance

    private fun <T> callOnMain(default: T, block: () -> T): T {
        if (Looper.myLooper() == Looper.getMainLooper()) return block()
        val pending = CompletableFuture<T>()
        val posted = mainHandler.post {
            pending.complete(runCatching(block).getOrDefault(default))
        }
        if (!posted) return default
        return runCatching { pending.get(2, TimeUnit.SECONDS) }.getOrDefault(default)
    }
}

/**
 * Android 9 head-unit firmware adds a hidden STREAM_NAVIGATION stream; it is not part of
 * the public SDK, so resolve it at runtime instead of hard-coding a stock AOSP stream.
 */
internal fun resolveA9NavigationStream(): Int =
    runCatching { AudioManager::class.java.getField("STREAM_NAVIGATION").getInt(null) }
        .getOrDefault(10)

/** `AudioManager` returns -1 (`INVALID_VOLUME_GROUP_ID`) when a usage has no platform group. */
internal fun isUsableVolumeGroupId(groupId: Int?): Boolean = groupId != null && groupId >= 0

/** Maps the UI range (0…10 for Navi) onto the real stream range without dead steps. */
internal fun mapUiVolumeToStream(
    channel: PlatformVolumeChannel,
    value: Int,
    maxStreamVolume: Int,
): Int {
    val maxStream = maxStreamVolume.coerceAtLeast(1)
    val clamped = value.coerceIn(0, channel.maxVal)
    if (maxStream == channel.maxVal) return clamped.coerceIn(0, maxStream)
    return (clamped.toFloat() / channel.maxVal.toFloat() * maxStream).roundToInt()
        .coerceIn(0, maxStream)
}

/** Inverse of [mapUiVolumeToStream] for polling the slider value from the stream. */
internal fun mapStreamVolumeToUi(
    channel: PlatformVolumeChannel,
    streamVolume: Int,
    maxStreamVolume: Int,
): Int {
    val maxStream = maxStreamVolume.coerceAtLeast(1)
    val raw = (streamVolume.coerceIn(0, maxStream).toFloat() / maxStream.toFloat() * channel.maxVal)
        .roundToInt()
    return raw.coerceIn(channel.minVal, channel.maxVal)
}
