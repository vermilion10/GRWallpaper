@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package dev.grwallpaper.app

import android.app.WallpaperManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleResumeEffect
import dev.grwallpaper.packs.CharacterPosition
import dev.grwallpaper.packs.CharacterPositions
import dev.grwallpaper.packs.PackLibrary
import dev.grwallpaper.packs.PackTrigger
import dev.grwallpaper.packs.PackType
import dev.grwallpaper.render.GrSurfaceView
import dev.grwallpaper.wallpaper.ActiveWallpaper
import dev.grwallpaper.wallpaper.Detail
import dev.grwallpaper.wallpaper.GrWallpaperService
import dev.grwallpaper.wallpaper.GyroTilt
import dev.grwallpaper.wallpaper.IdleMode
import dev.grwallpaper.wallpaper.PackSession
import dev.grwallpaper.wallpaper.ReactionController
import dev.grwallpaper.wallpaper.SceneMusic
import dev.grwallpaper.wallpaper.SceneStateController
import dev.grwallpaper.wallpaper.ShakeSensor
import dev.grwallpaper.wallpaper.WallpaperSettings
import dev.grwallpaper.wallpaper.WallpaperSettingsStore
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

@Composable
fun PreviewScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val packs = remember { PackLibrary(context) }
    val store = remember { WallpaperSettingsStore(context) }
    val library = remember { LibraryState(context, packs, store) }
    val updates = remember { UpdateState(context) }
    val settings by store.draft.collectAsState(WallpaperSettings())
    val surface = remember { GrSurfaceView(context) }
    val renderer = surface.loop.renderer
    val states = remember { SceneStateController(context, renderer::setSceneState) }
    val gyro = remember { GyroTilt(context) { horizontal, vertical -> renderer.setTilt(horizontal, vertical, 0f) } }
    val loading = remember { mutableStateMapOf<PackType, Unit>() }
    var reading by remember { mutableStateOf(false) }
    var subtitle by remember { mutableStateOf("") }
    var sheetOpen by remember { mutableStateOf(false) }
    var adjusting by remember { mutableStateOf(false) }
    var aboutOpen by remember { mutableStateOf(false) }
    var slow by remember { mutableStateOf(false) }
    var portrait by remember { mutableStateOf(true) }
    var positions by remember { mutableStateOf<Map<String, CharacterPositions>?>(null) }
    val reactions = remember { ReactionController(context, renderer) { subtitle = it.text.replace("\\n", "\n") } }
    val shake = remember { ShakeSensor(context) { reactions.respond(PackTrigger.SHAKE) } }
    val music = remember { SceneMusic(context) }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { sources ->
        scope.launch {
            library.import(sources)
            if (library.failure != null && library.items?.isNotEmpty() == true) sheetOpen = true
        }
    }

    var greeted by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(store) {
        if (ActiveWallpaper.isShown(context)) store.keepApplied()
        renderer.onModelReady = {
            loading -= it.type
            if (it.type == PackType.CHARACTER) {
                if (greeted != null && greeted != it.id) reactions.respond(PackTrigger.SELECT)
                greeted = it.id
            }
        }
        renderer.onSlow = { slow = true }
        val session = PackSession(packs, renderer, states, reactions, music) { type, pack ->
            if (pack == null) loading -= type else loading[type] = Unit
        }
        store.draft.map { it.packs }.distinctUntilChanged().collect {
            library.refresh()
            reading = true
            session.show(it)
            reading = false
        }
    }

    LaunchedEffect(updates) { updates.checkOnOpen() }

    LaunchedEffect(settings.sceneModes, settings.motion) { states.configure(settings) }

    LaunchedEffect(settings.voice, settings.touch, settings.idle) {
        reactions.voiceEnabled = settings.voice
        reactions.touchEnabled = settings.touch
        reactions.lively = settings.idle == IdleMode.LIVELY
        renderer.still = settings.idle == IdleMode.STILL
    }

    LaunchedEffect(settings.detail, settings.packs) { slow = false }

    LaunchedEffect(settings.detail) {
        renderer.resolutionScale = Detail.scaleOf(settings.detail)
        renderer.simplified = Detail.isSimplified(settings.detail)
    }

    LaunchedEffect(settings.music, settings.musicVolume) { music.configure(settings) }

    LaunchedEffect(settings.breeze) { renderer.breeze = settings.breeze }

    LaunchedEffect(settings.bracelet) { renderer.bracelet = settings.bracelet }

    LaunchedEffect(store) { positions = store.draft.first().characterPositions }

    LaunchedEffect(positions) {
        val latest = positions ?: return@LaunchedEffect
        renderer.characterPositions = latest
        delay(300)
        store.setCharacterPositions(latest)
    }

    LaunchedEffect(settings.frameRate) { surface.loop.frameRate = settings.frameRate }

    LaunchedEffect(subtitle) {
        if (subtitle.isEmpty()) return@LaunchedEffect
        do delay(500) while (reactions.isBusy)
        subtitle = ""
    }

    LifecycleResumeEffect(surface) {
        surface.loop.resume()
        states.start()
        music.start()
        reactions.start()
        onPauseOrDispose {
            music.stop()
            states.stop()
            reactions.stop()
            surface.loop.pause()
        }
    }

    LifecycleResumeEffect(settings.motion, settings.touch) {
        gyro.listen(settings.motion)
        shake.listen(settings.motion && settings.touch)
        onPauseOrDispose {
            gyro.listen(false)
            shake.listen(false)
        }
    }

    val items = library.items
    val character = items.orEmpty().filter { it.manifest.type == PackType.CHARACTER }
        .chosen(settings.packs.characterId)?.manifest
    val hasScene = items.orEmpty().any { it.manifest.type == PackType.SCENE }
    val saved = character?.let { positions?.get(it.id) } ?: CharacterPositions()
    val position = saved.get(portrait)
    val move: (CharacterPosition) -> Unit = { next ->
        character?.let { positions = positions.orEmpty() + (it.id to saved.with(portrait, next)) }
    }
    val finish: () -> Unit = {
        adjusting = false
        positions?.let { scope.launch { store.setCharacterPositions(it) } }
    }

    BackHandler(adjusting, finish)

    Box(Modifier.fillMaxSize().onSizeChanged { portrait = it.height > it.width }) {
        AndroidView(factory = { surface }, modifier = Modifier.fillMaxSize(), onRelease = { it.loop.release() })
        Box(
            Modifier.fillMaxSize().pointerInput(reactions) {
                var start = Offset.Zero
                detectTapGestures(onPress = { start = it }) { end ->
                    if ((end - start).getDistance() < viewConfiguration.touchSlop) reactions.tap(end.x, end.y)
                }
            },
        )
        if (adjusting && character != null) AdjustGestures(character.name, position, move, Modifier.fillMaxSize())
        when {
            items == null || reading || loading.isNotEmpty() -> ContainedLoadingIndicator(Modifier.align(Alignment.Center))
            items.isEmpty() -> MissingPacks(
                title = "No packs yet",
                text = "Import a scene pack and a character pack (.grpack) to get started.",
                importing = library.importing,
                failure = library.failure,
                onImport = { importer.launch(ANY_FILE) },
                onAbout = { aboutOpen = true },
                modifier = Modifier.align(Alignment.Center),
            )
            !hasScene -> MissingPacks(
                title = "Add a scene",
                text = "${character?.name ?: "Your character"} needs a scene to stand in. Import a scene pack (.grpack) to continue.",
                importing = library.importing,
                failure = null,
                onImport = { importer.launch(ANY_FILE) },
                onAbout = null,
                modifier = Modifier.align(Alignment.Center),
            )
            slow && !adjusting && !sheetOpen -> SlowHint(
                lighter = Detail.lighterThan(settings.detail),
                onLighten = { scope.launch { store.setDetail(it) } },
                onLibrary = {
                    slow = false
                    sheetOpen = true
                },
                onDismiss = { slow = false },
                modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(16.dp).widthIn(max = 480.dp),
            )
        }
        if (subtitle.isNotEmpty() && !adjusting) {
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding()
                    .padding(start = 24.dp, end = 24.dp, bottom = 104.dp),
            ) {
                Text(subtitle, Modifier.padding(horizontal = 20.dp, vertical = 12.dp), textAlign = TextAlign.Center)
            }
        }
        if (adjusting && character != null) {
            AdjustPanel(
                name = character.name,
                position = position,
                onChange = move,
                onDone = finish,
                modifier = Modifier.align(if (portrait) Alignment.BottomCenter else Alignment.BottomEnd)
                    .statusBarsPadding().navigationBarsPadding().padding(16.dp).widthIn(max = if (portrait) 420.dp else 320.dp),
            )
        } else if (!items.isNullOrEmpty()) {
            HorizontalFloatingToolbar(
                expanded = true,
                modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(16.dp),
            ) {
                TextButton(onClick = { sheetOpen = true }) { Text("Library") }
                if (character != null && hasScene) {
                    TextButton(onClick = { adjusting = true }) { Text("Adjust") }
                }
                if (hasScene) {
                    Button(onClick = { scope.launch { setWallpaper(context, store, positions) } }) { Text("Set wallpaper") }
                }
            }
        }
    }

    if (sheetOpen) {
        LibrarySheet(
            library = library,
            settings = settings,
            actions = SheetActions(
                import = { importer.launch(ANY_FILE) },
                select = { scope.launch { store.selectPack(it.manifest.type, it.manifest.id) } },
                remove = { scope.launch { library.remove(it) } },
                setSceneMode = { id, mode -> scope.launch { store.setSceneMode(id, mode) } },
                setFrameRate = { scope.launch { store.setFrameRate(it) } },
                setVoice = { scope.launch { store.setVoice(it) } },
                setMotion = { scope.launch { store.setMotion(it) } },
                setTouch = { scope.launch { store.setTouch(it) } },
                setGreetings = { scope.launch { store.setGreetings(it) } },
                setIdle = { scope.launch { store.setIdle(it) } },
                setDetail = { scope.launch { store.setDetail(it) } },
                setBreeze = { scope.launch { store.setBreeze(it) } },
                setBracelet = { scope.launch { store.setBracelet(it) } },
                setMusic = { scope.launch { store.setMusic(it) } },
                setMusicVolume = { scope.launch { store.setMusicVolume(it) } },
            ),
            updates = updates,
            onDismiss = { sheetOpen = false },
        )
    }
    if (aboutOpen) {
        ModalBottomSheet(onDismissRequest = { aboutOpen = false }) {
            Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 24.dp)) {
                AboutSection(updates)
            }
        }
    }
    UpdateDialog(updates)
}

