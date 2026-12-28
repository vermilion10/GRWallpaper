package dev.grwallpaper.render

import com.google.android.filament.MaterialInstance
import com.google.android.filament.Texture
import com.google.android.filament.TextureSampler
import dev.grwallpaper.packs.PackLight
import kotlin.math.max

internal interface SurfaceMaterial {
    fun apply(look: SceneLook) = Unit

    fun project(camera: StageCamera) = Unit

    fun animate(seconds: Float) = Unit
}

internal interface MirroringSurface : SurfaceMaterial {
    val mirrorPlane: FloatArray?

    fun showMirror(map: Texture, sampler: TextureSampler, mirrorFromWorld: FloatArray)

    fun hideMirror(placeholder: Texture, sampler: TextureSampler)
}

internal class SceneSurface(
    private val instance: MaterialInstance,
    private val extras: MaterialExtras,
) : MirroringSurface {
    override val mirrorPlane = extras.floorPlane
    private val foggy = "XFOG_DISABLED" !in extras.keywords
    private val isCutout = "_ALPHATEST_ON" in extras.keywords
    private val emissionFlow = extras.transform("_EmissionTex")
    private val emissionSpeed = extras.vector("_EmissionFlowSpeed", FloatArray(2))
    private var windPhase = 0f
    private var windFrequency = 0f
    private var windStrength = 0f
    private var configured = false

    init {
        instance.setParameter("plain", if ("_WORK_FLOW_PBR" in extras.keywords) 0f else 1f)
    }

    override fun showMirror(map: Texture, sampler: TextureSampler, mirrorFromWorld: FloatArray) {
        instance.setParameter("mirrorMap", map, sampler)
        instance.setParameter("mirrorFromWorld", MaterialInstance.FloatElement.MAT4, mirrorFromWorld, 0, 1)
        instance.setParameter(
            "floorMirror",
            extras.float("_Mirror_Reflection"),
            extras.float("_Mirror_Min_Reflection"),
            if ("_XMIRROR_FRESNEL" in extras.keywords) 1f else 0f,
        )
    }

    override fun hideMirror(placeholder: Texture, sampler: TextureSampler) {
        instance.setParameter("mirrorMap", placeholder, sampler)
        instance.setParameter("floorMirror", 0f, 0f, 0f)
    }

    override fun apply(look: SceneLook) {
        instance.setParameter("sceneState", look.lightmapBlend)
        instance.setParameter("simplified", if (look.simplified) 1f else 0f, if (look.simplified && isCutout) 1f else 0f)
        instance.setVector("lightDirection", look.lightDirection)
        instance.setVector("lightColor", look.lightColor)
        instance.setVector("ambient", look.ambient, look.ambientBlend)
        instance.setVector("dynamicAmbient", look.dynamicAmbient)
        instance.setVector("shadowColor", look.shadowColor, look.shadowStrength)
        instance.setFog(look, if (foggy) 1f else 0f)
        instance.setParameter("fogGlow", look.distanceFogColor[3], look.heightFogColor[3])
        if (extras.snowy) {
            val smoothness = extras.float("_SnowSmoothness", 1f)
            val softness = max(smoothness * smoothness, 0.001f)
            instance.setParameter(
                "snow",
                extras.float("_SnowIntensity") * look.snow * (softness + 1f),
                look.snowMask,
                1f / softness,
                look.snowSpecular,
            )
            instance.setVector("snowColor", look.snowColor)
        }
        val reflection = extras.linearColor("_CubemapColor", ONE, look.blend)
        val reflectionStrength = extras.float("_CubemapIntensity", 1f, look.blend)
        instance.setVector(
            "reflectionTint",
            FloatArray(3) { reflection[it] * look.reflection[it] * reflectionStrength },
        )
        if (!configured || extras.changesWithState) applySurface(look.blend)
        configured = true
    }

    override fun animate(seconds: Float) {
        if (extras.hasEmissionPicture) {
            emissionFlow[2] = (emissionFlow[2] + emissionSpeed[0] * seconds) % 1f
            emissionFlow[3] = (emissionFlow[3] + emissionSpeed[1] * seconds) % 1f
            instance.setVector4("emissionFlow", emissionFlow)
        }
        val limits = extras.windLimits ?: return
        windPhase = (windPhase + windFrequency * seconds) % FULL_TURN
        instance.setParameter("wind", windStrength, windPhase, extras.float("_Wind_DistortScalar"), limits[0])
    }

    private fun applySurface(blend: Float) {
        if (extras.hasState("_Color")) {
            instance.setVector("tint", extras.linearColor("_Color", ONE, blend), extras.alpha("_Color", blend))
        }
        if (extras.hasState("_Cutoff")) instance.setParameter("cutoff", extras.float("_Cutoff", 0.5f, blend))
        val emission = extras.linearColor("_EmissionColor", ZERO, blend)
        val emissionStrength = extras.float("_EmissionIntensity", 0f, blend)
        instance.setVector(
            "emission",
            FloatArray(3) { emission[it] * emissionStrength },
            extras.float("_EmissionBloomFactor", 0f, blend),
        )
        if (extras.hasState("_MetallicMapScale")) {
            instance.setParameter("metallicFactor", extras.float("_MetallicMapScale", 1f, blend))
        }
        if (extras.hasState("_RoughnessMapScale")) {
            instance.setParameter("roughnessFactor", extras.float("_RoughnessMapScale", 1f, blend))
        }
        instance.setParameter("occlusionAndBloom", extras.float("_AOScale", 1f), extras.float("_BloomFactor", 0f, blend))
        val bloom = extras.linearColor("_BloomModColor", ONE, blend)
        val bloomStrength = extras.float("_BloomModIntensity", 1f, blend)
        instance.setVector("bloomTint", FloatArray(3) { bloom[it] * bloomStrength })
        val specular = extras.linearColor("_SpecularColor", ONE, blend)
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
    val facing = extras.facing.takeIf { extras.isDetailedCharacter }
    val drawOrder = extras.drawOrder
    val materialName: String get() = instance.name
    private val detailed = extras.isDetailedCharacter
    private val shadowChannels = "_MUTLI_CHANEL_SHADOW_COLOR" in extras.keywords
    private val names = listOf("litColor", "firstShadowColor", "secondShadowColor")
    private val shades = listOf("_NoShadowColor", "_FirstShadowColor", "_SecondShadowColor")
        .map { extras.linearColor(it, ONE) }
    private val channels = listOf("_NoShadowColor", "_FirstShadowColor", "_SecondShadowColor").map { name ->
        List(4) { extras.linearColor(if (shadowChannels && it > 0) "$name$it" else name, ONE) }
    }
    private val isSkin = extras.float("IF_GI_SKIN") > 0.1f
    private val flowTransform = extras.transform("_EmissionFlowMap")
    private val flowSpeed = extras.scroll("_EmissionFlowMap")?.takeIf { rate -> rate.any { it != 0f } }

    init {
        if (detailed) placeFlow()
    }

    override fun animate(seconds: Float) {
        val (x, y) = flowSpeed ?: return
        flowTransform[2] = (flowTransform[2] + x * seconds) % 1f
        flowTransform[3] = (flowTransform[3] + y * seconds) % 1f
        placeFlow()
    }

    private fun placeFlow() = instance.setVector4("glowFlow", flowTransform)

    override fun apply(look: SceneLook) {
        val global = if (isSkin) look.skinShades else look.shades
        names.forEachIndexed { index, name -> instance.setVector(name, multiply(shades[index], global[index])) }
        if (detailed) {
            CHANNEL_NAMES.forEachIndexed { index, name ->
                instance.setChannels(name) { multiply(channels[index][it], global[index]) + 1f }
            }
        }
        instance.setVector("characterLight", look.characterLight)
        instance.setVector("lightDirection", look.characterDirection)
    }

    override fun project(camera: StageCamera) = instance.setStage(camera)

    fun lightNearby(light: PackLight, world: FloatArray, shown: Boolean) {
        if (!detailed) return
        val (red, green, blue) = light.color
        instance.setParameter("nearLight", world[12], world[13], world[14], if (shown) 1f / light.radius else 0f)
        instance.setParameter("nearLightColor", red, green, blue, light.softness)
    }

    fun face(world: FloatArray) {
        instance.setVector("faceAhead", normalize(floatArrayOf(world[4], world[5], world[6])))
        instance.setVector("faceSide", normalize(floatArrayOf(world[8], world[9], world[10])))
    }

    private companion object {
        val CHANNEL_NAMES = listOf("litChannels", "firstShadowChannels", "secondShadowChannels")
    }
}

internal class PropSurface(private val instance: MaterialInstance, extras: MaterialExtras) : SurfaceMaterial {
    init {
        instance.setParameter("cutoff", extras.float("_Cutoff", 0.5f))
    }

    override fun apply(look: SceneLook) {
        instance.setVector("characterLight", look.characterLight)
        instance.setVector("shadeColor", look.shades[1])
        instance.setVector("lightDirection", look.characterDirection)
    }

    override fun project(camera: StageCamera) = instance.setStage(camera)
}

internal class GlowMaskSurface(private val instance: MaterialInstance, extras: MaterialExtras) : SurfaceMaterial {
    init {
        instance.setParameter("strength", extras.float("_BloomFactor", 1f))
        instance.setParameter("cutoff", if ("_ALPHATEST_ON" in extras.keywords) extras.float("_AlphaTestThresould", 0.05f) else 0f)
        instance.setParameter("patterned", if ("ENABLE_MAIN" in extras.keywords) 1f else 0f)
    }

    override fun project(camera: StageCamera) = instance.setStage(camera)
}

internal class SpectralSurface(private val instance: MaterialInstance, extras: MaterialExtras) : SurfaceMaterial {
    private val rim = extras.linearColor("_RimColor", ONE)
    private val rimStrength = if (extras.keywords.any { "_RIM" in it }) extras.alpha("_RimColor", 0f, 1f) else 0f

    val materialName: String get() = instance.name

    init {
        val color = extras.linearColor("_MainTexColor", ONE)
        val brightness = extras.float("_EffectBrightness", 1f)
        instance.setVector("mainColor", FloatArray(3) { color[it] * brightness }, 1f)
        val (scaleX, scaleY) = extras.transform("_MainTex").toList()
        instance.setParameter("mainTiling", scaleX, scaleY)
        instance.setParameter("rimRange", extras.float("_RimRange", 0.5f))
        instance.setParameter("onScreen", if ("_MAINTEX_SCREEN_UV" in extras.keywords) 1f else 0f)
        fade(1f, 1f)
    }

    fun fade(presence: Float, rimPresence: Float) {
        instance.setParameter("presence", presence)
        instance.setVector("rimColor", rim, rimStrength * rimPresence)
    }

    override fun project(camera: StageCamera) = instance.setStage(camera)
}

internal class SparkleSurface(private val instance: MaterialInstance, extras: MaterialExtras) : SurfaceMaterial {
    private val speed = extras.float("_ShiningSpeed") / UNITY_TIME_SCALE
    private var drift = 0f

    init {
        val (scaleX, scaleY, offsetX, offsetY) = extras.transform("_MainTex").toList()
        val color = extras.linearColor("_Color", ONE)
        val intensity = extras.float("_Intensity", 1f)
        instance.setParameter("tiling", scaleX, scaleY, offsetX, offsetY)
        instance.setVector("tint", FloatArray(3) { color[it] * intensity }, extras.alpha("_Color", 0f))
        instance.setParameter(
            "shine",
            extras.float("_MaxBrightness", 1f),
            extras.float("_Power", 1f),
            extras.float("_Atten"),
            max(extras.float("_AttenSmooth"), 0.001f),
        )
        instance.setParameter("drift", 0f)
    }

    override fun apply(look: SceneLook) = instance.setVector("lightDirection", look.characterDirection)

    override fun project(camera: StageCamera) = instance.setStage(camera)

    override fun animate(seconds: Float) {
        drift = (drift + speed * seconds) % DRIFT_PERIOD
        instance.setParameter("drift", drift)
    }

    private companion object {
        const val UNITY_TIME_SCALE = 20f
        const val DRIFT_PERIOD = 1f
    }
}

internal class PlanetSurface(private val instance: MaterialInstance, extras: MaterialExtras) : SurfaceMaterial {
    private val landSpeed = extras.float("_LandSpeed") * extras.transform("_BaseTex")[0]
    private val cloudSpeed = extras.float("_Speed")
    private var land = 0f
    private var clouds = 0f

    init {
        instance.setVector("surfaceColor", extras.linearColor("_Color", ONE), extras.alpha("_Color", 0f, 0f))
        instance.setVector("cloudColor", extras.linearColor("_CloudColor", ONE))
        instance.setVector("cityColor", extras.linearColor("_EmisColor", ZERO), extras.alpha("_EmisColor", 0f, 0f))
        instance.setVector("shadeColor", extras.linearColor("_IndirectColor", ZERO))
        instance.setVector4("landTransform", extras.transform("_BaseTex"))
        instance.setVector4("cloudTransform", extras.transform("_CloudAndEmitTex"))
        instance.setParameter("drift", 0f, 0f)
    }

    override fun apply(look: SceneLook) {
        instance.setVector("lightDirection", look.lightDirection)
        instance.setVector("lightColor", look.lightColor)
    }

    override fun animate(seconds: Float) {
        land = (land + landSpeed * seconds) % 1f
        clouds = (clouds + cloudSpeed * seconds) % 1f
        instance.setParameter("drift", land, clouds)
    }
}

internal class HaloSurface(private val instance: MaterialInstance, extras: MaterialExtras) : SurfaceMaterial {
    init {
        listOf("broad" to "", "narrow" to "2").forEach { (name, suffix) ->
            instance.setTint("${name}Color", extras, "_AtmosphereColor$suffix")
            instance.setTint("${name}EdgeColor", extras, "_EdgeColor$suffix")
            instance.setParameter(
                "${name}Shape",
                extras.float("_Edge$suffix"),
                max(extras.float("_Smooth$suffix"), 0.001f),
                extras.float("_ShadowEdge$suffix"),
                max(extras.float("_ShadowSmooth$suffix"), 0.001f),
            )
        }
    }

    override fun apply(look: SceneLook) = instance.setVector("lightDirection", look.lightDirection)

    private fun MaterialInstance.setTint(name: String, extras: MaterialExtras, color: String) =
        setVector(name, extras.linearColor(color, ZERO), extras.alpha(color, 0f, 0f))
}

internal class SpectrumSurface(private val instance: MaterialInstance, private val extras: MaterialExtras) : SurfaceMaterial {
    private val speed = extras.float("_RandomSpeed", 3f)
    private var beats = 0f

    init {
        val strength = extras.float("_Emission", 1f)
        listOf("lowColor" to "_BarColorLow", "highColor" to "_BarColorHigh").forEach { (name, source) ->
            val color = extras.linearColor(source, ONE)
            instance.setVector(name, FloatArray(3) { color[it] * strength })
        }
        instance.setParameter(
            "bars",
            extras.float("_SpectrumBarCount", 28f),
            extras.float("_BarWidth", 0.5f),
            extras.float("_RandomMin"),
            extras.float("_RandomMax", 0.9f),
        )
        instance.setParameter("pace", 0f, 0f)
    }

    override fun apply(look: SceneLook) = instance.setParameter("opacity", extras.alpha("_Color", look.blend))

    override fun animate(seconds: Float) {
        beats = (beats + speed * seconds) % BEAT_WRAP
        instance.setParameter("pace", beats, 0f)
    }

    private companion object {
        const val BEAT_WRAP = 128f
    }
}

internal fun MaterialInstance.setChannels(name: String, value: (Int) -> FloatArray) {
    val values = FloatArray(16)
    repeat(4) { value(it).copyInto(values, it * 4) }
    setParameter(name, MaterialInstance.FloatElement.FLOAT4, values, 0, 4)
}

internal fun MaterialInstance.setStage(camera: StageCamera) {
    setParameter("clipFromStage", MaterialInstance.FloatElement.MAT4, camera.clipFromWorld, 0, 1)
    setVector("stageEye", camera.eye, camera.near)
}

internal fun MaterialInstance.setFog(look: SceneLook, strength: Float = 1f) {
    setVector("distanceFogColor", look.distanceFogColor, look.distanceFogIntensity * strength)
    setParameter("distanceFogRange", look.distanceFogStart, look.distanceFogScale)
    setVector("heightFogColor", look.heightFogColor, look.heightFogIntensity * strength)
    setParameter("heightFogRange", look.heightFogStart, look.heightFogScale, look.heightFogImpact)
}

internal val ONE = floatArrayOf(1f, 1f, 1f)
internal val ZERO = floatArrayOf(0f, 0f, 0f)

internal fun MaterialInstance.setVector(name: String, value: FloatArray) =
    setParameter(name, value[0], value[1], value[2])

internal fun MaterialInstance.setVector(name: String, value: FloatArray, last: Float) =
    setParameter(name, value[0], value[1], value[2], last)
