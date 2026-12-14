package vad.dashing.tbox.ui.launcher

import android.content.Context
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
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
import java.lang.reflect.Method
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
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
        a9FallbackStream = 7,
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
    @Volatile private var pollJob: Job? = null
    @Volatile private var isObserving = false
    @Volatile private var appContext: Context? = null
    private var observeRefCount = 0
    private val a9FallbackLogged = ConcurrentHashMap.newKeySet<PlatformVolumeChannel>()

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

    fun setHeadrestMode(uiValue: Int): Boolean {
        if (uiValue !in PlatformAudioDomain.headrestUiValues) return false
        _headrestMode.value = uiValue
        val ok = if (HeadUnitDayNightMapping.usesAdayoKeys()) {
            writeHeadrestAdayo(uiValue)
        } else {
            writeHeadrestMbCan(uiValue)
        }
        Log.d(TAG, "setHeadrestMode to $uiValue (ok=$ok)")
        return ok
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
        if (OpenOsAudio.setVolume(channel, value)) return true
        val context = audioContext() ?: return false
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
        val stream = channel.a9FallbackStream
        return runCatching {
            val maxStreamVol = am.getStreamMaxVolume(stream).coerceAtLeast(1)
            val streamTarget = mapUiVolumeToStream(channel, value, maxStreamVol)
            am.setStreamVolume(stream, streamTarget, 0)
            if (a9FallbackLogged.add(channel)) {
                Log.w(
                    TAG,
                    "A9 ${channel.name}: OpenOS group unavailable, wrote AudioManager " +
                        "stream=$stream value=$streamTarget (ui=$value, streamMax=$maxStreamVol)",
                )
            }
            true
        }.getOrDefault(false)
    }

    private fun readA9Volume(channel: PlatformVolumeChannel): Int? {
        OpenOsAudio.getVolume(channel)?.let { return it }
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

    private object OpenOsAudio {
        @Volatile
        private var manager: Any? = null
        @Volatile
        private var probeCompleted = false

        @Volatile
        private var getGroupVolumeMethod: Method? = null
        @Volatile
        private var getVolumeGroupIdForUsageMethod: Method? = null
        @Volatile
        private var setGroupVolumeMethod: Method? = null
        private val groupIdCache = ConcurrentHashMap<PlatformVolumeChannel, Int>()
        private val invalidGroupLogged = ConcurrentHashMap.newKeySet<PlatformVolumeChannel>()

        fun getVolume(channel: PlatformVolumeChannel): Int? = runCatching {
            val audio = manager() ?: return null
            val groupId = groupId(audio, channel) ?: return null
            val method = getGroupVolumeMethod ?: return null
            (method.invoke(audio, groupId) as? Number)?.toInt()
        }.onFailure { Log.w(TAG, "OpenOS getVolume failed: ${it.javaClass.simpleName}: ${it.message}") }
            .getOrNull()

        fun setVolume(channel: PlatformVolumeChannel, value: Int): Boolean = runCatching {
            val audio = manager() ?: return false
            val groupId = groupId(audio, channel) ?: return false
            val method = setGroupVolumeMethod ?: return false
            if (method.parameterTypes.size == 3) {
                method.invoke(audio, groupId, value, 0)
            } else {
                method.invoke(audio, groupId, value)
            }
            true
        }.onFailure { Log.w(TAG, "OpenOS setVolume failed: ${it.javaClass.simpleName}: ${it.message}") }
            .getOrDefault(false)

        private fun groupId(audio: Any, channel: PlatformVolumeChannel): Int? {
            groupIdCache[channel]?.let { return it }
            val method = getVolumeGroupIdForUsageMethod ?: return null
            val resolved = runCatching {
                (method.invoke(audio, channel.a9Usage) as? Number)?.toInt()
            }.onFailure {
                Log.w(
                    TAG,
                    "OpenOS getVolumeGroupIdForUsage(${channel.a9Usage}) failed: " +
                        "${it.javaClass.simpleName}: ${it.message}",
                )
            }.getOrNull() ?: return null
            // -1 (INVALID_VOLUME_GROUP_ID) must never be cached or written: setGroupVolume(-1, …)
            // is a silent no-op on the head unit, which made the navigator slider look alive
            // while the navigation channel kept its old volume.
            if (!isUsableVolumeGroupId(resolved)) {
                if (invalidGroupLogged.add(channel)) {
                    Log.w(
                        TAG,
                        "OpenOS has no volume group for ${channel.name} " +
                            "(usage=${channel.a9Usage}, id=$resolved); using AudioManager fallback",
                    )
                }
                return null
            }
            groupIdCache[channel] = resolved
            return resolved
        }

        private fun cacheMethods(audio: Any) {
            val methods = audio.javaClass.methods
            getGroupVolumeMethod = methods.firstOrNull {
                it.name == "getGroupVolume" && it.parameterTypes.contentEquals(arrayOf(Int::class.javaPrimitiveType))
            }
            getVolumeGroupIdForUsageMethod = methods.firstOrNull {
                it.name == "getVolumeGroupIdForUsage" && it.parameterTypes.contentEquals(arrayOf(Int::class.javaPrimitiveType))
            }
            setGroupVolumeMethod = methods.firstOrNull { candidate ->
                candidate.name == "setGroupVolume" &&
                    candidate.parameterTypes.size == 3 &&
                    candidate.parameterTypes.all { it == Int::class.javaPrimitiveType }
            } ?: methods.firstOrNull {
                it.name == "setGroupVolume" &&
                    it.parameterTypes.size == 2 &&
                    it.parameterTypes.all { type -> type == Int::class.javaPrimitiveType }
            }
        }

        private fun manager(): Any? {
            if (probeCompleted) return manager
            if (Looper.myLooper() != Looper.getMainLooper()) {
                return callOnMain(null) { manager() }
            }
            val context = audioContext() ?: return null
            synchronized(this) {
                if (probeCompleted) return manager
                val created = runCatching {
                    val openOsClass = Class.forName("com.openos.OpenOSContext")
                    val instance = openOsClass.getField("INSTANCE").get(null)
                    val audioCtx = Class.forName("com.openos.ManagerContext\$AudioManagerContext")
                        .getField("INSTANCE")
                        .get(null)
                    openOsClass.methods.firstOrNull { it.name == "initContext" && it.parameterTypes.size == 2 }
                        ?.invoke(instance, context, audioCtx)
                    openOsClass.methods.firstOrNull { it.name == "getManager" && it.parameterTypes.size == 1 }
                        ?.invoke(instance, audioCtx)
                }.onFailure { e ->
                    Log.w(
                        TAG,
                        "OpenOS AudioManager unavailable (${e.javaClass.simpleName}); using AudioManager streams",
                    )
                }.getOrNull()
                if (created != null) {
                    cacheMethods(created)
                    logResolvedGroups(created)
                } else {
                    Log.w(TAG, "OpenOS audio manager is null; using AudioManager streams")
                }
                manager = created
                probeCompleted = true
                return created
            }
        }

        private fun logResolvedGroups(audio: Any) {
            val groupMethod = getVolumeGroupIdForUsageMethod
            if (groupMethod == null) {
                Log.w(TAG, "OpenOS getVolumeGroupIdForUsage(int) not found; using AudioManager streams")
                return
            }
            val resolved = PlatformVolumeChannel.entries.map { channel ->
                val id = runCatching {
                    (groupMethod.invoke(audio, channel.a9Usage) as? Number)?.toInt()
                }.getOrNull()
                channel to id
            }
            val groups = resolved.joinToString(separator = ", ") { (channel, id) ->
                "${channel.name}(usage=${channel.a9Usage})=$id"
            }
            Log.i(TAG, "OpenOS volume groups: $groups; setGroupVolume=${setGroupVolumeMethod != null}")
            // A shared group means the UI slider changes another channel (typically media),
            // which is exactly the "navigation volume does not react" symptom.
            resolved.filter { it.second != null }
                .groupBy { it.second }
                .filterValues { it.size > 1 }
                .forEach { (groupId, channels) ->
                    Log.w(
                        TAG,
                        "OpenOS group $groupId is shared by " +
                            channels.joinToString { it.first.name } +
                            "; those channels are not independently adjustable",
                    )
                }
        }
    }
}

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
