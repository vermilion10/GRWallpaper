package dev.grwallpaper.packs

import java.io.Closeable
import java.io.File
import java.io.FileNotFoundException
import java.nio.ByteBuffer
import java.nio.channels.Channels
import java.util.zip.ZipFile

class PackArchive(file: File) : Closeable {
    private val zip = ZipFile(file)

    val manifest: PackManifest = try {
        PackManifest.parse(readBytes("manifest.json").decodeToString())
    } catch (error: Exception) {
        zip.close()
        throw error
    }

    fun readBytes(path: String): ByteArray = zip.getInputStream(entry(path)).use { it.readBytes() }

    fun readBuffer(path: String): ByteBuffer {
        val entry = entry(path)
        val buffer = ByteBuffer.allocateDirect(Math.toIntExact(entry.size))
        Channels.newChannel(zip.getInputStream(entry)).use { channel ->
            while (buffer.hasRemaining() && channel.read(buffer) >= 0) Unit
        }
        buffer.flip()
        return buffer
    }

    override fun close() = zip.close()

    private fun entry(path: String) = zip.getEntry(path) ?: throw FileNotFoundException("$path is missing from ${zip.name}")
}
