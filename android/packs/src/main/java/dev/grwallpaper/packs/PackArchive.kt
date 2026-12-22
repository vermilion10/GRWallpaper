package dev.grwallpaper.packs

import java.io.Closeable
import java.io.File
import java.io.FileNotFoundException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.util.zip.ZipFile

class PackArchive(file: File) : Closeable {
    private val zip = ZipFile(file)

    val manifest: PackManifest = try {
        PackManifest.parse(readBytes("manifest.json").decodeToString())
    } catch (error: Exception) {
        zip.close()
        throw error
    }

    fun requireComplete() =
        (listOf(manifest.model) + listOfNotNull(manifest.thumb, manifest.effects, manifest.music?.file) + manifest.images + manifest.voiceFiles)
            .forEach(::entry)

    fun readBytes(path: String): ByteArray = zip.getInputStream(entry(path)).use { it.readBytes() }

    fun readBuffer(path: String): ByteBuffer {
        val file = File.createTempFile("pack", ".bin")
        try {
            zip.getInputStream(entry(path)).use { source -> file.outputStream().use(source::copyTo) }
            return RandomAccessFile(file, "rw").use { it.channel.map(FileChannel.MapMode.PRIVATE, 0, it.length()) }
        } finally {
            file.delete()
        }
    }

    override fun close() = zip.close()

    private fun entry(path: String) = zip.getEntry(path) ?: throw FileNotFoundException("$path is missing from ${zip.name}")
}
