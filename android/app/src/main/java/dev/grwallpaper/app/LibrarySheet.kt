@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package dev.grwallpaper.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.carousel.HorizontalUncontainedCarousel
import androidx.compose.material3.carousel.rememberCarouselState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.grwallpaper.packs.PackType
import dev.grwallpaper.wallpaper.SceneMode
import dev.grwallpaper.wallpaper.WallpaperSettings

class SheetActions(
    val import: () -> Unit,
    val select: (LibraryItem) -> Unit,
    val remove: (LibraryItem) -> Unit,
    val setSceneMode: (Int) -> Unit,
    val setFrameRate: (Int) -> Unit,
    val setVoice: (Boolean) -> Unit,
    val setCameraSway: (Boolean) -> Unit,
    val setBreeze: (Boolean) -> Unit,
    val setMusic: (Boolean) -> Unit,
    val setMusicVolume: (Float) -> Unit,
)

@Composable
fun LibrarySheet(
    library: LibraryState,
    settings: WallpaperSettings,
    actions: SheetActions,
    onDismiss: () -> Unit,
) {
    val items = library.items.orEmpty()
    val scenes = items.filter { it.manifest.type == PackType.SCENE }
    val characters = items.filter { it.manifest.type == PackType.CHARACTER }
    val scene = scenes.chosen(settings.packs.sceneId)
    val character = characters.chosen(settings.packs.characterId)
    var removing by remember { mutableStateOf<LibraryItem?>(null) }

    ModalBottomSheet(onDismissRequest = onDismiss, scrimColor = Color.Transparent) {
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 24.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Library", Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
                if (library.importing) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Importing packs")
                        LoadingIndicator(Modifier.size(48.dp))
                    }
                } else {
                    FilledTonalButton(onClick = actions.import) { Text("Import packs") }
                }
            }
            library.failure?.let {
                Text(
                    text = it,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                )
            }
            PackShelf("Scenes", "No scenes yet. Import a scene pack.", scenes, scene, 224.dp, 140.dp, actions) { removing = it }
            PackShelf(
                "Assistants", "No assistants yet. Import a character pack.",
                characters, character, 128.dp, 200.dp, actions,
            ) { removing = it }

            val states = scene?.manifest?.states.orEmpty().map { it.name }
            if (states.size > 1) {
                val automatic = if (scene?.manifest?.stateSwitch?.clock != null) "By time of day" else "Tilt to switch"
                SectionTitle("Scene state")
                Choices(
                    options = listOf(SceneMode.AUTO to automatic) + states.mapIndexed { index, name -> index to name },
                    selected = settings.sceneMode.coerceAtMost(states.lastIndex),
                    onSelect = actions.setSceneMode,
                )
            }
            SectionTitle("Frame rate")
            Choices(listOf(30 to "30 fps", 60 to "60 fps"), settings.frameRate, actions.setFrameRate)
            Text(
                text = "60 fps uses more battery.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 16.dp),
            )
            scene?.manifest?.music?.let { music ->
                SwitchRow("Music", "${music.name}. Stays quiet while other apps play audio", settings.music, actions.setMusic)
                if (settings.music) VolumeRow("Music volume", settings.musicVolume, actions.setMusicVolume)
            }
            SwitchRow("Voice lines", "Play when you tap the assistant", settings.voice, actions.setVoice)
            SwitchRow("Camera sway", "Move the view as you tilt the device", settings.cameraSway, actions.setCameraSway)
            SwitchRow("Breeze", "Stir hair and clothes while the assistant stands still", settings.breeze, actions.setBreeze)
        }
    }

    removing?.let { item ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("Remove ${item.manifest.name}?") },
            text = { Text("This deletes the pack from GRWallpaper. To use it again, import its file.") },
            confirmButton = {
                TextButton(onClick = {
                    removing = null
                    actions.remove(item)
                }) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Cancel") } },
        )
    }
}

internal fun List<LibraryItem>.chosen(id: String?) = firstOrNull { it.manifest.id == id } ?: firstOrNull()

@Composable
private fun SectionTitle(text: String) = Text(
    text = text,
    style = MaterialTheme.typography.titleLarge,
    modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 24.dp, bottom = 12.dp).semantics { heading() },
)

@Composable
private fun PackShelf(
    title: String,
    emptyText: String,
    items: List<LibraryItem>,
    selected: LibraryItem?,
    itemWidth: Dp,
    itemHeight: Dp,
    actions: SheetActions,
    onRemove: (LibraryItem) -> Unit,
) {
    SectionTitle(title)
    if (selected == null) {
        Text(
            text = emptyText,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 24.dp),
        )
        return
    }
    key(items.size) {
        HorizontalUncontainedCarousel(
            state = rememberCarouselState { items.size },
            itemWidth = itemWidth,
            itemSpacing = 8.dp,
            contentPadding = PaddingValues(horizontal = 24.dp),
            modifier = Modifier.fillMaxWidth().height(itemHeight),
        ) { index ->
            val item = items[index]
            val chosen = item === selected
            val shape = MaterialTheme.shapes.extraLarge
            val border = if (chosen) BorderStroke(4.dp, MaterialTheme.colorScheme.primary) else null
            Box(
                Modifier.fillMaxSize()
                    .maskClip(shape)
                    .then(if (border == null) Modifier else Modifier.maskBorder(border, shape))
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                    .selectable(chosen, role = Role.RadioButton) { actions.select(item) },
            ) {
                item.image?.let {
                    Image(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                }
                Text(
                    text = item.manifest.name,
                    color = Color.White,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth()
                        .background(Color.Black.copy(alpha = 0.6f))
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                )
            }
        }
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(selected.manifest.name, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
        TextButton(onClick = { onRemove(selected) }) { Text("Remove") }
    }
}

@Composable
private fun Choices(options: List<Pair<Int, String>>, selected: Int, onSelect: (Int) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
    ) {
        options.forEachIndexed { index, (value, label) ->
            ToggleButton(
                checked = value == selected,
                onCheckedChange = { onSelect(value) },
                modifier = Modifier.weight(1f).semantics { role = Role.RadioButton },
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 12.dp),
                shapes = when (index) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                },
            ) { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
}

@Composable
private fun VolumeRow(title: String, volume: Float, onChange: (Float) -> Unit) {
    var level by remember { mutableFloatStateOf(volume) }
    Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 8.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        Slider(
            value = level,
            onValueChange = { level = it },
            onValueChangeFinished = { onChange(level) },
            valueRange = 0.1f..1f,
            modifier = Modifier.semantics { contentDescription = title },
        )
    }
}

@Composable
private fun SwitchRow(title: String, detail: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth()
            .toggleable(checked, role = Role.Switch, onValueChange = onChange)
            .heightIn(min = 72.dp)
            .padding(horizontal = 24.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}
