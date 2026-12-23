package dev.grwallpaper.wallpaper

import android.content.Context
import android.os.Handler
import android.os.Looper
import dev.grwallpaper.packs.LoadedPack
import dev.grwallpaper.packs.PackReaction
import dev.grwallpaper.render.GrRenderer
import kotlin.random.Random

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
    private var reactions = emptyList<PackReaction>()
    private var scene: String? = null
    private val wander = Runnable(::move)
    private var taps = 0
    private var active = false

    val isBusy: Boolean get() = renderer.isReacting || voice.isPlaying

    var voiceEnabled = true
        set(value) {
            field = value
            if (!value) voice.stop()
        }

    var touchEnabled = true

    var lively = false
        set(value) {
            if (field == value) return
            field = value
            scheduleMove()
        }

    fun start() {
        active = true
        scheduleMove()
    }

    fun setCharacter(pack: LoadedPack?) {
        handler.removeCallbacks(finishTaps)
        silence()
        reactions = pack?.manifest?.reactions.orEmpty()
        picker = ReactionPicker(reactions, scene)
        voices = pack?.voices.orEmpty()
    }

    fun setScene(id: String?) {
        if (id == scene) return
        scene = id
        picker = ReactionPicker(reactions, id)
    }

    fun tap(x: Float, y: Float) {
        if (!active || !touchEnabled || isBusy) return
        renderer.whenTouched(x, y, ::countTap)
    }

    private fun countTap() {
        if (!active || isBusy) return
        taps++
        handler.removeCallbacks(finishTaps)
        handler.postDelayed(finishTaps, TAP_INTERVAL_MILLIS)
    }

    fun respond(trigger: String): Boolean {
        if (!active || isBusy || voice.isAnotherSpeaking || !renderer.hasCharacter) return false
        picker?.pick(trigger)?.let(::perform)
        return true
    }

    fun stop() {
        active = false
        handler.removeCallbacks(finishTaps)
        handler.removeCallbacks(wander)
        silence()
        renderer.stopPlaying()
    }

    private fun silence() {
        taps = 0
        voice.stop()
    }

    private fun scheduleMove() {
        handler.removeCallbacks(wander)
        if (active && lively) handler.postDelayed(wander, Random.nextLong(SHORTEST_REST_MILLIS, LONGEST_REST_MILLIS))
    }

    private fun move() {
        if (!isBusy) picker?.pickMove()?.animation?.let { renderer.play(it, speaking = false) }
        scheduleMove()
    }

    private fun react() {
        val reaction = picker?.pick(taps)
        taps = 0
        reaction?.let(::perform)
    }

    private fun perform(reaction: PackReaction) {
        val speech = if (voiceEnabled) reaction.voice?.let(voices::get) else null
        reaction.animation?.let { renderer.play(it, speaking = speech != null) }
        speech?.let(voice::play)
        onReaction(reaction)
    }

    private companion object {
        const val TAP_INTERVAL_MILLIS = 300L
        const val SHORTEST_REST_MILLIS = 25_000L
        const val LONGEST_REST_MILLIS = 60_000L
    }
}
