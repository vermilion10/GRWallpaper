package dev.grwallpaper.render

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.max

private const val KTX2_MAGIC = -0x44cfcddfa7abb455L
private const val WIDTH = 20
private const val HEIGHT = 24
private const val LEVEL_COUNT = 40
private const val SUPERCOMPRESSION = 44
private const val LEVELS = 80
private const val LEVEL_BYTES = 24
private const val BASIS_LZ = 1
private const val ALIGNMENT = 4

internal inline fun <T> withTrimmedTextures(model: ByteBuffer, limit: Int, block: () -> T): T {
    val headers = trimTextures(model, limit)
    try {
        return block()
    } finally {
        headers.forEach { (start, header) -> model.duplicate().apply { position(start) }.put(header) }
    }
}

internal fun trimTextures(model: ByteBuffer, limit: Int): List<Pair<Int, ByteArray>> {
    val bytes = model.duplicate().order(ByteOrder.LITTLE_ENDIAN)
    val headers = mutableListOf<Pair<Int, ByteArray>>()
    var start = bytes.position()
    while (start + LEVELS + LEVEL_BYTES <= bytes.limit()) {
        if (bytes.getLong(start) != KTX2_MAGIC) {
            start += ALIGNMENT
            continue
        }
        val levels = bytes.getInt(start + LEVEL_COUNT)
        val table = start + LEVELS
        val end = (0 until max(levels, 1)).maxOf {
            bytes.getLong(table + it * LEVEL_BYTES) + bytes.getLong(table + it * LEVEL_BYTES + Long.SIZE_BYTES)
        }
        if (bytes.getInt(start + SUPERCOMPRESSION) != BASIS_LZ) {
            val header = ByteArray(LEVELS + levels * LEVEL_BYTES)
            bytes.duplicate().apply { position(start) }.get(header)
            if (trimImage(bytes, start, levels, limit)) headers += start to header
        }
        start += (end.toInt() + ALIGNMENT - 1) / ALIGNMENT * ALIGNMENT
    }
    return headers
}

private fun trimImage(bytes: ByteBuffer, start: Int, levels: Int, limit: Int): Boolean {
    var width = bytes.getInt(start + WIDTH)
    var height = bytes.getInt(start + HEIGHT)
    var skipped = 0
    while (skipped < levels - 1 && max(width, height) > limit) {
        width = max(width / 2, 1)
        height = max(height / 2, 1)
        skipped++
    }
    if (skipped == 0) return false
    val table = start + LEVELS
    for (offset in 0 until (levels - skipped) * LEVEL_BYTES step Long.SIZE_BYTES) {
        bytes.putLong(table + offset, bytes.getLong(table + skipped * LEVEL_BYTES + offset))
    }
    bytes.putInt(start + WIDTH, width)
    bytes.putInt(start + HEIGHT, height)
    bytes.putInt(start + LEVEL_COUNT, levels - skipped)
    return true
}
