package dev.grwallpaper.render

import com.google.android.filament.MaterialInstance
import com.google.android.filament.gltfio.MaterialProvider.MaterialKey
import kotlin.math.max

internal class EffectSurface(
    private val instance: MaterialInstance,
    private val extras: MaterialExtras,
    key: MaterialKey,
    private val staged: Boolean,
) : SurfaceMaterial {
    private val hasFlow = key.hasNormalTexture && "_FLOWMAP" in extras.keywords
    private val hasSecond = key.hasEmissiveTexture && "_SECOND_TEX" in extras.keywords
    private val hasMask = key.hasMetallicRoughnessTexture && "_MASKUV0" in extras.keywords
    private val hasDissolve = key.hasOcclusionTexture && "_DISSOLUTION" in extras.keywords
    private val dissolvesByVertex = hasDissolve && "_VERTEX_ALPHA_OFF" !in extras.keywords
    private val foggy = !staged && "_ADDITIVE_ON" !in extras.keywords
    private val scrolls = SCROLLED.mapNotNull { (texture, parameter) ->
        extras.scroll(texture)?.takeIf { (x, y) -> x != 0f || y != 0f }
            ?.let { Scroll(parameter, extras.transform(texture), it) }
    }
    private var seconds = 0f

    val materialName: String get() = instance.name
    var visible = true
        private set

    private var flowSpeed = FloatArray(4)
    private var flowOffset = FloatArray(4)

    init {
        SCROLLED.forEach { (texture, parameter) -> instance.setVector4(parameter, extras.transform(texture)) }
        instance.setVector4("flowTransform", extras.transform("_FlowTex"))
        instance.setVector4("flowOffset", flowOffset)
        ROTATIONS.forEach { (source, parameter) -> instance.setVector4(parameter, extras.vector(source, NO_ROTATION)) }
        instance.setVector("mainRemap", extras.vector("_MainTexRemap", floatArrayOf(1f, 1f, 0f)))
        instance.setVector4("alphaSelector", extras.vector("_MainTexAlphaSelectorParams", floatArrayOf(0f, 0f, 0f, 1f)))
        instance.setParameter(
            "flowTargets",
            extras.float("IF_MainTexFlowMap"),
            extras.float("IF_MaskFlowMapKeyword"),
            extras.float("IF_DissolutionFlowMap"),
        )
        val onScreen = staged && extras.isSolidEffect && "_MAINTEX_SCREEN_UV" in extras.keywords
        instance.setParameter("screenScale", SCREEN_HEIGHT / (SCREEN_WIDTH * SCREEN_WIDTH), 1f / SCREEN_HEIGHT, if (onScreen) 1f else 0f)
        instance.setParameter("glowLimit", GLOW_LIMIT)
        instance.setVector4("fadeWeights", extras.fadeWeights)
        instance.setVector4("fadeShape", extras.fadeShape)
        instance.setParameter(
            "fadeUse",
            if (!extras.fadesAtEdges) 0f else if (extras.fadeMix == null) 1f else 2f,
            extras.fadeMix ?: 0f,
        )
        instance.setParameter("encoded", encoded("_FlowTex"), encoded("_MaskTex"), encoded("_DissolutionTex"))
        instance.setVector4("flowWeights", extras.vector("_FlowIntensityToMultiMap", floatArrayOf(1f, 1f, 1f, 1f)))
        instance.setParameter(
            "vertexColorUse",
            if ("_VERTEX_RGB_OFF" in extras.keywords) 0f else 1f,
            if (dissolvesByVertex || "_VERTEX_ALPHA_OFF" in extras.keywords) 0f else 1f,
        )
    }

    fun glowFully() = instance.setParameter("glowLimit", FULL_GLOW)

    override fun project(camera: StageCamera) {
        if (staged) instance.setStage(camera)
    }

    private fun applyRim(blend: Float) {
        instance.setVector("rimColor", extras.linearColor("_RimColor", ONE, blend), extras.alpha("_RimColor", blend, 1f))
        instance.setParameter(
            "rimShape",
            extras.float("_RimRange", 1f, blend),
            extras.float("_RimUseAdvance"),
            (1f - extras.float("_RimSharpness")).coerceIn(0f, 1f),
            extras.float("_RimInverse"),
        )
        instance.setParameter(
            "rimFade",
            if ("_RIM_LERP_WITH_ALPHA" in extras.keywords) 1f else 0f,
            if ("_RIM_MASK" in extras.keywords) 1f else 0f,
        )
    }

    private fun encoded(texture: String) = if (texture in extras.encodedTextures) 1f else 0f

    override fun apply(look: SceneLook) {
        val blend = look.blend
        visible = extras.alpha("_MainTexColor", blend, 1f) * extras.alpha("_TintColor", blend, 1f) > 0f || hasSecond || extras.rimmed
        if (extras.rimmed) applyRim(blend)
        instance.setParameter(
            "features",
            if (hasFlow) max(extras.float("_FlowIntensity", 0f, blend), 1e-5f) else 0f,
            if (hasSecond) 1f else 0f,
            if (hasMask) 1f else 0f,
            if (hasDissolve) 1f else 0f,
        )
        COLORS.forEach { (source, parameter) ->
            instance.setVector(parameter, extras.linearColor(source, ONE, blend), extras.alpha(source, blend, 1f))
        }
        val softness = max(extras.float("_DissolutionSoftness"), 1e-4f)
        instance.setParameter(
            "dissolveSettings",
            softness,
            extras.float("_DissolutionThreshold", 0.5f, blend),
            if (dissolvesByVertex) 1f else 0f,
        )
        instance.setVector("distanceFogColor", look.distanceFogColor, if (foggy) look.distanceFogIntensity else 0f)
        instance.setParameter("distanceFogRange", look.distanceFogStart, look.distanceFogScale)
        val brightness = extras.float("_EffectBrightness", 1f, blend)
        instance.setParameter(
            "brightness",
            brightness * extras.float("_EffectBrightnessR", 1f),
            brightness * extras.float("_EffectBrightnessG", 1f),
            brightness * extras.float("_EffectBrightnessB", 1f),
        )
        flowSpeed = extras.vector("_FlowSpeed", FloatArray(4), blend)
    }

    override fun animate(seconds: Float) {
        this.seconds = (this.seconds + seconds) % TIME_WRAP
        if (hasFlow) {
            repeat(4) { flowOffset[it] = (flowOffset[it] + flowSpeed[it] * seconds) % 1f }
            instance.setVector4("flowOffset", flowOffset)
        }
        scrolls.forEach { scroll ->
            val (scaleX, scaleY, offsetX, offsetY) = scroll.transform
            instance.setParameter(
                scroll.parameter,
                scaleX,
                scaleY,
                (offsetX + scroll.speed[0] * this.seconds) % 1f,
                (offsetY + scroll.speed[1] * this.seconds) % 1f,
            )
        }
    }

    private class Scroll(val parameter: String, val transform: FloatArray, val speed: List<Float>)

    private companion object {
        const val TIME_WRAP = 1000f
        const val GLOW_LIMIT = 1.5f
        const val FULL_GLOW = 500f
        const val SCREEN_WIDTH = 2560f
        const val SCREEN_HEIGHT = 1600f
        val NO_ROTATION = floatArrayOf(1f, 0f, 0f, 1f)
        val SCROLLED = listOf(
            "_MainTex" to "mainTransform",
            "_SecondTex" to "secondTransform",
            "_MaskTex" to "maskTransform",
            "_DissolutionTex" to "dissolveTransform",
        )
        val ROTATIONS = listOf(
            "_MainRotationParams" to "mainRotation",
            "_SecondRotationParams" to "secondRotation",
            "_MaskRotationParams" to "maskRotation",
            "_DissolutionRotationParams" to "dissolveRotation",
        )
        val COLORS = listOf(
            "_MainTexColor" to "mainColor",
            "_SecondColor" to "secondColor",
            "_TintColor" to "tintColor",
            "_DissolutionColor" to "dissolveColor",
        )
    }
}

internal fun MaterialInstance.setVector4(name: String, value: FloatArray) =
    setParameter(name, value[0], value[1], value[2], value[3])
