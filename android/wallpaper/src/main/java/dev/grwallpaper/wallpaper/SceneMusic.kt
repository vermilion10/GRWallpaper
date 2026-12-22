package dev.grwallpaper.wallpaper

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.os.Handler
import android.os.Looper
import dev.grwallpaper.packs.LoadedPack

class SceneMusic(private val context: Context) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val keyguard = context.getSystemService(KeyguardManager::class.java)
    private val output = MusicOutput.of(context)
    private val changes = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = settle()
    }
    private val playback = object : AudioManager.AudioPlaybackCallback() {
        override fun onPlaybackConfigChanged(configs: List<AudioPlaybackConfiguration>) = settle()
    }
    private val handler = Handler(Looper.getMainLooper())
    private val check = Runnable(::update)
    private var track: MusicTrack? = null
    private var enabled = false
    private var volume = 0f
    private var visible = false

    fun configure(settings: WallpaperSettings) {
        if (enabled == settings.music && volume == settings.musicVolume) return
        enabled = settings.music
        volume = settings.musicVolume
        update()
    }

    fun setScene(pack: LoadedPack?) {
        track = pack?.music?.let { MusicTrack(pack.manifest.id, it) }
        update()
    }

    fun start() {
        if (!visible) {
            val events = IntentFilter(Intent.ACTION_USER_PRESENT)
            events.addAction(AudioManager.RINGER_MODE_CHANGED_ACTION)
            context.registerReceiver(changes, events, Context.RECEIVER_NOT_EXPORTED)
            audio.registerAudioPlaybackCallback(playback, handler)
        }
        visible = true
        settle()
    }

    fun stop() {
        if (visible) {
            context.unregisterReceiver(changes)
            audio.unregisterAudioPlaybackCallback(playback)
        }
        visible = false
        update()
    }

    private fun settle() {
        handler.removeCallbacks(check)
        handler.postDelayed(check, SETTLE_MILLIS)
    }

    private fun update() {
        handler.removeCallbacks(check)
        val current = track
        val wanted = visible && enabled && volume > 0f && audio.ringerMode == AudioManager.RINGER_MODE_NORMAL
        val locked = keyguard.isKeyguardLocked
        if (current != null && wanted && !locked) output.play(this, current, volume) else output.stop(this)
        if (wanted && locked) settle()
    }

    private companion object {
        const val SETTLE_MILLIS = 1000L
    }
}
