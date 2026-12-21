package dev.grwallpaper.wallpaper

import dev.grwallpaper.packs.PackStateSwitch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TiltSwitchTest {
    private val switch = TiltSwitch(PackStateSwitch(tiltDegrees = 20f, returnSeconds = 60f, transitionSeconds = 6f))

    @Test
    fun tiltingPastTheThresholdSwitchesOnce() {
        assertFalse(switch.update(15f, 10f, 0f))
        assertTrue(switch.update(-25f, 10f, 1f))
        assertEquals(1, switch.state)
        assertFalse(switch.update(-25f, 10f, 8f))
        assertFalse(switch.update(0f, 10f, 9f))
        assertTrue(switch.update(25f, 10f, 10f))
        assertEquals(0, switch.state)
    }

    @Test
    fun secondStateReturnsOnItsOwn() {
        assertTrue(switch.update(30f, 0f, 1f))
        assertFalse(switch.update(0f, 0f, 60f))
        assertTrue(switch.update(0f, 0f, 61f))
        assertEquals(0, switch.state)
    }

    @Test
    fun lyingFlatIsIgnored() {
        assertFalse(switch.update(40f, 75f, 1f))
        assertEquals(0, switch.state)
    }
}
