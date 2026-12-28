@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package dev.grwallpaper.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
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
import dev.grwallpaper.wallpaper.Detail
import dev.grwallpaper.wallpaper.IdleMode
import dev.grwallpaper.wallpaper.SceneMode
import dev.grwallpaper.wallpaper.WallpaperSettings

class SheetActions(
    val import: () -> Unit,
    val select: (LibraryItem) -> Unit,
    val remove: (LibraryItem) -> Unit,
    val setSceneMode: (String, Int) -> Unit,
    val setFrameRate: (Int) -> Unit,
    val setVoice: (Boolean) -> Unit,
    val setMotion: (Boolean) -> Unit,
    val setTouch: (Boolean) -> Unit,
    val setGreetings: (Boolean) -> Unit,
    val setIdle: (Int) -> Unit,
    val setDetail: (Int) -> Unit,
    val setBreeze: (Boolean) -> Unit,
    val setBracelet: (Boolean) -> Unit,
    val setMusic: (Boolean) -> Unit,
    val setMusicVolume: (Float) -> Unit,
)

@Composable
fun LibrarySheet(
    library: LibraryState,
    settings: WallpaperSettings,
    actions: SheetActions,
    updates: UpdateState,
    onDismiss: () -> Unit,
) {
    val items = library.items.orEmpty()
    val scenes = items.filter { it.manifest.type == PackType.SCENE }
    val characters = items.filter { it.manifest.type == PackType.CHARACTER }
    val scene = scenes.chosen(settings.packs.sceneId)
    val character = characters.chosen(settings.packs.characterId)
    val coatings = characters.filter { it.manifest.group == character?.manifest?.group }.sortedBy { it.manifest.coating?.order }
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
                characters.assistants(character), character, 128.dp, 200.dp, actions,
            ) { removing = it }
            if (character != null && coatings.size > 1) CoatingChips(coatings, character, actions.select)
            if (character?.manifest?.hasBracelet == true) {
                SwitchRow("Bracelet", "Show the bracelet the assistant earns at full awakening", settings.bracelet, actions.setBracelet)
            }

            val states = scene?.manifest?.states.orEmpty().map { it.name }
            if (scene != null && states.size > 1) {
                val rules = scene.manifest.stateSwitch
                val automatic = when {
                    rules?.clock != null -> "By time of day"
                    rules?.battery != null -> "By battery"
                    else -> "Tilt to switch"
                }
                val sensed = rules?.clock == null && rules?.battery == null
                val offered = if (rules != null && (!sensed || settings.motion)) listOf(SceneMode.AUTO to automatic) else emptyList()
                SectionTitle("Scene state")
                Choices(
                    options = offered + states.mapIndexed { index, name -> index to name },
                    selected = settings.sceneMode(scene.manifest.id).coerceIn(if (offered.isEmpty()) 0 else SceneMode.AUTO, states.lastIndex),
                    onSelect = { actions.setSceneMode(scene.manifest.id, it) },
                )
            }
            SectionTitle("When idle")
            Choices(
                listOf(IdleMode.STILL to "Still", IdleMode.CALM to "Calm", IdleMode.LIVELY to "Lively"),
                settings.idle,
                actions.setIdle,
            )
            Hint(
                when (settings.idle) {
                    IdleMode.STILL -> "The picture holds still until something happens. Uses the least battery."
                    IdleMode.LIVELY -> "The assistant makes a silent random move every so often."
                    else -> "The assistant stands and breathes."
                },
            )
            SectionTitle("Interaction")
            SwitchRow("Touch reactions", "Tap the assistant, or shake the device, to get a response", settings.touch, actions.setTouch)
            SwitchRow(
                "Greetings", "React when you come back, stay a while or leave the home screen open",
                settings.greetings, actions.setGreetings,
            )
            SwitchRow("Device motion", "Sway the view and switch scenes as you tilt the device", settings.motion, actions.setMotion)
            SectionTitle("Sound")
            SwitchRow("Voice lines", "Follow the media volume, even in silent mode", settings.voice, actions.setVoice)
            val music = scene?.manifest?.music
            if (music == null) {
                Hint("This scene has no music of its own.")
            } else {
                SwitchRow("Music", "${music.name}. Stays quiet while other apps play audio", settings.music, actions.setMusic)
                if (settings.music) VolumeRow("Music volume", settings.musicVolume, actions.setMusicVolume)
            }
            SectionTitle("Battery and picture")
            Choices(
                listOf(Detail.LOWEST, Detail.LIGHT, Detail.BALANCED, Detail.FULL).map { it to Detail.nameOf(it) },
                settings.detail,
                actions.setDetail,
            )
            Hint("Sharp warms the device the most. Lowest is for older devices and leaves edges jagged.")
            Choices(listOf(30 to "30 fps", 60 to "60 fps"), settings.frameRate, actions.setFrameRate)
            Hint("60 fps uses more battery.")
            SwitchRow("Breeze", "Stir hair and clothes while the assistant stands still", settings.breeze, actions.setBreeze)
            AboutSection(updates)
        }
    }

    removing?.let { item ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("Remove ${item.fullName}?") },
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

internal fun List<LibraryItem>.chosen(id: String?) =
    firstOrNull { it.manifest.id == id } ?: firstOrNull { it.manifest.group == id } ?: firstOrNull()

private fun List<LibraryItem>.assistants(chosen: LibraryItem?) = groupBy { it.manifest.group }.values.map { coatings ->
    coatings.firstOrNull { it === chosen } ?: coatings.minBy { it.manifest.coating?.order ?: 0 }
}

private val LibraryItem.fullName: String
    get() = listOfNotNull(manifest.name, manifest.coating?.name).joinToString(" · ")

@Composable
private fun CoatingChips(coatings: List<LibraryItem>, selected: LibraryItem, onSelect: (LibraryItem) -> Unit) {
    SectionTitle("Coating")
    FlowRow(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        coatings.forEach { item ->
            FilterChip(
                selected = item === selected,
                onClick = { onSelect(item) },
                label = { Text(item.manifest.coating?.name ?: item.manifest.name) },
                modifier = Modifier.semantics { role = Role.RadioButton },
            )
        }
    }
}

@Composable
internal fun Hint(text: String) = Text(
    text = text,
    style = MaterialTheme.typography.bodyMedium,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 16.dp),
)

@Composable
internal fun SectionTitle(text: String) = Text(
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
        Text(selected.fullName, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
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
internal fun SwitchRow(title: String, detail: String, checked: Boolean, onChange: (Boolean) -> Unit) {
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
