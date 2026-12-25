package vad.dashing.tbox.assistant

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.util.Log
import vad.dashing.tbox.R

/**
 * Plays short activation (`On.ogg`) and end-of-listening (`off.ogg`) cues via [SoundPool].
 */
internal object AssistantSoundPlayer {
    private const val TAG = "AssistantSoundPlayer"

    /**
     * Most of `assistant_activate.ogg` (~480 ms with a trailing fade-out).
     * Because `AudioRecord` is already running before playback starts and Silero VAD requires
     * `minSpeechDuration = 0.25s`, guarding 420 ms suppresses the cue while catching speech
     * that starts immediately at the end of the chime.
     */
    const val ACTIVATE_PLAYBACK_GUARD_MS = 420L

    private var soundPool: SoundPool? = null
    private var activateSoundId: Int = 0
    private var confirmSoundId: Int = 0
    private var activateLoaded: Boolean = false
    private var confirmLoaded: Boolean = false
    private var pendingActivatePlay: Boolean = false
    private var pendingConfirmPlay: Boolean = false

    @Synchronized
    fun init(context: Context) {
        if (soundPool != null) return
        val appCtx = context.applicationContext
        var pool: SoundPool? = null
        try {
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANT)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            val created = SoundPool.Builder()
                .setMaxStreams(2)
                .setAudioAttributes(attrs)
                .build()
            pool = created
            created.setOnLoadCompleteListener { _, sampleId, status ->
                synchronized(this@AssistantSoundPlayer) {
                    if (soundPool !== created) return@setOnLoadCompleteListener
                    if (status != 0) {
                        Log.w(TAG, "Failed to load assistant sound sampleId=$sampleId status=$status")
                        if (sampleId == activateSoundId) pendingActivatePlay = false
                        if (sampleId == confirmSoundId) pendingConfirmPlay = false
                        return@setOnLoadCompleteListener
                    }
                    when (sampleId) {
                        activateSoundId -> {
                            activateLoaded = true
                            if (pendingActivatePlay) {
                                pendingActivatePlay = false
                                playSampleLocked(created, activateSoundId)
                            }
                        }
                        confirmSoundId -> {
                            confirmLoaded = true
                            if (pendingConfirmPlay) {
                                pendingConfirmPlay = false
                                playSampleLocked(created, confirmSoundId)
                            }
                        }
                    }
                }
            }
            activateSoundId = created.load(appCtx, R.raw.assistant_activate, 1)
            confirmSoundId = created.load(appCtx, R.raw.assistant_confirm, 1)
            soundPool = created
        } catch (e: Exception) {
            runCatching { pool?.release() }
            soundPool = null
            activateSoundId = 0
            confirmSoundId = 0
            activateLoaded = false
            confirmLoaded = false
            pendingActivatePlay = false
            pendingConfirmPlay = false
            Log.e(TAG, "Error initializing AssistantSoundPlayer", e)
        }
    }

    @Synchronized
    fun playActivate(context: Context) {
        if (soundPool == null) init(context)
        val pool = soundPool ?: return
        if (activateSoundId == 0) return
        if (!activateLoaded) {
            pendingActivatePlay = true
            return
        }
        playSampleLocked(pool, activateSoundId)
    }

    @Synchronized
    fun playConfirm(context: Context) {
        if (soundPool == null) init(context)
        val pool = soundPool ?: return
        if (confirmSoundId == 0) return
        if (!confirmLoaded) {
            pendingConfirmPlay = true
            return
        }
        playSampleLocked(pool, confirmSoundId)
    }

    @Synchronized
    fun release() {
        runCatching { soundPool?.release() }
        soundPool = null
        activateSoundId = 0
        confirmSoundId = 0
        activateLoaded = false
        confirmLoaded = false
        pendingActivatePlay = false
        pendingConfirmPlay = false
    }

    private fun playSampleLocked(pool: SoundPool, sampleId: Int) {
        runCatching {
            pool.play(sampleId, 1f, 1f, 1, 0, 1f)
        }.onFailure { e ->
            Log.w(TAG, "Failed to play assistant sound sampleId=$sampleId", e)
        }
    }
}
