package dev.grwallpaper.render

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

class LeashTest {
    private val leash = Leash(0.4f).apply { rest(1f, 2f) }

    @Test
    fun smallMovesAreLeftAlone() {
        leash.pull(1.05f, 2f)
        assertEquals(0f, leash.x, 0.001f)
    }

    @Test
    fun longWalksStayWithinReach() {
        leash.pull(1.5f, 5f)
        val left = hypot(1.5f + leash.x - 1f, 5f + leash.z - 2f)
        assertTrue(left in 0.35f..0.4001f)
    }

    @Test
    fun standingStillNeedsNoPull() {
        leash.pull(1.5f, 5f)
        leash.pull(1f, 2f)
        assertEquals(0f, leash.x, 0f)
        assertEquals(0f, leash.z, 0f)
    }
}
