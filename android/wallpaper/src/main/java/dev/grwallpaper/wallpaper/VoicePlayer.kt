package dev.grwallpaper.wallpaper

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.util.Log
import java.nio.ByteBuffer

internal class VoicePlayer(context: Context) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        .setAudioAttributes(attributes)
        .setOnAudioFocusChangeListener { change ->
            if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) stop()
        }
        .build()
    private var player: MediaPlayer? = null

    private val turn = SpeakingTurn.shared

    val isPlaying: Boolean get() = player != null

    val isAnotherSpeaking: Boolean get() = turn.isTakenFrom(this)

    fun play(voice: ByteArray) {
        stop()
        turn.take(this, ::stop)
        if (audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            turn.leave(this)
            return
        }
        val next = MediaPlayer().also { player = it }
        next.setAudioAttributes(attributes)
        next.setOnPreparedListener { it.start() }
        next.setOnCompletionListener { stop() }
        next.setOnErrorListener { _, what, extra ->
            Log.e("GRWallpaper", "Voice playback failed: $what, $extra")
            stop()
            true
        }
        next.setDataSource(BufferSource(ByteBuffer.wrap(voice)))
        next.prepareAsync()
    }

    fun stop() {
        val current = player ?: return
        player = null
        turn.leave(this)
        current.release()
        audio.abandonAudioFocusRequest(focus)
    }
}
