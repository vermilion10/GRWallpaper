package dev.grwallpaper.render

import dev.grwallpaper.packs.PackColorRange
import dev.grwallpaper.packs.PackRange
import kotlin.math.min

internal class Curve(range: PackRange) {
    private val low = range[0].toFloatArray()
    private val high = range[1].toFloatArray()

    val longest: Float get() = high.max()

    fun at(time: Float, mix: Float): Float {
        val from = sample(low, time, 1, 0)
        return from + (sample(high, time, 1, 0) - from) * mix
    }
}

internal class ColorCurve(range: PackColorRange) {
    private val low = range[0].flatten().toFloatArray()
    private val high = range[1].flatten().toFloatArray()

    fun at(time: Float, mix: Float, channel: Int): Float {
        val from = sample(low, time, 4, channel)
        return from + (sample(high, time, 4, channel) - from) * mix
    }
}

private fun sample(values: FloatArray, time: Float, stride: Int, offset: Int): Float {
    val count = values.size / stride
    if (count == 1) return values[offset]
    val place = time.coerceIn(0f, 1f) * (count - 1)
    val index = min(place.toInt(), count - 2)
    val from = values[index * stride + offset]
    return from + (values[(index + 1) * stride + offset] - from) * (place - index)
}
