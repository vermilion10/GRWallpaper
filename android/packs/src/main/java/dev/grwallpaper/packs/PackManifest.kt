package dev.grwallpaper.packs

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

const val PACK_FORMAT = 2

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
    val coating: PackCoating? = null,
    val model: String,
    val thumb: String? = null,
    val camera: PackCamera? = null,
    val stage: PackStage? = null,
    val placements: PackPlacements = PackPlacements(),
    val states: List<PackState> = emptyList(),
    val stateSwitch: PackStateSwitch? = null,
    val lightmaps: PackLightmaps = PackLightmaps(),
    val skyFromWorld: List<Float>? = null,
    val postProcess: PackPostProcess? = null,
    val clockHands: List<PackClockHand> = emptyList(),
    val reflections: List<PackEnvironment> = emptyList(),
    val effects: String? = null,
    val music: PackMusic? = null,
    val voiceLanguage: String? = null,
    val animations: PackAnimations = PackAnimations(),
    val reactions: List<PackReaction> = emptyList(),
    val springs: PackSprings? = null,
    val props: List<PackProp> = emptyList(),
) {
    val images: List<String>
        get() = (environments.map { it.image } + listOfNotNull(postProcess?.lut)).distinct()

    val environments: List<PackEnvironment> get() = states.mapNotNull { it.settings.environment } + reflections

    val group: String get() = coating?.group ?: id

    val hasBracelet: Boolean get() = props.any { it.animation == BRACELET }

    val voiceFiles: List<String> get() = reactions.mapNotNull { it.voice }.distinct()

    companion object {
        const val BRACELET = "bracelet"

        private val json = Json { ignoreUnknownKeys = true }

        fun parse(text: String): PackManifest {
            val manifest = json.decodeFromString<PackManifest>(text)
            require(manifest.format == PACK_FORMAT) { "Unsupported pack format ${manifest.format}" }
            return manifest
        }
    }
}

@Serializable
data class PackCoating(val group: String, val name: String, val order: Int = 0)

@Serializable
data class PackMusic(val file: String, val name: String = "")

private val WHITE = listOf(1f, 1f, 1f, 1f)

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
data class PackState(
    val id: String,
    val name: String,
    val lightmapSet: Int? = null,
    val settings: PackStateSettings = PackStateSettings(),
)

@Serializable
data class PackClock(val dayHour: Int = 6, val nightHour: Int = 18) {
    fun stateAt(hour: Int) = if (hour in dayHour until nightHour) 0 else 1
}

@Serializable
data class PackBattery(val low: Float = 0.2f) {
    fun stateAt(level: Float, charging: Boolean) = if (level <= low && !charging) 1 else 0
}

@Serializable
enum class HandKind {
    @SerialName("hour")
    HOUR,

    @SerialName("minute")
    MINUTE,

    @SerialName("second")
    SECOND,
    ;

    fun degreesAt(hour: Int, minute: Int, second: Int): Float = when (this) {
        SECOND -> second * 6f
        MINUTE -> minute * 6f + second * 0.1f
        HOUR -> hour % 12 * 30f + minute * 0.5f + second / 120f
    }
}

@Serializable
data class PackClockHand(val node: String, val hand: HandKind, val center: List<Float>, val axis: List<Float>)

@Serializable
data class PackStateSwitch(
    val clock: PackClock? = null,
    val battery: PackBattery? = null,
    val tiltDegrees: Float = 20f,
    val uprightLimitDegrees: Float = 60f,
    val checkSeconds: Float = 0.5f,
    val returnSeconds: Float = 60f,
    val transitionSeconds: Float = 6f,
    val blendDelaySeconds: Float = 1f,
    val blendSeconds: Float = 1.5f,
)

@Serializable
data class PackSnow(
    val intensity: Float = 0f,
    val color: List<Float> = WHITE,
    val maskIntensity: Float = 0f,
    val specularIntensity: Float = 0f,
)

@Serializable
data class PackStateSettings(
    val direction: List<Float> = listOf(0f, 1f, 0f),
    val color: List<Float> = WHITE,
    val intensity: Float = 1f,
    val ambientColor: List<Float> = WHITE,
    val ambientIntensity: Float = 1f,
    val ambientBlend: Float = 0f,
    val dynamicAmbientColor: List<Float> = WHITE,
    val dynamicAmbientIntensity: Float = 1f,
    val specularColor: List<Float> = WHITE,
    val specularIntensity: Float = 1f,
    val shadowColor: List<Float> = WHITE,
    val shadowStrength: Float = 0f,
    val lutRate: Float = 1f,
    val character: PackCharacterLight = PackCharacterLight(),
    val fog: PackFog = PackFog(),
    val snow: PackSnow = PackSnow(),
    val environment: PackEnvironment? = null,
    val sky: PackSky = PackSky(),
)

