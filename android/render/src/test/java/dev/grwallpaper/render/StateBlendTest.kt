package dev.grwallpaper.render

import dev.grwallpaper.packs.PackStateSwitch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StateBlendTest {
    private val timing = PackStateSwitch(transitionSeconds = 6f, blendDelaySeconds = 1f, blendSeconds = 2f)

    private fun blend(turns: Boolean) = StateBlend().apply { configure(timing, turns) }

    private fun StateBlend.run(seconds: Int) = repeat(seconds * 10) { advance(0.1f) }

    @Test
    fun `light finishes blending while the scenery is still turning`() {
        val blend = blend(turns = true)
        blend.switchTo(1, immediately = false)
        blend.run(4)
        assertEquals(1f, blend.value)
        assertTrue(blend.turning)
        blend.run(3)
        assertFalse(blend.turning)
        assertFalse(blend.advance(0.1f))
    }

    @Test
    fun `a scene with one state ignores the second and later scenes still get it`() {
        val blend = blend(turns = false)
        blend.switchTo(1, immediately = true)
        blend.configure(timing, states = 1)
        assertEquals(0f, blend.value)
        blend.switchTo(1, immediately = false)
        assertFalse(blend.isMoving)
        blend.configure(timing, states = 2)
        assertEquals(1f, blend.value)
    }

    @Test
    fun `a request during a turn starts after it`() {
        val blend = blend(turns = true)
        blend.switchTo(1, immediately = false)
        blend.run(2)
        blend.switchTo(0, immediately = false)
        assertEquals(1, blend.target)
        blend.run(5)
        assertEquals(0, blend.target)
        assertTrue(blend.turning)
        blend.run(7)
        assertEquals(0f, blend.value)
        assertFalse(blend.turning)
    }

    @Test
    fun `scenes without a turntable can change direction at once`() {
        val blend = blend(turns = false)
        blend.switchTo(1, immediately = false)
        blend.run(2)
        blend.switchTo(0, immediately = false)
        assertEquals(0, blend.target)
        assertFalse(blend.turning)
        blend.run(4)
        assertEquals(0f, blend.value)
    }

    @Test
    fun `an immediate change skips the turn`() {
        val blend = blend(turns = true)
        blend.switchTo(1, immediately = true)
        assertEquals(1f, blend.value)
        assertFalse(blend.turning)
    }
}
