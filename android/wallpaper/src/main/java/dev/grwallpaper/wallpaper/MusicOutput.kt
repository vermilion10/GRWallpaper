package dev.grwallpaper.wallpaper

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.sign

internal class MusicTrack(val id: String, val content: ByteBuffer)

internal class MusicOutput private constructor(context: Context) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
        .build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(attributes)
        .setOnAudioFocusChangeListener(::onFocusChange, handler)
        .build()
    private val fade = Runnable(::stepVolume)
    private val positions = HashMap<String, Int>()

    private var owner: Any? = null
    private var track: MusicTrack? = null
    private var player: MediaPlayer? = null
    private var ready = false
    private var paused = false
    private var volume = 0f
    private var requested = 0f
    private var ducking = 1f

    fun play(owner: Any, next: MusicTrack, level: Float) {
        this.owner = owner
        requested = level
        if (player != null && track?.id == next.id) {
            fadeVolume()
            return
        }
        val alreadyPlaying = player != null
        shutdown()
        if (!alreadyPlaying && audio.isMusicActive) return
        if (audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return
        begin(next)
    }

    fun stop(owner: Any) {
        if (this.owner !== owner) return
        this.owner = null
        requested = 0f
        if (ready && !paused) fadeVolume() else shutdown()
    }

    private fun begin(next: MusicTrack) {
        track = next
        val created = MediaPlayer().also { player = it }
        created.setAudioAttributes(attributes)
        created.setOnErrorListener { _, what, extra ->
            Log.e("GRWallpaper", "Music playback failed: $what, $extra")
            shutdown()
            true
        }
        created.setOnPreparedListener {
            ready = true
            it.isLooping = true
            it.setVolume(0f, 0f)
            it.seekTo(positions[next.id] ?: 0)
            if (!paused) it.start()
            fadeVolume()
        }
        created.setDataSource(BufferSource(next.content))
        created.prepareAsync()
    }

    private fun onFocusChange(change: Int) {
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS -> shutdown()
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                paused = true
                if (ready) player?.pause()
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                ducking = DUCKED
                fadeVolume()
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                ducking = 1f
                paused = false
                if (ready) player?.start()
                fadeVolume()
            }
        }
    }

    private fun fadeVolume() {
        handler.removeCallbacks(fade)
        handler.post(fade)
    }

    private fun stepVolume() {
        val current = player?.takeIf { ready } ?: return
        val target = requested * requested * ducking
        val remaining = target - volume
        volume = if (abs(remaining) <= FADE_STEP) target else volume + sign(remaining) * FADE_STEP
        current.setVolume(volume, volume)
        when {
            volume != target -> handler.postDelayed(fade, FADE_INTERVAL_MILLIS)
            owner == null -> shutdown()
        }
    }

    private fun shutdown() {
        handler.removeCallbacks(fade)
        val current = player ?: return
        if (ready) track?.let { positions[it.id] = current.currentPosition }
        current.release()
        player = null
        track = null
        ready = false
        paused = false
        volume = 0f
        ducking = 1f
        audio.abandonAudioFocusRequest(focus)
    }

    companion object {
        private const val DUCKED = 0.3f
        private const val FADE_STEP = 0.04f
        private const val FADE_INTERVAL_MILLIS = 40L
        private var shared: MusicOutput? = null

        fun of(context: Context): MusicOutput =
            shared ?: MusicOutput(context.applicationContext).also { shared = it }
    }
}
