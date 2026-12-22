package dev.grwallpaper.wallpaper

import android.content.Context
import android.os.Handler
import android.os.Looper
import dev.grwallpaper.packs.LoadedPack
import dev.grwallpaper.packs.PackReaction
import dev.grwallpaper.render.GrRenderer

class ReactionController(
    context: Context,
    private val renderer: GrRenderer,
    private val onReaction: (PackReaction) -> Unit = {},
) {
    private val handler = Handler(Looper.getMainLooper())
    private val voice = VoicePlayer(context)
    private val finishTaps = Runnable(::react)
    private var voices = emptyMap<String, ByteArray>()
    private var picker: ReactionPicker? = null
    private var taps = 0

    val isBusy: Boolean get() = renderer.isReacting || voice.isPlaying

    var voiceEnabled = true
        set(value) {
            field = value
            if (!value) voice.stop()
        }

    fun setCharacter(pack: LoadedPack?) {
        stop()
        picker = pack?.let { ReactionPicker(it.manifest.reactions) }
        voices = pack?.voices.orEmpty()
    }

    fun tap(x: Float, y: Float) {
        if (isBusy || !renderer.touchesCharacter(x, y)) return
        taps++
        handler.removeCallbacks(finishTaps)
        handler.postDelayed(finishTaps, TAP_INTERVAL_MILLIS)
    }

    fun stop() {
        handler.removeCallbacks(finishTaps)
        taps = 0
        voice.stop()
    }

    private fun react() {
        val reaction = picker?.pick(taps)
        taps = 0
        if (reaction == null) return
        reaction.animation?.let(renderer::play)
        if (voiceEnabled) reaction.voice?.let(voices::get)?.let(voice::play)
        onReaction(reaction)
    }

    private companion object {
        const val TAP_INTERVAL_MILLIS = 300L
    }
}
