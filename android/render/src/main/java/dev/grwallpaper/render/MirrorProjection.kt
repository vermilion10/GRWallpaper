package dev.grwallpaper.render

import dev.grwallpaper.packs.PackCamera
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign
import kotlin.math.sqrt
import kotlin.math.tan

internal class MirrorProjection(lens: PackCamera, aspect: Float, private val plane: FloatArray) {
    val eye: DoubleArray
    val direction: DoubleArray
    val up = DoubleArray(3) { plane[it].toDouble() }
    val projection = DoubleArray(16)
    val clippedProjection: DoubleArray
    val near = lens.near.toDouble()
    val far = lens.far.toDouble()
    val clipFromWorld: FloatArray

    init {
        eye = reflect(DoubleArray(3) { lens.position[it].toDouble() })
        val forward = normalized(DoubleArray(3) { lens.forward[it].toDouble() })
        val climb = dot(forward, up)
        direction = normalized(DoubleArray(3) { forward[it] - climb * up[it] })

        val halfHeight = Math.toRadians(lens.fov / 2.0)
        val pitch = asin(climb.coerceIn(-1.0, 1.0))
        val halfWidth = min(atan(tan(halfHeight) * aspect) + SWAY_MARGIN, WIDEST)
        val right = near * tan(halfWidth)
        val bottom = near * tan(max(-pitch - halfHeight - SWAY_MARGIN, LOWEST))
        val top = near * tan(max(min(-pitch + halfHeight + SWAY_MARGIN, WIDEST), LOWEST + SWAY_MARGIN))
        projection[0] = near / right
        projection[5] = 2 * near / (top - bottom)
        projection[9] = (top + bottom) / (top - bottom)
        projection[10] = -(far + near) / (far - near)
        projection[11] = -1.0
        projection[14] = -2 * far * near / (far - near)

        val side = normalized(cross(direction, up))
        val height = cross(side, direction)
        clippedProjection = clipBelowPlane(side, height)

        val view = DoubleArray(16)
        for (i in 0..2) {
            view[i * 4] = side[i]
            view[i * 4 + 1] = height[i]
            view[i * 4 + 2] = -direction[i]
        }
        view[12] = -dot(side, eye)
        view[13] = -dot(height, eye)
        view[14] = dot(direction, eye)
        view[15] = 1.0
        val transform = multiplyMatrices(multiplyMatrices(projection, view), reflection())
        clipFromWorld = FloatArray(16) { transform[it].toFloat() }
    }

    private fun reflect(point: DoubleArray): DoubleArray {
        val distance = dot(point, up) + plane[3]
        return DoubleArray(3) { point[it] - 2 * distance * up[it] }
    }

    private fun reflection() = DoubleArray(16) {
        val row = it % 4
        val column = it / 4
        val identity = if (row == column) 1.0 else 0.0
        if (row == 3) identity else identity - 2 * up[row] * plane[column]
    }

    private fun clipBelowPlane(side: DoubleArray, height: DoubleArray): DoubleArray {
        val clip = doubleArrayOf(dot(up, side), dot(up, height), -dot(up, direction), dot(up, eye) + plane[3])
        val corner = doubleArrayOf(
            (sign(clip[0]) + projection[8]) / projection[0],
            (sign(clip[1]) + projection[9]) / projection[5],
            -1.0,
            (1 + projection[10]) / projection[14],
        )
        val scale = 2 / clip.indices.sumOf { clip[it] * corner[it] }
        return projection.copyOf().also {
            it[2] = clip[0] * scale
            it[6] = clip[1] * scale
            it[10] = clip[2] * scale + 1
            it[14] = clip[3] * scale
        }
    }

    private companion object {
        const val SWAY_MARGIN = 0.21
        const val WIDEST = 1.3
        const val LOWEST = -0.05
    }
}

private fun dot(a: DoubleArray, b: DoubleArray) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]

private fun cross(a: DoubleArray, b: DoubleArray) = doubleArrayOf(
    a[1] * b[2] - a[2] * b[1],
    a[2] * b[0] - a[0] * b[2],
    a[0] * b[1] - a[1] * b[0],
)

private fun normalized(value: DoubleArray): DoubleArray {
    val length = max(sqrt(dot(value, value)), 1e-9)
    return DoubleArray(3) { value[it] / length }
}

private fun multiplyMatrices(a: DoubleArray, b: DoubleArray) = DoubleArray(16) {
    (0..3).sumOf { k -> a[k * 4 + it % 4] * b[it / 4 * 4 + k] }
}
