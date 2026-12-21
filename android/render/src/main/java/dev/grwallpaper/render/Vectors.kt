package dev.grwallpaper.render

import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

internal fun cross(a: FloatArray, b: FloatArray) = floatArrayOf(
    a[1] * b[2] - a[2] * b[1],
    a[2] * b[0] - a[0] * b[2],
    a[0] * b[1] - a[1] * b[0],
)

internal fun rotate(vector: FloatArray, axis: FloatArray, radians: Float): FloatArray {
    val c = cos(radians)
    val s = sin(radians)
    val perpendicular = cross(axis, vector)
    val along = axis[0] * vector[0] + axis[1] * vector[1] + axis[2] * vector[2]
    return FloatArray(3) { vector[it] * c + perpendicular[it] * s + axis[it] * along * (1 - c) }
}

internal fun normalize(vector: FloatArray): FloatArray {
    val length = sqrt(vector[0] * vector[0] + vector[1] * vector[1] + vector[2] * vector[2])
    return if (length == 0f) vector else FloatArray(3) { vector[it] / length }
}

internal fun multiply(a: FloatArray, b: FloatArray) = FloatArray(3) { a[it] * b[it] }

internal fun lerp(from: Float, to: Float, amount: Float) = from + (to - from) * amount
