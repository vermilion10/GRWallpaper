package dev.grwallpaper.render

import dev.grwallpaper.packs.PackCamera
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MirrorProjectionTest {
    private val lens = PackCamera(position = listOf(1f, 2f, 3f), forward = listOf(0f, 0f, -1f), up = listOf(0f, 1f, 0f))
    private val mirror = MirrorProjection(lens, 0.6f, floatArrayOf(0f, 1f, 0f, 1f))

    @Test
    fun placesTheCameraBelowTheWater() {
        assertArrayEquals(doubleArrayOf(1.0, -4.0, 3.0), mirror.eye, 1e-9)
        assertArrayEquals(doubleArrayOf(0.0, 0.0, -1.0), mirror.direction, 1e-9)
    }

    @Test
    fun aimsAtTheReflectedPoint() {
        val reflected = project(mirror.clipFromWorld.map { it.toDouble() }.toDoubleArray(), 1.0, -2.0, -7.0)
        val viewed = project(mirror.projection, 0.0, 4.0, -10.0)
        assertEquals(viewed[0] / viewed[3], reflected[0] / reflected[3], 1e-5)
        assertEquals(viewed[1] / viewed[3], reflected[1] / reflected[3], 1e-5)
    }

    @Test
    fun clipsWhatIsUnderWater() {
        val under = project(mirror.clippedProjection, 0.0, 2.9, -10.0)
        val above = project(mirror.clippedProjection, 0.0, 3.1, -10.0)
        assertTrue(under[2] < -under[3])
        assertTrue(above[2] > -above[3] && above[2] < above[3])
    }

    private fun project(matrix: DoubleArray, x: Double, y: Double, z: Double) =
        DoubleArray(4) { matrix[it] * x + matrix[4 + it] * y + matrix[8 + it] * z + matrix[12 + it] }
}