@Serializable
data class PackCharacterLight(
    val direction: List<Float> = listOf(0f, 0.5f, 0.866f),
    val color: List<Float> = WHITE,
    val intensity: Float = 1f,
    val ambientColor: List<Float> = WHITE,
    val noShadowColor: List<Float> = WHITE,
    val firstShadowColor: List<Float> = WHITE,
    val secondShadowColor: List<Float> = WHITE,
    val skinNoShadowColor: List<Float> = WHITE,
    val skinFirstShadowColor: List<Float> = WHITE,
    val skinSecondShadowColor: List<Float> = WHITE,
)

@Serializable
data class PackEnvironment(val image: String, val size: Int, val levels: Int, val skipped: Int = 0)

@Serializable
data class PackSky(
    val color: List<Float> = WHITE,
    val fogColor: List<Float> = WHITE,
    val fogIntensity: Float = 0f,
    val gradientBlend: Float = 0f,
    val gradientColor: List<Float> = WHITE,
    val topColor: List<Float> = WHITE,
    val topBlend: Float = 0f,
    val brightness: Float = 1f,
    val contrast: Float = 1f,
    val bloom: Float = 0f,
)

@Serializable
data class PackPostProcess(
    val exposure: Float = 1f,
    val contrast: Float = 1f,
    val sceneFactor: Float = 1f,
    val bloomFactor: Float = 0f,
    val bloomThreshold: Float = 1f,
    val bloomScale: Float = 1f,
    val bloomWeights: List<Float> = listOf(0f, 0f, 0f, 0f),
    val lut: String? = null,
    val lutContribution: Float = 0f,
)

@Serializable
data class PackLightmaps(val scale: Float = 1f, val exponent: Float = 1f, val count: Int = 0)

@Serializable
data class PackFog(val distance: DistanceFog = DistanceFog(), val height: HeightFog = HeightFog())

@Serializable
data class DistanceFog(
    val color: List<Float> = WHITE,
    val start: Float = 0f,
    val end: Float = 0f,
    val intensity: Float = 0f,
)

@Serializable
data class HeightFog(
    val color: List<Float> = WHITE,
    val start: Float = 0f,
    val end: Float = 0f,
    val intensity: Float = 0f,
    val distanceImpact: Float = 0f,
)

@Serializable
data class PackAnimations(val idle: String? = null, val all: List<String> = emptyList())

@Serializable
data class PackProp(
    val animation: String,
    val materials: List<String> = emptyList(),
    val fade: List<List<Float>> = emptyList(),
    val light: PackLight? = null,
)

@Serializable
data class PackLight(
    val node: String,
    val color: List<Float>,
    val radius: Float,
    val softness: Float = 0.5f,
)

@Serializable
data class PackSprings(val colliders: List<SpringCollider> = emptyList(), val chains: List<SpringChain> = emptyList())

@Serializable
data class SpringCollider(
    val node: String,
    val center: List<Float> = listOf(0f, 0f, 0f),
    val axis: Int = 1,
    val radius: Float,
    val height: Float = 0f,
    val inside: Boolean = false,
)

@Serializable
data class SpringChain(val bones: List<SpringBone>, val colliders: List<Int> = emptyList())

@Serializable
data class SpringBone(
    val node: String,
    val parent: Int,
    val damping: Float,
    val elasticity: Float,
    val stiffness: Float,
    val radius: Float = 0f,
)

@Serializable
data class PackReaction(
    val id: String,
    val showType: Int = 0,
    val animation: String? = null,
    val cue: String? = null,
    val text: String = "",
    val voice: String? = null,
    val triggers: List<PackTrigger> = emptyList(),
    val scene: String? = null,
)

@Serializable
data class PackTrigger(val type: String, val value: Int = 0, val weight: Int = 1) {
    companion object {
        const val TAP = "tap"
        const val SHAKE = "shake"
        const val SELECT = "select"
        const val LOGIN = "login"
        const val RETURN = "return"
        const val SESSION = "session"
        const val IDLE = "idle"
    }
}
