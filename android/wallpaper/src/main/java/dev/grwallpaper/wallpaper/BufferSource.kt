package dev.grwallpaper.wallpaper

import android.media.MediaDataSource
import java.nio.ByteBuffer

internal class BufferSource(source: ByteBuffer) : MediaDataSource() {
    private val content = source.duplicate()

    override fun getSize() = content.limit().toLong()

    @Synchronized
    override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
        if (position >= content.limit()) return -1
        content.position(position.toInt())
        val count = minOf(size, content.remaining())
        content.get(buffer, offset, count)
        return count
    }

    override fun close() = Unit
}
