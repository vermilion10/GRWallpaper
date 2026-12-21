package dev.grwallpaper.render

import dev.grwallpaper.packs.PackColor
import kotlin.math.pow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.floatOrNull

private val emptyObject = JsonObject(emptyMap())

private fun parseObject(text: String?): JsonObject =
    if (text.isNullOrBlank()) emptyObject else Json.parseToJsonElement(text) as? JsonObject ?: emptyObject

private fun JsonObject.child(name: String) = this[name] as? JsonObject ?: emptyObject

private fun JsonObject.list(name: String) = this[name] as? JsonArray ?: JsonArray(emptyList())

private fun JsonObject.primitive(name: String) = this[name] as? JsonPrimitive

private fun JsonArray.floats() = map { (it as JsonPrimitive).floatOrNull ?: 0f }

internal class MaterialExtras private constructor(source: JsonObject) {
    private val floats = source.child("floats")
    private val colors = source.child("colors")

    val shader = source.primitive("shader")?.contentOrNull.orEmpty()
    val keywords = source.list("keywords").mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.toSet()
    val lightmapped = source.primitive("lightmapped")?.booleanOrNull ?: false
    val secondLightmapTransform = source.list("secondLightmapTransform").floats().takeIf { it.size == 4 } ?: listOf(1f, 1f, 0f, 0f)
    val ramp = source.primitive("ramp")?.contentOrNull

    fun float(name: String, default: Float) = floats.primitive(name)?.floatOrNull ?: default

    fun linearColor(name: String, default: FloatArray): FloatArray {
        val color = colors.list(name).floats()
        return if (color.size < 3) default else FloatArray(3) { srgbToLinear(color[it]) }
    }

    companion object {
        fun parse(text: String?) = MaterialExtras(parseObject(text))
    }
}

internal fun srgbToLinear(value: Float): Float =
    if (value <= 0.04045f) value / 12.92f else ((value + 0.055f) / 1.055f).pow(2.4f)

internal fun PackColor.linear(intensity: Float = 1f): FloatArray =
    floatArrayOf(srgbToLinear(r) * intensity, srgbToLinear(g) * intensity, srgbToLinear(b) * intensity)
