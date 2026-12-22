package dev.grwallpaper.render

import android.opengl.Matrix
import dev.grwallpaper.packs.PackPlacement
import dev.grwallpaper.packs.PackStage

internal fun stageMatrix(stage: PackStage, placement: PackPlacement, turnDegrees: Float = 0f): FloatArray {
    val stand = rotationMatrix(stage.rotation).withTranslation(stage.position)
    val axis = normalize(placement.up.toFloatArray())
    val forward = rotate(placement.forward.toFloatArray(), axis, Math.toRadians(turnDegrees.toDouble()).toFloat()).toList()
    val offset = axesMatrix(forward, placement.up, placement.scale).withTranslation(placement.position)
    return FloatArray(16).also { Matrix.multiplyMM(it, 0, stand, 0, offset, 0) }
}

private fun FloatArray.withTranslation(position: List<Float>) = apply {
    position.forEachIndexed { index, value -> this[12 + index] = value }
    this[15] = 1f
}

private fun rotationMatrix(rotation: List<Float>): FloatArray {
    val (x, y, z, w) = rotation
    val forward = listOf(2 * (x * z + y * w), 2 * (y * z - x * w), 1 - 2 * (x * x + y * y))
    val up = listOf(2 * (x * y - z * w), 1 - 2 * (x * x + z * z), 2 * (y * z + x * w))
    return axesMatrix(forward, up, 1f)
}

private fun axesMatrix(forward: List<Float>, up: List<Float>, scale: Float): FloatArray {
    val right = listOf(
        up[1] * forward[2] - up[2] * forward[1],
        up[2] * forward[0] - up[0] * forward[2],
        up[0] * forward[1] - up[1] * forward[0],
    )
    val matrix = FloatArray(16)
    listOf(right, up, forward).forEachIndexed { column, axis ->
        axis.forEachIndexed { row, value -> matrix[column * 4 + row] = value * scale }
    }
    return matrix
}
