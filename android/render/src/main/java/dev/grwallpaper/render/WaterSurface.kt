package dev.grwallpaper.render

import com.google.android.filament.MaterialInstance
import com.google.android.filament.Texture
import com.google.android.filament.TextureSampler

internal class WaterSurface(
    private val instance: MaterialInstance,
    private val extras: MaterialExtras,
) : MirroringSurface {
    val materialName: String get() = instance.name

    private val broadSpeed = extras.vector("_BumpSpeed1", NO_SPEED)
    private val fineSpeed = extras.vector("_BumpSpeed2", NO_SPEED)
    private val broadOffset = FloatArray(4)
    private val fineOffset = FloatArray(4)

    private var blend = 0f

    override val mirrorPlane: FloatArray? = extras.waterPlane?.takeIf { extras.waterMirrors }

    init {
        instance.setVector4("broadTransform", extras.transform("_BumpMap1"))
        instance.setVector4("fineTransform", extras.transform("_BumpMap2"))
        val ripples = extras.vector("_BumpIntensity", floatArrayOf(1f, 1f, 0f, 1f))
        instance.setParameter("rippleStrength", ripples[0], ripples[1], ripples[3])
        instance.setVector4("depthView", extras.waterDepthView)
        animate(0f)
    }

    override fun showMirror(map: Texture, sampler: TextureSampler, mirrorFromWorld: FloatArray) {
        instance.setParameter("mirrorMap", map, sampler)
        instance.setParameter("mirrorFromWorld", MaterialInstance.FloatElement.MAT4, mirrorFromWorld, 0, 1)
        instance.setParameter(
            "mirror",
            extras.float("_Mirror_Reflection", 0f, blend),
            extras.float("_Mirror_NormalDistortionStrength", 0f, blend),
        )
    }

    override fun hideMirror(placeholder: Texture, sampler: TextureSampler) {
        instance.setParameter("mirrorMap", placeholder, sampler)
        instance.setParameter("mirror", 0f, 0f)
    }

    override fun apply(look: SceneLook) {
        instance.setFog(look)
        blend = look.blend
        instance.setVector("shallowColor", extras.linearColor("_Color", ONE, blend))
        instance.setVector("deepColor", extras.linearColor("_DepthColor", ONE, blend))
        instance.setVector("grazingColor", extras.linearColor("_FresnelColor", ZERO, blend))
        instance.setVector("foamColor", extras.linearColor("_FoamColor", ONE, blend))
        instance.setParameter(
            "foam",
            extras.float("_FoamWidth", 0f, blend),
            extras.float("_FoamTransition", 0f, blend),
            extras.float("_FoamTranslucent", 0f, blend),
            extras.float("_FoamRange", 0f, blend),
        )
        val highlight = extras.linearColor("_SpecularColor", ONE, blend)
        val strength = extras.float("_SpecularIntensity", 0f, blend)
        instance.setVector("highlightColor", FloatArray(3) { highlight[it] * strength })
        val light = extras.vector("_WaterLightDir", floatArrayOf(0f, 1f, 0f), blend)
        instance.setVector("lightDirection", normalize(floatArrayOf(-light[0], light[1], light[2])))
        instance.setParameter("fresnel", extras.float("_BaseReflectFraction"), extras.float("_FresnelBase", 0f, blend))
        val shallow = extras.float("_ShallowWaterHeight")
        val span = extras.float("_DeepWaterHeight", 1f) - shallow
        instance.setParameter(
            "depthCurve",
            shallow,
            if (span == 0f) 0f else 1f / span,
            extras.float("_DepthColorPower", 1f),
            extras.float("_TranslucentStrength", 1f),
        )
        instance.setParameter("edgeRange", extras.float("_EdgeRange", 0.1f, blend).coerceAtLeast(MIN_EDGE))
        instance.setParameter("roughness", extras.float("_Roughness", 0.2f))
    }

    override fun animate(seconds: Float) {
        advance("broadOffset", broadOffset, broadSpeed, seconds)
        advance("fineOffset", fineOffset, fineSpeed, seconds)
    }

    private fun advance(name: String, offset: FloatArray, speed: FloatArray, seconds: Float) {
        for (i in offset.indices) offset[i] = (offset[i] + speed[i] * seconds * TIME_SCALE) % 1f
        instance.setVector4(name, offset)
    }

    private companion object {
        const val TIME_SCALE = 0.05f
        const val MIN_EDGE = 0.001f
        val NO_SPEED = FloatArray(4)
    }
}
