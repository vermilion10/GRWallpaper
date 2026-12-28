package dev.grwallpaper.render

import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class TextureTrimTest {
    private val magic = byteArrayOf(0xAB.toByte(), 0x4B, 0x54, 0x58, 0x20, 0x32, 0x30, 0xBB.toByte())

    private fun model(vararg sizes: Pair<Int, Int>): ByteBuffer {
        val buffer = ByteBuffer.allocate(4096).order(ByteOrder.LITTLE_ENDIAN)
        sizes.forEachIndexed { index, (size, compression) ->
            val start = 16 + index * 1024
            magic.forEachIndexed { offset, byte -> buffer.put(start + offset, byte) }
            buffer.putInt(start + 20, size).putInt(start + 24, size).putInt(start + 40, 3).putInt(start + 44, compression)
            repeat(3) { level ->
                buffer.putLong(start + 80 + level * 24, 200L + level * 100)
                buffer.putLong(start + 88 + level * 24, 90L - level)
            }
        }
        return buffer
    }

    @Test
    fun `drops the largest level of images over the limit`() {
        val model = model(2048 to 2, 1024 to 2)
        val trimmed = trimTextures(model, 1024)
        assertEquals(listOf(16), trimmed.map { it.first })
        assertEquals(1024, model.getInt(36))
        assertEquals(1024, model.getInt(40))
        assertEquals(2, model.getInt(56))
        assertEquals(300L, model.getLong(96))
        assertEquals(89L, model.getLong(104))
        assertEquals(400L, model.getLong(120))
        assertEquals(1024, model.getInt(1060))
    }

    @Test
    fun `leaves images with shared codebooks alone`() {
        assertEquals(0, trimTextures(model(4096 to 1), 1024).size)
    }

    @Test
    fun `restores the model afterwards`() {
        val model = model(2048 to 2, 4096 to 2)
        val before = model.array().copyOf()
        val width = withTrimmedTextures(model, 1024) { model.getInt(1060) }
        assertEquals(1024, width)
        assertArrayEquals(before, model.array())
    }
}
