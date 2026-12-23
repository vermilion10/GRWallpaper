package dev.grwallpaper.render

import com.google.android.filament.TransformManager
import com.google.android.filament.gltfio.FilamentAsset
import dev.grwallpaper.packs.PackClockHand
import java.time.LocalTime

internal class ClockHands(hands: List<PackClockHand>, asset: FilamentAsset, private val transforms: TransformManager) {
    private val placed = hands.map { it to asset.getFirstEntityByName(it.node) }.filter { it.second != 0 }
    private var shown = -1

    fun update(time: LocalTime = LocalTime.now()) {
        if (placed.isEmpty() || time.toSecondOfDay() == shown) return
        shown = time.toSecondOfDay()
        placed.forEach { (hand, entity) ->
            val degrees = hand.hand.degreesAt(time.hour, time.minute, time.second)
            transforms.setTransform(transforms.getInstance(entity), turnAround(hand.center, hand.axis, degrees))
        }
    }
}

internal fun turnAround(center: List<Float>, axis: List<Float>, degrees: Float): FloatArray {
    val radians = Math.toRadians(degrees.toDouble()).toFloat()
    val unit = normalize(axis.toFloatArray())
    val matrix = FloatArray(16)
    repeat(3) { column ->
        rotate(FloatArray(3) { if (it == column) 1f else 0f }, unit, radians).copyInto(matrix, column * 4)
    }
    val origin = center.toFloatArray()
    val turned = rotate(origin, unit, radians)
    repeat(3) { matrix[12 + it] = origin[it] - turned[it] }
    matrix[15] = 1f
    return matrix
}
