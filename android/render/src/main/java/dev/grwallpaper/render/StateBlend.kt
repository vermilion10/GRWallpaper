package dev.grwallpaper.render

import dev.grwallpaper.packs.PackStateSwitch

class StateBlend {
    var value = 0f
        private set
    var target = 0
        private set

    private var start = 0f
    private var elapsed = 0f
    private var timing = PackStateSwitch()

    fun configure(timing: PackStateSwitch) {
        this.timing = timing
    }

    fun switchTo(state: Int, immediately: Boolean) {
        val next = state.coerceIn(0, 1)
        if (immediately) {
            target = next
            value = next.toFloat()
            return
        }
        if (next == target) return
        target = next
        start = value
        elapsed = 0f
    }

    fun advance(seconds: Float): Boolean {
        if (value == target.toFloat()) return false
        elapsed += seconds
        val progress = ((elapsed - timing.blendDelaySeconds) / timing.blendSeconds.coerceAtLeast(0.01f)).coerceIn(0f, 1f)
        val eased = progress * progress * (3f - 2f * progress)
        value = if (progress >= 1f) target.toFloat() else start + (target - start) * eased
        return true
    }
}
