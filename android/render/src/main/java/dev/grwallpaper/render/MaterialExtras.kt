package dev.grwallpaper.render

import kotlin.math.pow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.floatOrNull

private val emptyObject = JsonObject(emptyMap())
private val identityTransform = listOf(1f, 1f, 0f, 0f)

private fun parseObject(text: String?): JsonObject =
    if (text.isNullOrBlank()) emptyObject else Json.parseToJsonElement(text) as? JsonObject ?: emptyObject

private fun JsonObject.child(name: String) = this[name] as? JsonObject ?: emptyObject

private fun JsonObject.list(name: String) = this[name] as? JsonArray ?: JsonArray(emptyList())

private fun JsonObject.primitive(name: String) = this[name] as? JsonPrimitive

private fun JsonElement.number() = (this as? JsonPrimitive)?.floatOrNull ?: 0f

private fun JsonElement.floats() = (this as? JsonArray)?.map { it.number() }.orEmpty()

internal class MaterialExtras private constructor(source: JsonObject) {
    private val params = source.child("params")
    private val floats = JsonObject(source.child("floats") + params)
    private val colors = JsonObject(source.child("colors") + params)
    private val states = source.child("states")

    val shader = source.primitive("shader")?.contentOrNull.orEmpty()
    val keywords = source.list("keywords").mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.toSet()
    val lightmapped = source.primitive("lightmapped")?.booleanOrNull ?: false
    val secondLightmapTransform =
        source.list("secondLightmapTransform").floats().takeIf { it.size == 4 } ?: identityTransform
    val windLimits = source.list("windLimits").floats().takeIf { it.size == 2 }
    val ramp = source.primitive("ramp")?.contentOrNull
    val changesWithState = states.isNotEmpty()

    fun hasState(name: String) = name in states

    fun float(name: String, default: Float = 0f, blend: Float = 0f): Float {
        val values = states.list(name)
        if (values.size == 2) return lerp(values[0].number(), values[1].number(), blend)
        return floats.primitive(name)?.floatOrNull ?: default
    }

    fun linearColor(name: String, default: FloatArray, blend: Float = 0f): FloatArray {
        val values = states.list(name)
        if (values.size == 2) {
            val from = values[0].floats().linear()
            val to = values[1].floats().linear()
            return FloatArray(3) { lerp(from[it], to[it], blend) }
        }
        val color = colors.list(name).floats()
        return if (color.size < 3) default else color.linear()
    }

    fun alpha(name: String, blend: Float): Float {
        val values = states.list(name)
        return lerp(values[0].floats()[3], values[1].floats()[3], blend)
    }

    fun vector(name: String, default: FloatArray): FloatArray {
        val value = colors.list(name).floats()
        return if (value.size < 3) default else value.toFloatArray()
    }

    companion object {
        fun parse(text: String?) = MaterialExtras(parseObject(text))
    }
}

internal fun srgbToLinear(value: Float): Float =
    if (value <= 0.04045f) value / 12.92f else ((value + 0.055f) / 1.055f).pow(2.4f)

internal fun List<Float>.linear(intensity: Float = 1f): FloatArray =
    FloatArray(3) { srgbToLinear(this[it]) * intensity }
