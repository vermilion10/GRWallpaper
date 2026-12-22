package dev.grwallpaper.packs

import org.junit.Assert.assertEquals
import org.junit.Test

class CharacterPositionTest {
    @Test
    fun `zooming keeps the point between the fingers in place`() {
        val before = CharacterPosition(x = 0.2f, y = -0.1f, scale = 1.2f)
        val after = before.zoomed(1.5f, 0.3f, 0.4f)
        val pointX = (0.3f - before.x) / before.scale
        val pointY = (0.4f - before.y) / before.scale
        assertEquals(0.3f, after.x + pointX * after.scale, 1e-5f)
        assertEquals(0.4f, after.y + pointY * after.scale, 1e-5f)
    }

    @Test
    fun `zooming past the limit does not drift`() {
        val largest = CharacterPosition(x = 0.2f, scale = CharacterPosition.MAX_SCALE)
        assertEquals(largest, largest.zoomed(2f, 0.9f, 0.9f))
    }

    @Test
    fun `the character cannot leave the screen`() {
        assertEquals(CharacterPosition(x = 1f, y = -1f), CharacterPosition().moved(5f, -5f))
        assertEquals(1f, CharacterPosition(y = 3f, scale = 3f).resized(1f).y)
    }

    @Test
    fun `positions survive saving and unreadable data is ignored`() {
        val saved = mapOf("a" to CharacterPositions().with(false, CharacterPosition(0.5f, 0.1f, 2f, 30f)))
        assertEquals(saved, CharacterPositions.decode(CharacterPositions.encode(saved)))
        assertEquals(emptyMap<String, CharacterPositions>(), CharacterPositions.decode("{broken"))
        assertEquals(emptyMap<String, CharacterPositions>(), CharacterPositions.decode(null))
    }
}
