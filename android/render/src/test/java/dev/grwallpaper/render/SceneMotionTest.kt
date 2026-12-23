package dev.grwallpaper.render

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SceneMotionTest {
    private val motions = SceneMotion.listOf(listOf("switch0", "motion0", "motion1@1")) { 2f }

    @Test
    fun `only looping motions are taken from the model`() {
        assertEquals(listOf(1, 2), motions.map { it.index })
    }

    @Test
    fun `a motion starts over when it ends`() {
        repeat(5) { motions[0].advance(0.5f, 0) }

        assertEquals(0.5f, motions[0].time)
    }

    @Test
    fun `a motion of one state waits while the other is shown`() {
        assertFalse(motions[1].advance(0.5f, 0))
        assertEquals(0f, motions[1].time)
        assertTrue(motions[1].advance(0.5f, 1))
    }
}
