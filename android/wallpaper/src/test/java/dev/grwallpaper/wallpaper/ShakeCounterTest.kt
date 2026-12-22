package dev.grwallpaper.wallpaper

import org.junit.Assert.assertEquals
import org.junit.Test

class ShakeCounterTest {
    private fun shakes(force: Float, gapMillis: Long, samples: Int = 12): Int {
        val counter = ShakeCounter()
        return (0 until samples).count { counter.add(force, 0f, 0f, 10_000L + it * gapMillis) }
    }

    @Test
    fun quickJoltsAreAShake() = assertEquals(3, shakes(25f, 120L))

    @Test
    fun restingAndHandlingAreNot() {
        assertEquals(0, shakes(9.8f, 120L))
        assertEquals(0, shakes(16f, 120L))
    }

    @Test
    fun slowJoltsAreNot() = assertEquals(0, shakes(25f, 900L))
}
