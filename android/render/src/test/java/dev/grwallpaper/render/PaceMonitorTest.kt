package dev.grwallpaper.render

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PaceMonitorTest {
    private val monitor = PaceMonitor()
    private var now = 1_000_000_000L

    private fun reports(framesPerSecond: Double, seconds: Double): Int {
        var count = 0
        repeat((framesPerSecond * seconds).toInt()) {
            now += (1e9 / framesPerSecond).toLong()
            if (monitor.isSlowAfter(now)) count++
        }
        return count
    }

    @Test
    fun acceptsAnOrdinaryPace() {
        assertEquals(0, reports(30.0, 60.0))
        assertEquals(0, reports(23.0, 60.0))
    }

    @Test
    fun reportsASlowPaceOnce() {
        assertEquals(1, reports(19.5, 60.0))
    }

    @Test
    fun reportsAVerySlowPace() {
        assertEquals(1, reports(2.0, 20.0))
    }

    @Test
    fun ignoresTheFirstSecondsAfterLoading() {
        assertEquals(0, reports(5.0, 2.0))
        assertEquals(0, reports(30.0, 30.0))
    }

    @Test
    fun ignoresPauses() {
        repeat(10) {
            assertEquals(0, reports(30.0, 4.0))
            now += 20_000_000_000L
        }
    }

    @Test
    fun reportsAgainAfterAReset() {
        assertTrue(reports(10.0, 20.0) == 1)
        monitor.reset()
        assertFalse(monitor.isSlowAfter(now))
        assertEquals(1, reports(10.0, 20.0))
    }
}
