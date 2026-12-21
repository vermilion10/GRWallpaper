package dev.grwallpaper.wallpaper

import dev.grwallpaper.packs.PackStateSwitch
import kotlin.math.abs

class TiltSwitch(private val rules: PackStateSwitch) {
    var state = 0
        private set

    private var armed = true
    private var busyUntil = 0f
    private var returnAt = Float.MAX_VALUE

    fun reset() {
        state = 0
        armed = true
        busyUntil = 0f
        returnAt = Float.MAX_VALUE
    }

    fun update(rollDegrees: Float, leanDegrees: Float, seconds: Float): Boolean {
        if (seconds < busyUntil) return false
        if (seconds >= returnAt) return switchTo(0, seconds)
        if (leanDegrees > rules.uprightLimitDegrees) return false
        val tilted = abs(rollDegrees) > rules.tiltDegrees
        if (!tilted) {
            if (abs(rollDegrees) < rules.tiltDegrees * REARM_FRACTION) armed = true
            return false
        }
        if (!armed) return false
        armed = false
        return switchTo(1 - state, seconds)
    }

    private fun switchTo(next: Int, seconds: Float): Boolean {
        state = next
        busyUntil = seconds + rules.transitionSeconds
        returnAt = if (next == 0) Float.MAX_VALUE else seconds + rules.returnSeconds
        return true
    }

    private companion object {
        const val REARM_FRACTION = 0.7f
    }
}
