package dev.grwallpaper.packs

import android.content.Context
import android.util.Log
import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer

class LoadedPack(
    val manifest: PackManifest,
    val model: ByteBuffer,
    val images: Map<String, ByteArray>,
    val effects: List<PackEmitter>,
    val thumbnail: ByteArray?,
    val voices: Map<String, ByteArray>,
    val music: ByteBuffer?,
)

class PackEntry(val file: File, val manifest: PackManifest, val thumbnail: ByteArray?) {
    val key = "${file.name}:${file.length()}:${file.lastModified()}"
}

class PackLibrary(val directory: File) {
    constructor(context: Context) :
        this(checkNotNull(context.getExternalFilesDir("packs")) { "External storage is unavailable" })

    fun list(): List<PackEntry> =
        directory.listFiles { file -> file.extension == EXTENSION }.orEmpty()
            .sortedBy { it.name }
            .mapNotNull { file ->
                attempt(file) { PackEntry(file, it.manifest, it.manifest.thumb?.let(it::readBytes)) }
            }
            .distinctBy { it.manifest.type to it.manifest.id }

    fun read(entry: PackEntry): LoadedPack? = attempt(entry.file) { archive ->
        val manifest = archive.manifest
        LoadedPack(
            manifest = manifest,
            model = archive.readBuffer(manifest.model),
            images = manifest.images.associateWith(archive::readBytes),
            effects = manifest.effects?.let { PackEmitter.parse(archive.readBytes(it).decodeToString()) }.orEmpty(),
            thumbnail = entry.thumbnail,
            voices = manifest.voiceFiles.associateWith(archive::readBytes),
            music = manifest.music?.let { archive.readBuffer(it.file) },
        )
    }

    fun import(source: InputStream): PackManifest {
        directory.mkdirs()
        val incoming = File.createTempFile("import", ".part", directory)
        try {
            incoming.outputStream().use(source::copyTo)
            val manifest = PackArchive(incoming).use { archive ->
                archive.requireComplete()
                archive.manifest
            }
            val type = manifest.type.name.lowercase()
            val target = File(directory, "$type-${manifest.id.replace(UNSAFE_CHARACTERS, "_")}.$EXTENSION")
            val replaced = list().filter { it.manifest.type == manifest.type && it.manifest.id == manifest.id }
            check(incoming.renameTo(target)) { "The pack could not be saved" }
            replaced.filter { it.file != target }.forEach { it.file.delete() }
            return manifest
        } finally {
            incoming.delete()
        }
    }

    fun delete(entry: PackEntry) = entry.file.delete()

    private fun <T> attempt(file: File, block: (PackArchive) -> T): T? =
        runCatching { PackArchive(file).use(block) }
            .onFailure { Log.e("GRWallpaper", "Could not read ${file.name}", it) }
            .getOrNull()

    private companion object {
        const val EXTENSION = "grpack"
        val UNSAFE_CHARACTERS = Regex("[^A-Za-z0-9_-]")
    }
}

fun List<PackEntry>.choose(type: PackType, id: String?): PackEntry? {
    val candidates = filter { it.manifest.type == type }
    return candidates.firstOrNull { it.manifest.id == id }
        ?: candidates.firstOrNull { it.manifest.group == id }
        ?: candidates.firstOrNull()
}
