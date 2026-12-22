package dev.grwallpaper.app

import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import dev.grwallpaper.packs.CharacterPosition
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun AdjustGestures(name: String, position: CharacterPosition, onChange: (CharacterPosition) -> Unit, modifier: Modifier) {
    val current by rememberUpdatedState(position)
    val change by rememberUpdatedState(onChange)
    Box(
        modifier
            .semantics {
                contentDescription = "$name on the wallpaper"
                customActions = MOVES.map { (label, x, y) ->
                    CustomAccessibilityAction(label) {
                        change(current.moved(x, y))
                        true
                    }
                }
            }
            .pointerInput(Unit) {
                detectTransformGestures { centroid, pan, zoom, _ ->
                    val moved = current.moved(2f * pan.x / size.width, -2f * pan.y / size.height)
                    change(moved.zoomed(zoom, 2f * centroid.x / size.width - 1f, 1f - 2f * centroid.y / size.height))
                }
            },
    )
}

@Composable
fun AdjustPanel(
    name: String,
    position: CharacterPosition,
    onChange: (CharacterPosition) -> Unit,
    onDone: () -> Unit,
    modifier: Modifier,
) {
    Surface(modifier, shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(start = 24.dp, end = 24.dp, top = 20.dp, bottom = 12.dp)) {
            Text(name, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            Text(
                text = "Drag to move, pinch to resize. Portrait and landscape are saved separately.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp, bottom = 12.dp),
            )
            AdjustSlider(
                label = "Size",
                display = "${(position.scale * 100).roundToInt()}%",
                value = position.scale,
                range = CharacterPosition.MIN_SCALE..CharacterPosition.MAX_SCALE,
                onChange = { onChange(position.resized(it.snapped(1f, 0.04f))) },
            )
            AdjustSlider(
                label = "Turn",
                display = "${position.turn.roundToInt()}°",
                value = position.turn,
                range = -CharacterPosition.MAX_TURN..CharacterPosition.MAX_TURN,
                onChange = { onChange(position.turned(it.snapped(0f, 5f))) },
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(
                    onClick = { onChange(CharacterPosition()) },
                    enabled = position != CharacterPosition(),
                ) { Text("Reset") }
                Button(onClick = onDone) { Text("Done") }
            }
        }
    }
}

@Composable
private fun AdjustSlider(
    label: String,
    display: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
) {
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyLarge)
        Text(display, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Slider(
        value = value,
        onValueChange = onChange,
        valueRange = range,
        modifier = Modifier.semantics {
            contentDescription = label
            stateDescription = display
        },
    )
}

private fun Float.snapped(target: Float, distance: Float) = if (abs(this - target) < distance) target else this

private val MOVES = listOf(
    Triple("Move left", -0.1f, 0f),
    Triple("Move right", 0.1f, 0f),
    Triple("Move up", 0f, 0.1f),
    Triple("Move down", 0f, -0.1f),
)
