package dev.grwallpaper.render

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.google.android.filament.Engine
import com.google.android.filament.Texture
import dev.grwallpaper.packs.PackEnvironment
import java.nio.ByteBuffer

private const val FACES = 6

private fun decode(bytes: ByteArray): Bitmap {
    val options = BitmapFactory.Options().apply {
        inPremultiplied = false
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    return checkNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)) { "Unreadable image in pack" }
}

private fun Bitmap.pixels(): ByteBuffer {
    val buffer = ByteBuffer.allocateDirect(width * height * 4)
    copyPixelsToBuffer(buffer)
    buffer.flip()
    return buffer
}

private fun descriptor(buffer: ByteBuffer) =
    Texture.PixelBufferDescriptor(buffer, Texture.Format.RGBA, Texture.Type.UBYTE)

private fun flatTexture(engine: Engine, width: Int, height: Int, pixels: ByteBuffer): Texture =
    Texture.Builder()
        .width(width)
        .height(height)
        .levels(1)
        .sampler(Texture.Sampler.SAMPLER_2D)
        .format(Texture.InternalFormat.RGBA8)
        .build(engine)
        .apply { setImage(engine, 0, descriptor(pixels)) }

private fun emptyCubemap(engine: Engine, size: Int, levels: Int): Texture =
    Texture.Builder()
        .width(size)
        .height(size)
        .levels(levels)
        .sampler(Texture.Sampler.SAMPLER_CUBEMAP)
        .format(Texture.InternalFormat.RGBA8)
        .build(engine)

internal fun solidTexture(engine: Engine, red: Int, green: Int, blue: Int): Texture {
    val pixel = ByteBuffer.allocateDirect(4)
    intArrayOf(red, green, blue, 255).forEach { pixel.put(it.toByte()) }
    pixel.flip()
    return flatTexture(engine, 1, 1, pixel)
}

internal fun imageTexture(engine: Engine, bytes: ByteArray): Texture {
    val bitmap = decode(bytes)
    return flatTexture(engine, bitmap.width, bitmap.height, bitmap.pixels())
}

internal fun blackCubemap(engine: Engine): Texture = emptyCubemap(engine, 1, 1).apply {
    setImage(engine, 0, 0, 0, 0, 1, 1, FACES, descriptor(ByteBuffer.allocateDirect(FACES * 4)))
}

internal fun environmentTexture(engine: Engine, bytes: ByteArray, info: PackEnvironment): Texture {
    val atlas = decode(bytes).pixels()
    val stride = info.size * FACES * 4
    val texture = emptyCubemap(engine, info.size, info.levels)
    var top = 0
    repeat(info.levels) { level ->
        val edge = info.size shr level
        val faces = ByteBuffer.allocateDirect(edge * edge * 4 * FACES)
        val row = ByteArray(edge * 4)
        repeat(FACES * edge) { line ->
            atlas.position((top + line % edge) * stride + line / edge * edge * 4)
            atlas.get(row)
            faces.put(row)
        }
        faces.flip()
        texture.setImage(engine, level, 0, 0, 0, edge, edge, FACES, descriptor(faces))
        top += edge
    }
    return texture
}
