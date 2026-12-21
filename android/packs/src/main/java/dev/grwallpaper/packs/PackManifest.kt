package dev.grwallpaper.packs

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

const val PACK_FORMAT = 1

enum class PackType {
    @SerialName("scene")
    SCENE,

    @SerialName("character")
    CHARACTER,
}

@Serializable
data class PackManifest(
    val format: Int,
    val type: PackType,
    val id: String,
    val name: String,
    val description: String = "",
    val model: String,
    val thumb: String? = null,
    val camera: PackCamera? = null,
    val stage: PackStage? = null,
    val placements: PackPlacements = PackPlacements(),
    val states: List<PackState> = emptyList(),
    val stateSwitch: String? = null,
    val lightmaps: PackLightmaps = PackLightmaps(),
    val fog: PackFog? = null,
    val lighting: PackLighting = PackLighting(),
    val bgm: String? = null,
    val voiceLanguage: String? = null,
    val animations: PackAnimations = PackAnimations(),
    val reactions: List<PackReaction> = emptyList(),
) {
    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun parse(text: String): PackManifest {
            val manifest = json.decodeFromString<PackManifest>(text)
            require(manifest.format == PACK_FORMAT) { "Unsupported pack format ${manifest.format}" }
            return manifest
        }
    }
}

@Serializable
data class PackColor(val r: Float = 1f, val g: Float = 1f, val b: Float = 1f, val a: Float = 1f)

@Serializable
data class PackCamera(
    val position: List<Float> = listOf(0f, 0f, 0f),
    val forward: List<Float> = listOf(0f, 0f, -1f),
    val up: List<Float> = listOf(0f, 1f, 0f),
    val fov: Float = 52f,
    val near: Float = 0.3f,
    val far: Float = 3000f,
    val gyroVertical: Float = 0f,
    val gyroHorizontal: Float = 0f,
)

@Serializable
data class PackStage(
    val camera: PackCamera = PackCamera(),
    val position: List<Float> = listOf(0f, 0f, 0f),
    val rotation: List<Float> = listOf(0f, 0f, 0f, 1f),
)

@Serializable
data class PackPlacements(
    val landscape: PackPlacement = PackPlacement(),
    val portrait: PackPlacement = PackPlacement(),
)

@Serializable
data class PackPlacement(
    val position: List<Float> = listOf(0f, 0f, 0f),
    val forward: List<Float> = listOf(0f, 0f, 1f),
    val up: List<Float> = listOf(0f, 1f, 0f),
    val scale: Float = 1f,
    val camera: PackCameraOverride? = null,
)

@Serializable
data class PackCameraOverride(
    val position: List<Float>,
    val forward: List<Float>,
    val up: List<Float>,
    val fov: Float? = null,
)

@Serializable
data class PackState(val id: String, val name: String, val lightmapSet: Int? = null)

@Serializable
data class PackLightmaps(val scale: Float = 1f, val exponent: Float = 1f, val count: Int = 0)

@Serializable
data class PackFog(val distance: DistanceFog = DistanceFog(), val height: HeightFog = HeightFog())

@Serializable
data class DistanceFog(
    val color: PackColor = PackColor(),
    val start: Float = 0f,
    val end: Float = 0f,
    val intensity: Float = 0f,
)

@Serializable
data class HeightFog(
    val color: PackColor = PackColor(),
    val start: Float = 0f,
    val end: Float = 0f,
    val intensity: Float = 0f,
    val distanceImpact: Float = 0f,
)

@Serializable
data class PackLighting(
    val lightDirection: List<Float> = listOf(0f, -1f, 0f),
    val ambientColor: PackColor = PackColor(),
    val ambientIntensity: Float = 1f,
    val lightColor: PackColor = PackColor(),
    val lightIntensity: Float = 1f,
    val characterLightColor: PackColor = PackColor(),
    val characterLightIntensity: Float = 1f,
    val characterAmbientColor: PackColor = PackColor(),
)

@Serializable
data class PackAnimations(val idle: String? = null, val all: List<String> = emptyList())

@Serializable
data class PackReaction(
    val id: String,
    val showType: Int = 0,
    val animation: String? = null,
    val cue: String? = null,
    val text: String = "",
    val voice: String? = null,
)
