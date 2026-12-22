package dev.grwallpaper.render

import dev.grwallpaper.packs.PackStateSwitch

class StateBlend {
    var value = 0f
        private set
    var target = 0
        private set

    var elapsed = 0f
        private set
    var turning = false
        private set

    val isMoving: Boolean get() = turning || value != target.toFloat()

    private var start = 0f
    private var queued: Int? = null
    private var turns = false
    private var timing = PackStateSwitch()

    fun configure(timing: PackStateSwitch, turns: Boolean = false) {
        this.timing = timing
        this.turns = turns
        turning = false
        queued = null
    }

    fun switchTo(state: Int, immediately: Boolean) {
        val next = state.coerceIn(0, 1)
        if (immediately) {
            target = next
            value = next.toFloat()
            turning = false
            queued = null
            return
        }
        if (turning) {
            queued = next
            return
        }
        if (next == target) return
        turning = turns
        target = next
        start = value
        elapsed = 0f
    }

    fun advance(seconds: Float): Boolean {
        if (value == target.toFloat() && !turning) return false
        elapsed += seconds
        val progress = ((elapsed - timing.blendDelaySeconds) / timing.blendSeconds.coerceAtLeast(0.01f)).coerceIn(0f, 1f)
        val eased = progress * progress * (3f - 2f * progress)
        value = if (progress >= 1f) target.toFloat() else start + (target - start) * eased
        if (turning && elapsed >= timing.transitionSeconds) {
            turning = false
            queued?.let { switchTo(it, immediately = false) }
            queued = null
        }
        return true
    }
}
