package dev.grwallpaper.render

import com.google.android.filament.MaterialInstance
import kotlin.math.max

internal interface SurfaceMaterial {
    fun apply(look: SceneLook) = Unit

    fun project(camera: StageCamera) = Unit

    fun animate(seconds: Float) = Unit
}

internal class SceneSurface(
    private val instance: MaterialInstance,
    private val extras: MaterialExtras,
) : SurfaceMaterial {
    private val reflectionStrength = extras.float("_CubemapIntensity", 1f)
    private var windPhase = 0f
    private var windFrequency = 0f
    private var windStrength = 0f
    private var configured = false

    override fun apply(look: SceneLook) {
        instance.setParameter("sceneState", look.blend)
        instance.setVector("lightDirection", look.lightDirection)
        instance.setVector("lightColor", look.lightColor)
        instance.setVector("ambient", look.ambient, look.ambientBlend)
        instance.setVector("dynamicAmbient", look.dynamicAmbient)
        instance.setVector("shadowColor", look.shadowColor, look.shadowStrength)
        instance.setFog(look)
        val reflection = extras.linearColor("_CubemapColor", ONE, look.blend)
        instance.setVector(
            "reflectionTint",
            FloatArray(3) { reflection[it] * look.reflection[it] * reflectionStrength },
        )
        if (!configured || extras.changesWithState) applySurface(look.blend)
        configured = true
    }

    override fun animate(seconds: Float) {
        val limits = extras.windLimits ?: return
        windPhase = (windPhase + windFrequency * seconds) % FULL_TURN
        instance.setParameter("wind", windStrength, windPhase, extras.float("_Wind_DistortScalar"), limits[0])
    }

    private fun applySurface(blend: Float) {
        if (extras.hasState("_Color")) {
            instance.setVector("tint", extras.linearColor("_Color", ONE, blend), extras.alpha("_Color", blend))
        }
        val emission = extras.linearColor("_EmissionColor", ZERO, blend)
        val emissionStrength = extras.float("_EmissionIntensity", 0f, blend)
        instance.setVector(
            "emission",
            FloatArray(3) { emission[it] * emissionStrength },
            extras.float("_EmissionBloomFactor", 0f, blend),
        )
        val specular = extras.linearColor("_SpecularColor", ONE)
        val specularStrength = extras.float("_SpecularIntensity", 1f, blend)
        instance.setVector("specularTint", FloatArray(3) { specular[it] * specularStrength })
        windFrequency = extras.float("_Wind_WindFrequency", 0f, blend)
        windStrength = extras.float("_Wind_BlendScalar", 0f, blend)
    }

    private companion object {
        const val FULL_TURN = 6.2831855f
    }
}

internal class SkySurface(private val instance: MaterialInstance) : SurfaceMaterial {
    override fun apply(look: SceneLook) {
        instance.setParameter("sceneState", look.blend)
        instance.setVector("skyColor", look.skyColor, look.skyBloom)
        instance.setVector("skyFogColor", look.skyFogColor, look.skyFogIntensity)
        instance.setVector("gradientColor", look.gradientColor, look.gradientBlend)
        instance.setVector("topColor", look.topColor, look.topBlend)
        instance.setParameter("gradientCurve", look.gradientBrightness, max(look.gradientContrast, 0.01f))
    }
}

internal class OutlineSurface(private val instance: MaterialInstance, private val width: Float) : SurfaceMaterial {
    override fun project(camera: StageCamera) {
        instance.setStage(camera)
        instance.setParameter("outlineWidth", width * camera.outlineScale)
    }
}

internal class ToonSurface(private val instance: MaterialInstance, extras: MaterialExtras) : SurfaceMaterial {
    private val names = listOf("litColor", "firstShadowColor", "secondShadowColor")
    private val shades = listOf("_NoShadowColor", "_FirstShadowColor", "_SecondShadowColor")
        .map { extras.linearColor(it, ONE) }
    private val isSkin = extras.float("IF_GI_SKIN") > 0.1f

    override fun apply(look: SceneLook) {
        val global = if (isSkin) look.skinShades else look.shades
        names.forEachIndexed { index, name -> instance.setVector(name, multiply(shades[index], global[index])) }
        instance.setVector("characterLight", look.characterLight)
        instance.setVector("lightDirection", look.characterDirection)
    }

    override fun project(camera: StageCamera) = instance.setStage(camera)
}

private fun MaterialInstance.setStage(camera: StageCamera) {
    setParameter("clipFromStage", MaterialInstance.FloatElement.MAT4, camera.clipFromWorld, 0, 1)
    setVector("stageEye", camera.eye, camera.near)
}

internal fun MaterialInstance.setFog(look: SceneLook) {
    setVector("distanceFogColor", look.distanceFogColor, look.distanceFogIntensity)
    setParameter("distanceFogRange", look.distanceFogStart, look.distanceFogScale)
    setVector("heightFogColor", look.heightFogColor, look.heightFogIntensity)
    setParameter("heightFogRange", look.heightFogStart, look.heightFogScale, look.heightFogImpact)
}

internal val ONE = floatArrayOf(1f, 1f, 1f)
internal val ZERO = floatArrayOf(0f, 0f, 0f)

internal fun MaterialInstance.setVector(name: String, value: FloatArray) =
    setParameter(name, value[0], value[1], value[2])

internal fun MaterialInstance.setVector(name: String, value: FloatArray, last: Float) =
    setParameter(name, value[0], value[1], value[2], last)
