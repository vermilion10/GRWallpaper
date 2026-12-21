package dev.grwallpaper.app

import android.util.Log
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleResumeEffect
import dev.grwallpaper.packs.PackArchive
import dev.grwallpaper.packs.PackManifest
import dev.grwallpaper.packs.PackType
import dev.grwallpaper.render.GrSurfaceView
import java.io.File
import java.nio.ByteBuffer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun PreviewScreen(packDirectory: File) {
    val context = LocalContext.current
    val surface = remember { GrSurfaceView(context) }
    val loaded = remember { mutableStateMapOf<PackType, PackManifest>() }
    var expected by remember { mutableStateOf<Int?>(null) }
    var state by remember { mutableIntStateOf(0) }
    var reaction by remember { mutableIntStateOf(0) }

    LaunchedEffect(packDirectory) {
        surface.renderer.onModelReady = { loaded[it.type] = it }
        val packs = withContext(Dispatchers.IO) { readPacks(packDirectory) }
        expected = packs.size
        packs.forEach { (manifest, model) -> surface.renderer.load(manifest, model) }
    }

    LifecycleResumeEffect(surface) {
        surface.resume()
        onPauseOrDispose { surface.pause() }
    }

    MaterialTheme(colorScheme = darkColorScheme()) {
        Box(Modifier.fillMaxSize()) {
            AndroidView(factory = { surface }, modifier = Modifier.fillMaxSize(), onRelease = { it.release() })
            when (expected) {
                0 -> Text(
                    text = "No packs found. Copy .grpack files to\n$packDirectory",
                    color = Color.White,
                    modifier = Modifier.align(Alignment.Center).padding(24.dp),
                )
                loaded.size -> Unit
                else -> CircularProgressIndicator(Modifier.align(Alignment.Center))
            }
            Row(
                modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val states = loaded[PackType.SCENE]?.states.orEmpty()
                if (states.size > 1) {
                    FilledTonalButton(onClick = {
                        state = (state + 1) % states.size
                        surface.renderer.setSceneState(state)
                    }) { Text(states[state].name) }
                }
                val animations = loaded[PackType.CHARACTER]?.reactions.orEmpty().mapNotNull { it.animation }
                if (animations.isNotEmpty()) {
                    FilledTonalButton(onClick = {
                        surface.renderer.play(animations[reaction % animations.size])
                        reaction++
                    }) { Text("Play reaction") }
                }
            }
        }
    }
}

private fun readPacks(directory: File): List<Pair<PackManifest, ByteBuffer>> =
    directory.listFiles { file -> file.extension == "grpack" }.orEmpty()
        .mapNotNull { file ->
            runCatching { PackArchive(file).use { it.manifest to it.readBuffer(it.manifest.model) } }
                .onFailure { Log.e("GRWallpaper", "Could not read ${file.name}", it) }
                .getOrNull()
        }
        .distinctBy { it.first.type }
        .sortedBy { it.first.type }
