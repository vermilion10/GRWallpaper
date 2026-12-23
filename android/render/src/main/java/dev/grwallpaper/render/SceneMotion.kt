package dev.grwallpaper.render

internal class SceneMotion(val index: Int, private val state: Int?, private val duration: Float) {
    var time = 0f
        private set

    fun advance(seconds: Float, shownState: Int): Boolean {
        if (duration <= 0f || (state != null && state != shownState)) return false
        time = (time + seconds) % duration
        return true
    }

    companion object {
        private const val PREFIX = "motion"

        fun listOf(animations: List<String>, durationOf: (Int) -> Float) = animations.mapIndexedNotNull { index, name ->
            if (name.startsWith(PREFIX)) SceneMotion(index, name.substringAfter('@', "").toIntOrNull(), durationOf(index)) else null
        }
    }
}
