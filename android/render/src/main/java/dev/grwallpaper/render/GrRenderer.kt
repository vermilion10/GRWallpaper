package dev.grwallpaper.render

import dev.grwallpaper.packs.CharacterPositions
import dev.grwallpaper.packs.LoadedPack
import dev.grwallpaper.packs.PackManifest
import dev.grwallpaper.packs.PackType
import java.util.concurrent.atomic.AtomicInteger

class GrRenderer internal constructor(private val thread: RenderThread) {
    private val startingClips = AtomicInteger()

    var resolutionScale = 1f
        set(value) {
            if (field == value) return
            field = value
            thread.post { resolutionScale = value }
        }

    var simplified = false
        set(value) {
            if (field == value) return
            field = value
            thread.post { simplified = value }
        }

    var still = false
        set(value) {
            if (field == value) return
            field = value
            thread.post { still = value }
        }

    var breeze = false
        set(value) {
            if (field == value) return
            field = value
            thread.post { breeze = value }
        }

    var bracelet = true
        set(value) {
            if (field == value) return
            field = value
            thread.post { bracelet = value }
        }

    var characterPositions: Map<String, CharacterPositions> = emptyMap()
        set(value) {
            if (field == value) return
            field = value
            thread.post { characterPositions = value }
        }

    var onModelReady: ((PackManifest) -> Unit)? = null

    var onSlow: (() -> Unit)? = null

    val isReacting: Boolean get() = startingClips.get() > 0 || thread.stage?.isReacting == true

    val hasCharacter: Boolean get() = thread.stage?.hasCharacter == true

    init {
        thread.post {
            onModelReady = { thread.postToMain { this@GrRenderer.onModelReady?.invoke(it) } }
            onSlow = { thread.postToMain { this@GrRenderer.onSlow?.invoke() } }
        }
    }

    fun load(pack: LoadedPack) = thread.post { load(pack) }

    fun clear(type: PackType) = thread.post { clear(type) }

    fun setSceneState(index: Int, immediately: Boolean = false) = thread.post { setSceneState(index, immediately) }

    fun setTilt(horizontalDegrees: Float, verticalDegrees: Float, scenePanDegrees: Float) =
        thread.post { setTilt(horizontalDegrees, verticalDegrees, scenePanDegrees) }

    fun play(animation: String, speaking: Boolean = true) {
        startingClips.incrementAndGet()
        thread.post {
            play(animation, speaking)
            startingClips.decrementAndGet()
        }
    }

    fun stopPlaying() = thread.post { stopPlaying() }

    fun whenTouched(x: Float, y: Float, onTouched: () -> Unit) = thread.post {
        if (touchesCharacter(x, y)) thread.postToMain(onTouched)
    }
}
