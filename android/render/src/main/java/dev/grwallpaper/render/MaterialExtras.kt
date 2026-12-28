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
private val noDepthView = floatArrayOf(0f, 0f, 0f, 1f)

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
    private val scrolls = source.child("scroll")
    private val water = source.child("water")

    val shader = source.primitive("shader")?.contentOrNull.orEmpty()
    private val transforms =
        source.child(if ("transforms" !in source && shader == "XEffect/Effect") "textureTransforms" else "transforms")
    val keywords = source.list("keywords").mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.toSet()
    val encodedTextures = source.list("encodedTextures").mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.toSet()
    val lightmapped = source.primitive("lightmapped")?.booleanOrNull ?: false
    val secondLightmapTransform =
        source.list("secondLightmapTransform").floats().takeIf { it.size == 4 } ?: identityTransform
    val windLimits = source.list("windLimits").floats().takeIf { it.size == 2 }
    val ramp = source.primitive("ramp")?.contentOrNull
    val rimmed = source.primitive("rimmed")?.booleanOrNull ?: false
    val snowy = source.primitive("snow")?.booleanOrNull ?: false
    val hasEmissionPicture = source.primitive("emissionPicture")?.booleanOrNull ?: false
    val reflection = source.primitive("reflection")?.contentOrNull?.toIntOrNull()
    val layerMask = source.list("layerMask").floats().takeIf { it.size == 4 }?.toFloatArray() ?: floatArrayOf(1f, 0f, 1f, 0f)
    val layers = source.primitive("layers")?.contentOrNull?.toIntOrNull() ?: 0
    val isProp = source.primitive("prop")?.booleanOrNull ?: false
    val facing = source.primitive("facing")?.contentOrNull
    val overlay = source.primitive("overlay")?.contentOrNull
    private val renderQueue = source.primitive("renderQueue")?.contentOrNull?.toIntOrNull() ?: 0
    val drawOrder = (renderQueue - FIRST_QUEUE).takeIf { it >= 0 && float("_ZWrite") > 0.5f && "_ALPHABLEND_ON" in keywords }
    val showsOnlyInside = float("_Cull", 2f) == 1f
    val cutout = source.primitive("cutout")?.contentOrNull?.toFloatOrNull()
    val channelsInColor = source.primitive("channelsInColor")?.booleanOrNull ?: false
    val hasInnerLayer = source.primitive("innerLayer")?.booleanOrNull ?: false
    val innerLayerTransform =
        source.child("textureTransforms").list("_ADDParallaxTex").floats().takeIf { it.size == 4 }?.toFloatArray()
            ?: identityTransform.toFloatArray()
    val isDetailedCharacter = overlay != null || keywords.any { it in DETAIL_KEYWORDS }
    val fadesAtEdges = "_USE_UV_INTENSITY_MASK" in keywords && float("_UVIntensityMaskApplyDissolve") > 0f
    val fadeWeights = vector("_UVIntensityMaskApplyDissolveParam", FloatArray(4))
    val fadeShape = floatArrayOf(
        float("_UVIntensityMaskStepMiddle", 0.5f),
        float("_UVIntensityMaskStepSoft", 0.5f).coerceAtLeast(1e-4f),
        float("_UVIntensityMaskLinear"),
        float("_UVIntensityMaskApplyDissolveInvert"),
    )
    val fadeMix =
        if (float("_UVIntensityMaskApplyDissolveUseLerp") > 0f) float("_UVIntensityMaskApplyDissolveLerpValue", 0.5f) else null
    val waterPlane = water.list("plane").floats().takeIf { it.size == 4 }?.toFloatArray()
    val floorPlane = source.list("mirrorPlane").floats().takeIf { it.size == 4 }?.toFloatArray()
    val waterDepthView = water.list("depthView").floats().takeIf { it.size == 4 }?.toFloatArray() ?: noDepthView
    val waterMirrors = water.primitive("mirror")?.booleanOrNull ?: false
    val isSolidEffect = shader == "XEffect/Effect" && float("_SrcBlend") == 1f && float("_DstBlend", 1f) == 0f &&
        float("_ZWrite") == 1f && float("_ColorMask", 15f) != 15f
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

    fun alpha(name: String, blend: Float, default: Float = 1f): Float {
        val values = states.list(name)
        if (values.size == 2) return lerp(values[0].floats()[3], values[1].floats()[3], blend)
        return colors.list(name).floats().getOrElse(3) { default }
    }

    fun vector(name: String, default: FloatArray, blend: Float = 0f): FloatArray {
        val values = states.list(name)
        if (values.size == 2) {
            val from = values[0].floats()
            val to = values[1].floats()
            return FloatArray(from.size) { lerp(from[it], to[it], blend) }
        }
        val value = colors.list(name).floats()
        return if (value.size < default.size) default else value.toFloatArray()
    }

    fun transform(texture: String): FloatArray =
        transforms.list(texture).floats().takeIf { it.size == 4 }?.toFloatArray() ?: identityTransform.toFloatArray()

    fun scroll(texture: String): List<Float>? = scrolls.list(texture).floats().takeIf { it.size == 2 }

    companion object {
        private const val FIRST_QUEUE = 2000
        private val DETAIL_KEYWORDS = setOf(
            "_PBR",
            "_SKIN_VERTEX_COLOR",
            "_MUTLI_CHANEL_SKIN",
            "_MUTLI_CHANEL_SHADOW_COLOR",
            "_MASK_UV2",
            "_ALBEDO_DETAIL",
            "_SHADOW_OBJECT_SPACE_NORMAL_MAP",
            "_USE_EMISSION_FLOWING",
        )

        fun parse(text: String?) = MaterialExtras(parseObject(text))
    }
}

internal fun srgbToLinear(value: Float): Float =
    if (value <= 0.04045f) value / 12.92f else ((value + 0.055f) / 1.055f).pow(2.4f)

internal fun List<Float>.linear(intensity: Float = 1f): FloatArray =
    FloatArray(3) { srgbToLinear(this[it]) * intensity }