@Composable
private fun SlowHint(
    lighter: Int?,
    onLighten: (Int) -> Unit,
    onLibrary: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier,
) {
    Surface(modifier, shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(start = 24.dp, end = 16.dp, top = 20.dp, bottom = 8.dp)) {
            Text("Running slowly", style = MaterialTheme.typography.titleMedium)
            Text(
                if (lighter == null) {
                    "These packs are heavy for this device. Choose a simpler scene or assistant."
                } else {
                    "Lower the detail to make it smoother, or choose a simpler scene or assistant."
                },
                Modifier.padding(top = 4.dp),
            )
            FlowRow(Modifier.align(Alignment.End)) {
                TextButton(onClick = onDismiss) { Text("Dismiss") }
                TextButton(onClick = onLibrary) { Text("Library") }
                if (lighter != null) TextButton(onClick = { onLighten(lighter) }) { Text("Use ${Detail.nameOf(lighter)}") }
            }
        }
    }
}

@Composable
private fun MissingPacks(
    title: String,
    text: String,
    importing: Boolean,
    failure: String?,
    onImport: () -> Unit,
    onAbout: (() -> Unit)?,
    modifier: Modifier,
) {
    Surface(modifier.padding(24.dp), shape = MaterialTheme.shapes.extraLarge) {
        Column(
            modifier = Modifier.padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(title, style = MaterialTheme.typography.headlineSmall)
            Text(text, textAlign = TextAlign.Center)
            failure?.let { Text(it, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center) }
            if (importing) ContainedLoadingIndicator() else Button(onClick = onImport) { Text("Import packs") }
            onAbout?.let { TextButton(onClick = it) { Text("About") } }
        }
    }
}

private val ANY_FILE = arrayOf("*/*")

private suspend fun setWallpaper(context: Context, store: WallpaperSettingsStore, positions: Map<String, CharacterPositions>?) {
    positions?.let { store.setCharacterPositions(it) }
    store.apply()
    if (ActiveWallpaper.isShownEverywhere(context)) {
        Toast.makeText(context, "Wallpaper updated", Toast.LENGTH_SHORT).show()
    } else {
        openWallpaperPicker(context)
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
