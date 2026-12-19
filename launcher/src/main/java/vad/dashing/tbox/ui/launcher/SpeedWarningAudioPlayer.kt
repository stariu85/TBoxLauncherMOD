package vad.dashing.tbox.ui.launcher

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.SoundPool
import android.os.Handler
import android.os.Looper
import android.util.Log
import vad.dashing.tbox.R

internal fun resolveSpeedWarningAudioUsage(channel: String): Int =
    when (LauncherAppConfigStore.normalizeSpeedLimitWarningSoundChannel(channel)) {
        SPEED_LIMIT_WARNING_SOUND_CHANNEL_NAVIGATION ->
            AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE
        else -> AudioAttributes.USAGE_MEDIA
    }

object SpeedWarningAudioPlayer {
    private const val TAG = "SpeedWarningPlayer"
    private const val NAV_AUDIO_FOCUS_HOLD_MS = 4200L

    private var appContext: Context? = null
    private var soundPool: SoundPool? = null
    private var currentChannel: String? = null
    private var currentAudioAttributes: AudioAttributes? = null
    private var soundId: Int = 0
    private var isLoaded: Boolean = false
    private var pendingPlay: Boolean = false
    private var activeStreamId: Int = 0
    private var activeFocusRequest: AudioFocusRequest? = null

    private val mainHandler = Handler(Looper.getMainLooper())
    private val releaseFocusRunnable = Runnable {
        synchronized(this@SpeedWarningAudioPlayer) {
            abandonAudioFocusLocked()
        }
    }

    @Synchronized
    fun init(context: Context) {
        val appCtx = context.applicationContext
        appContext = appCtx
        val targetChannel = LauncherAppConfigStore.speedLimitWarningSoundChannel(appCtx)
        if (soundPool != null && currentChannel == targetChannel) return
        if (soundPool != null) {
            release()
        }

        var pool: SoundPool? = null
        try {
            val audioAttributes = AudioAttributes.Builder()
                .setUsage(resolveSpeedWarningAudioUsage(targetChannel))
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()

            val created = SoundPool.Builder()
                .setMaxStreams(1)
                .setAudioAttributes(audioAttributes)
                .build()
            pool = created

            created.setOnLoadCompleteListener { _, sampleId, status ->
                synchronized(this@SpeedWarningAudioPlayer) {
                    if (soundPool !== created) return@setOnLoadCompleteListener
                    if (status == 0 && sampleId == soundId) {
                        isLoaded = true
                        Log.d(TAG, "Speed warning sound loaded successfully (channel=$targetChannel)")
                        if (pendingPlay) {
                            pendingPlay = false
                            playLoadedLocked(created)
                        }
                    } else {
                        Log.w(TAG, "Failed to load speed warning sound, status: $status")
                        pendingPlay = false
                    }
                }
            }

            soundId = created.load(appCtx, R.raw.speed_warning, 1)
            soundPool = created
            currentChannel = targetChannel
            currentAudioAttributes = audioAttributes
        } catch (e: Exception) {
            runCatching { pool?.release() }
            soundPool = null
            currentChannel = null
            currentAudioAttributes = null
            soundId = 0
            isLoaded = false
            pendingPlay = false
            Log.e(TAG, "Error initializing SpeedWarningAudioPlayer", e)
        }
    }

    @Synchronized
    fun play(context: Context) {
        val appCtx = context.applicationContext
        appContext = appCtx
        val targetChannel = LauncherAppConfigStore.speedLimitWarningSoundChannel(appCtx)
        if (soundPool == null || currentChannel != targetChannel) {
            init(appCtx)
        }
        val pool = soundPool ?: return
        if (!isLoaded) {
            pendingPlay = true
            return
        }
        playLoadedLocked(pool)
    }

    private fun playLoadedLocked(pool: SoundPool) {
        if (activeStreamId != 0) {
            pool.stop(activeStreamId)
            activeStreamId = 0
        }
        if (currentChannel == SPEED_LIMIT_WARNING_SOUND_CHANNEL_NAVIGATION) {
            requestNavigationAudioFocusLocked()
        } else {
            abandonAudioFocusLocked()
        }
        activeStreamId = pool.play(soundId, 1.0f, 1.0f, 1, 0, 1.0f)
    }

    private fun requestNavigationAudioFocusLocked() {
        val ctx = appContext ?: return
        val attrs = currentAudioAttributes ?: return
        val audioManager = ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        mainHandler.removeCallbacks(releaseFocusRunnable)
        abandonAudioFocusLocked()
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(attrs)
            .build()
        runCatching {
            audioManager.requestAudioFocus(request)
            activeFocusRequest = request
            mainHandler.postDelayed(releaseFocusRunnable, NAV_AUDIO_FOCUS_HOLD_MS)
        }.onFailure { e ->
            Log.w(TAG, "Failed to request navigation audio focus", e)
        }
    }

    private fun abandonAudioFocusLocked() {
        mainHandler.removeCallbacks(releaseFocusRunnable)
        val request = activeFocusRequest ?: return
        activeFocusRequest = null
        val ctx = appContext ?: return
        val audioManager = ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        runCatching {
            audioManager.abandonAudioFocusRequest(request)
        }.onFailure { e ->
            Log.w(TAG, "Failed to abandon navigation audio focus", e)
        }
    }

    @Synchronized
    fun stop() {
        pendingPlay = false
        val pool = soundPool
        if (pool != null && activeStreamId != 0) {
            pool.stop(activeStreamId)
            activeStreamId = 0
        }
        abandonAudioFocusLocked()
    }

    @Synchronized
    fun release() {
        stop()
        soundPool?.release()
        soundPool = null
        currentChannel = null
        currentAudioAttributes = null
        soundId = 0
        isLoaded = false
        pendingPlay = false
    }
}
