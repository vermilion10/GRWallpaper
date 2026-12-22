package dev.grwallpaper.wallpaper

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaDataSource
import android.media.MediaPlayer
import android.util.Log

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

    val isPlaying: Boolean get() = player != null

    fun play(voice: ByteArray) {
        stop()
        if (audio.ringerMode != AudioManager.RINGER_MODE_NORMAL) return
        if (audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return
        val next = MediaPlayer().also { player = it }
        next.setAudioAttributes(attributes)
        next.setOnPreparedListener { it.start() }
        next.setOnCompletionListener { stop() }
        next.setOnErrorListener { _, what, extra ->
            Log.e("GRWallpaper", "Voice playback failed: $what, $extra")
            stop()
            true
        }
        next.setDataSource(MemorySource(voice))
        next.prepareAsync()
    }

    fun stop() {
        val current = player ?: return
        player = null
        current.release()
        audio.abandonAudioFocusRequest(focus)
    }

    private class MemorySource(private val bytes: ByteArray) : MediaDataSource() {
        override fun getSize() = bytes.size.toLong()

        override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
            if (position >= bytes.size) return -1
            val count = minOf(size, bytes.size - position.toInt())
            bytes.copyInto(buffer, offset, position.toInt(), position.toInt() + count)
            return count
        }

        override fun close() = Unit
    }
}
