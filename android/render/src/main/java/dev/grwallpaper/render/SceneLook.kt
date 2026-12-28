package dev.grwallpaper.render

import dev.grwallpaper.packs.PackManifest
import dev.grwallpaper.packs.PackStateSettings
import kotlin.math.abs

internal class SceneLook(
    private val first: PackStateSettings,
    private val second: PackStateSettings,
    val blend: Float,
    val lightmapBlend: Float = blend,
    val simplified: Boolean = false,
) {
    val lightDirection = direction { it.direction }
    val lightColor = color(first.intensity, second.intensity) { it.color }
    val ambient = color(first.ambientIntensity, second.ambientIntensity) { it.ambientColor }
    val ambientBlend = value { it.ambientBlend }
    val dynamicAmbient = color(first.dynamicAmbientIntensity, second.dynamicAmbientIntensity) { it.dynamicAmbientColor }
    val reflection = color(first.specularIntensity, second.specularIntensity) { it.specularColor }
    val shadowColor = color { it.shadowColor }
    val shadowStrength = value { it.shadowStrength }
    val lutRate = value { it.lutRate }

    val distanceFogColor = rawColor { it.fog.distance.color }
    val distanceFogIntensity = value { it.fog.distance.intensity }
    val distanceFogStart = value { it.fog.distance.start }
    val distanceFogScale = inverse(value { it.fog.distance.end } - distanceFogStart)
    val heightFogColor = rawColor { it.fog.height.color }
    val heightFogIntensity = value { it.fog.height.intensity }
    val heightFogStart = value { it.fog.height.start }
    val heightFogScale = inverse(heightFogStart - value { it.fog.height.end })
    val heightFogImpact = value { it.fog.height.distanceImpact }

    val skyColor = color { it.sky.color }
    val skyBloom = value { it.sky.bloom }
    val skyFogColor = color { it.sky.fogColor }
    val skyFogIntensity = value { it.sky.fogIntensity }
    val gradientColor = color { it.sky.gradientColor }
    val gradientBlend = value { it.sky.gradientBlend }
    val topColor = color { it.sky.topColor }
    val topBlend = value { it.sky.topBlend }
    val gradientBrightness = value { it.sky.brightness }
    val gradientContrast = value { it.sky.contrast }

    val snow = value { it.snow.intensity }
    val snowColor = color { it.snow.color }
    val snowMask = value { it.snow.maskIntensity }
    val snowSpecular = value { it.snow.specularIntensity }

    val characterDirection = direction { it.character.direction }.also { it[2] = abs(it[2]) }
    val characterLight = linearColor(first.character.intensity, second.character.intensity) { it.character.color }
    val shades = listOf(
        linearColor { it.character.noShadowColor },
        linearColor { it.character.firstShadowColor },
        linearColor { it.character.secondShadowColor },
    )
    val skinShades = listOf(
        linearColor { it.character.skinNoShadowColor },
        linearColor { it.character.skinFirstShadowColor },
        linearColor { it.character.skinSecondShadowColor },
    )

    private fun value(select: (PackStateSettings) -> Float) = lerp(select(first), select(second), blend)

    private fun rawColor(select: (PackStateSettings) -> List<Float>): FloatArray {
        val (from, to) = select(first) to select(second)
        return FloatArray(4) { lerp(from.getOrElse(it) { 1f }, to.getOrElse(it) { 1f }, blend) }
    }

    private fun color(
        firstScale: Float = 1f,
        secondScale: Float = 1f,
        select: (PackStateSettings) -> List<Float>,
    ): FloatArray = mix(scaled(select(first), firstScale), scaled(select(second), secondScale))

    private fun linearColor(
        firstScale: Float = 1f,
        secondScale: Float = 1f,
        select: (PackStateSettings) -> List<Float>,
    ): FloatArray = mix(select(first).linear(firstScale), select(second).linear(secondScale))

    private fun scaled(color: List<Float>, scale: Float) = FloatArray(3) { color[it] * scale }

    private fun direction(select: (PackStateSettings) -> List<Float>): FloatArray =
        normalize(mix(select(first).toFloatArray(), select(second).toFloatArray()))

    private fun mix(from: FloatArray, to: FloatArray) = FloatArray(3) { lerp(from[it], to[it], blend) }

    private fun inverse(value: Float) = if (value == 0f) 0f else 1f / value

    companion object {
        fun of(manifest: PackManifest?, blend: Float, simplified: Boolean): SceneLook {
            val states = manifest?.states.orEmpty().map { it.settings }
            val first = states.firstOrNull() ?: PackStateSettings()
            val lightmapBlend = if ((manifest?.lightmaps?.count ?: 0) > 1) blend else 0f
            return SceneLook(first, states.getOrNull(1) ?: first, blend, lightmapBlend, simplified)
        }
    }
}
