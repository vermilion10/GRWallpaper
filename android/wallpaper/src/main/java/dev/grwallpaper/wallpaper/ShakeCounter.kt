package dev.grwallpaper.wallpaper

import kotlin.math.abs
import kotlin.math.sqrt

class ShakeCounter {
    private var jolts = 0
    private var firstJolt = 0L
    private var lastJolt = 0L

    fun add(x: Float, y: Float, z: Float, millis: Long): Boolean {
        val force = abs(sqrt(x * x + y * y + z * z) - GRAVITY)
        if (force < JOLT || millis - lastJolt < JOLT_GAP_MILLIS && jolts > 0) return false
        if (jolts == 0 || millis - firstJolt > WINDOW_MILLIS) {
            jolts = 0
            firstJolt = millis
        }
        lastJolt = millis
        jolts++
        if (jolts < JOLTS) return false
        jolts = 0
        return true
    }

    private companion object {
        const val GRAVITY = 9.81f
        const val JOLT = 10f
        const val JOLTS = 4
        const val JOLT_GAP_MILLIS = 100L
        const val WINDOW_MILLIS = 1500L
    }
}
