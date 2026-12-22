package dev.grwallpaper.packs

import org.junit.Assert.assertEquals
import org.junit.Test

class PackClockTest {
    @Test
    fun `day starts and ends on the hour`() {
        val clock = PackClock(dayHour = 6, nightHour = 18)
        assertEquals(listOf(1, 0, 0, 1, 1), listOf(5, 6, 17, 18, 0).map(clock::stateAt))
    }
}
