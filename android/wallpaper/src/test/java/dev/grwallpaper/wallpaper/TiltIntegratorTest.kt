package dev.grwallpaper.wallpaper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TiltIntegratorTest {
    @Test
    fun turningMovesTheTiltAndStayingStillRestoresIt() {
        val tilt = TiltIntegrator()
        repeat(10) { tilt.add(horizontalRate = 50f, verticalRate = -20f, seconds = 0.02f) }
        assertTrue(tilt.horizontal > 5f)
        assertTrue(tilt.vertical < -2f)
        repeat(1000) { tilt.add(0f, 0f, 0.02f) }
        assertEquals(0f, tilt.horizontal, 0.01f)
        assertEquals(0f, tilt.vertical, 0.01f)
    }

    @Test
    fun tiltStaysWithinTheLimit() {
        val tilt = TiltIntegrator(limitDegrees = 30f)
        repeat(100) { tilt.add(500f, -500f, 0.02f) }
        assertTrue(tilt.horizontal in 25f..30f)
        assertTrue(tilt.vertical in -30f..-25f)
    }

    @Test
    fun longGapsBetweenEventsAreIgnored() {
        val tilt = TiltIntegrator()
        tilt.add(100f, 100f, 5f)
        assertEquals(0f, tilt.horizontal, 0f)
    }
}
