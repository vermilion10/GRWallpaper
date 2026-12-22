package dev.grwallpaper.app

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import dev.grwallpaper.packs.PackEntry
import dev.grwallpaper.packs.PackLibrary
import dev.grwallpaper.packs.PackManifest
import dev.grwallpaper.wallpaper.WallpaperSettingsStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class LibraryItem(val entry: PackEntry, val image: ImageBitmap?) {
    val manifest: PackManifest get() = entry.manifest
}

class LibraryState(
    private val context: Context,
    private val library: PackLibrary,
    private val store: WallpaperSettingsStore,
) {
    var items by mutableStateOf<List<LibraryItem>?>(null)
        private set
    var importing by mutableStateOf(false)
        private set
    var failure by mutableStateOf<String?>(null)
        private set

    suspend fun refresh() {
        items = withContext(Dispatchers.IO) {
            library.list().map { entry ->
                val bytes = entry.thumbnail
                LibraryItem(entry, bytes?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }?.asImageBitmap())
            }
        }
    }

    suspend fun import(sources: List<Uri>) {
        if (sources.isEmpty() || importing) return
        importing = true
        failure = null
        var failed = 0
        try {
            for (source in sources) {
                try {
                    val manifest = withContext(Dispatchers.IO) {
                        checkNotNull(context.contentResolver.openInputStream(source)).use(library::import)
                    }
                    store.selectPack(manifest.type, manifest.id)
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    failed++
                }
            }
            store.markLibraryChanged()
        } finally {
            importing = false
        }
        if (failed > 0) {
            val subject = if (failed == 1) "1 file was" else "$failed files were"
            failure = "$subject not imported. Choose .grpack files made for this version, and check that storage isn't full."
        }
    }

    suspend fun remove(item: LibraryItem) {
        withContext(Dispatchers.IO) { library.delete(item.entry) }
        store.markLibraryChanged()
    }
}
