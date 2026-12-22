package dev.grwallpaper.render

import org.junit.Assert.assertEquals
import org.junit.Test

class PropsTest {
    private val fade = FadeCurve(listOf(listOf(0f, 0f, 0f), listOf(2f, 0f, 0f), listOf(3f, 1f, 0.5f), listOf(9f, 1f, 0.5f)))

    @Test
    fun fadesBetweenKeys() {
        assertEquals(0f to 0f, fade.at(1f))
        assertEquals(0.5f to 0.25f, fade.at(2.5f))
        assertEquals(1f to 0.5f, fade.at(20f))
    }

    @Test
    fun withoutKeysStaysVisible() = assertEquals(1f to 1f, FadeCurve(emptyList()).at(4f))

    @Test
    fun findsRunsOfMouthShapes() {
        assertEquals(listOf(1 to 2, 4 to 1), runsOf(listOf(false, true, true, false, true)))
        assertEquals(emptyList<Pair<Int, Int>>(), runsOf(emptyList()))
    }
}
