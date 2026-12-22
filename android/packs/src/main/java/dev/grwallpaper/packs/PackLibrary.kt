package dev.grwallpaper.packs

import android.content.Context
import android.util.Log
import java.io.File
import java.nio.ByteBuffer

class LoadedPack(
    val manifest: PackManifest,
    val model: ByteBuffer,
    val images: Map<String, ByteArray>,
    val effects: List<PackEmitter>,
    val thumbnail: ByteArray?,
    val voices: Map<String, ByteArray>,
)

class PackLibrary(context: Context) {
    val directory: File = checkNotNull(context.getExternalFilesDir("packs")) { "External storage is unavailable" }

    fun loadSelected(): List<LoadedPack> =
        directory.listFiles { file -> file.extension == "grpack" }.orEmpty()
            .sortedBy { it.name }
            .mapNotNull(::identify)
            .distinctBy { it.second }
            .sortedBy { it.second }
            .mapNotNull { (file, _) -> read(file) }

    private fun identify(file: File): Pair<File, PackType>? =
        attempt(file) { archive -> file to archive.manifest.type }

    private fun read(file: File): LoadedPack? = attempt(file) { archive ->
        val manifest = archive.manifest
        val images = manifest.states.mapNotNull { it.settings.environment?.image } + listOfNotNull(manifest.postProcess?.lut)
        LoadedPack(
            manifest = manifest,
            model = archive.readBuffer(manifest.model),
            images = images.distinct().associateWith(archive::readBytes),
            effects = manifest.effects?.let { PackEmitter.parse(archive.readBytes(it).decodeToString()) }.orEmpty(),
            thumbnail = manifest.thumb?.let(archive::readBytes),
            voices = manifest.reactions.mapNotNull { it.voice }.distinct().associateWith(archive::readBytes),
        )
    }

    private fun <T> attempt(file: File, block: (PackArchive) -> T): T? =
        runCatching { PackArchive(file).use(block) }
            .onFailure { Log.e("GRWallpaper", "Could not read ${file.name}", it) }
            .getOrNull()
}
