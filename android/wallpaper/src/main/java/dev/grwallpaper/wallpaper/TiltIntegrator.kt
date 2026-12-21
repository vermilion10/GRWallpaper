package dev.grwallpaper.wallpaper

import kotlin.math.exp

class TiltIntegrator(
    private val limitDegrees: Float = 15f,
    private val restorePerSecond: Float = 0.6f,
) {
    var horizontal = 0f
        private set
    var vertical = 0f
        private set

    fun add(horizontalRate: Float, verticalRate: Float, seconds: Float) {
        if (seconds <= 0f || seconds > MAX_STEP_SECONDS) return
        val decay = exp(-restorePerSecond * seconds)
        horizontal = step(horizontal, horizontalRate, seconds, decay)
        vertical = step(vertical, verticalRate, seconds, decay)
    }

    fun reset() {
        horizontal = 0f
        vertical = 0f
    }

    private fun step(value: Float, rate: Float, seconds: Float, decay: Float) =
        ((value + rate * seconds) * decay).coerceIn(-limitDegrees, limitDegrees)

    private companion object {
        const val MAX_STEP_SECONDS = 0.25f
    }
}
