package dev.grwallpaper.render

import org.junit.Assert.assertArrayEquals
import org.junit.Test

class ClockHandsTest {
    private fun apply(matrix: FloatArray, point: FloatArray) =
        FloatArray(3) { row -> matrix[row] * point[0] + matrix[4 + row] * point[1] + matrix[8 + row] * point[2] + matrix[12 + row] }

    @Test
    fun turnsAroundTheCenter() {
        val matrix = turnAround(listOf(1f, 2f, 3f), listOf(0f, 0f, 2f), 90f)
        assertArrayEquals(floatArrayOf(1f, 2f, 3f), apply(matrix, floatArrayOf(1f, 2f, 3f)), 1e-5f)
        assertArrayEquals(floatArrayOf(1f, 3f, 3f), apply(matrix, floatArrayOf(2f, 2f, 3f)), 1e-5f)
    }
}
