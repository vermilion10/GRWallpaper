package dev.grwallpaper.app

import android.app.WallpaperManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleResumeEffect
import dev.grwallpaper.packs.PackLibrary
import dev.grwallpaper.packs.PackManifest
import dev.grwallpaper.packs.PackType
import dev.grwallpaper.render.GrSurfaceView
import dev.grwallpaper.wallpaper.GrWallpaperService
import dev.grwallpaper.wallpaper.SceneMode
import dev.grwallpaper.wallpaper.SceneStateController
import dev.grwallpaper.wallpaper.WallpaperSettings
import dev.grwallpaper.wallpaper.WallpaperSettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun PreviewScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val library = remember { PackLibrary(context) }
    val store = remember { WallpaperSettingsStore(context) }
    val settings by store.settings.collectAsState(WallpaperSettings())
    val surface = remember { GrSurfaceView(context) }
    val renderer = surface.loop.renderer
    val states = remember { SceneStateController(context, renderer::setSceneState) }
    val loaded = remember { mutableStateMapOf<PackType, PackManifest>() }
    var expected by remember { mutableStateOf<Int?>(null) }
    var reaction by remember { mutableIntStateOf(0) }

    LaunchedEffect(library) {
        renderer.onModelReady = { loaded[it.type] = it }
        val packs = withContext(Dispatchers.IO) { library.loadSelected() }
        expected = packs.size
        packs.forEach(renderer::load)
        states.setRules(packs.firstOrNull { it.manifest.type == PackType.SCENE }?.manifest?.stateSwitch)
    }

    LaunchedEffect(settings.sceneMode) { states.setMode(settings.sceneMode) }

    LifecycleResumeEffect(surface) {
        surface.loop.resume()
        states.start()
        onPauseOrDispose {
            states.stop()
            surface.loop.pause()
        }
    }

    MaterialTheme(colorScheme = darkColorScheme()) {
        Box(Modifier.fillMaxSize()) {
            AndroidView(factory = { surface }, modifier = Modifier.fillMaxSize(), onRelease = { it.loop.release() })
            when (expected) {
                0 -> Text(
                    text = "No packs found. Copy .grpack files to\n${library.directory}",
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
                val names = loaded[PackType.SCENE]?.states.orEmpty().map { it.name }
                if (names.size > 1) {
                    val mode = settings.sceneMode.coerceAtMost(names.lastIndex)
                    FilledTonalButton(onClick = {
                        scope.launch { store.setSceneMode(if (mode == names.lastIndex) SceneMode.AUTO else mode + 1) }
                    }) { Text(if (mode == SceneMode.AUTO) "Tilt to switch" else names[mode]) }
                }
                val animations = loaded[PackType.CHARACTER]?.reactions.orEmpty().mapNotNull { it.animation }
                if (animations.isNotEmpty()) {
                    FilledTonalButton(onClick = {
                        renderer.play(animations[reaction % animations.size])
                        reaction++
                    }) { Text("Play reaction") }
                }
                if (PackType.SCENE in loaded) {
                    Button(onClick = { openWallpaperPicker(context) }) { Text("Set wallpaper") }
                }
            }
        }
    }
}

private fun openWallpaperPicker(context: Context) {
    val intent = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).putExtra(
        WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
        ComponentName(context, GrWallpaperService::class.java),
    )
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, "This device has no live wallpaper picker", Toast.LENGTH_LONG).show()
    }
}
