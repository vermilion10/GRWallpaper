package dev.grwallpaper.packs

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

typealias PackRange = List<List<Float>>
typealias PackColorRange = List<List<List<Float>>>

@Serializable
data class PackEmitter(
    val material: String,
    val matrix: List<Float>,
    val duration: Float,
    val state: Int? = null,
    val animation: String? = null,
    val node: String? = null,
    val loops: Boolean = true,
    val delay: Float = 0f,
    val keeps: List<Float>? = null,
    val speed: Float = 1f,
    val worldSpace: Boolean = false,
    val scaling: Int = 0,
    val maxParticles: Int = 0,
    val life: PackRange,
    val startSpeed: PackRange,
    val size: PackRange,
    val sizeY: PackRange? = null,
    val sizeZ: PackRange? = null,
    val rotation: List<PackRange>,
    val color: PackColorRange,
    val gravity: PackRange,
    val rate: PackRange,
    val bursts: List<PackBurst> = emptyList(),
    val render: PackParticleRender,
    val shape: PackParticleShape? = null,
    val sizeOverLife: PackRange? = null,
    val sizeYOverLife: PackRange? = null,
    val colorOverLife: PackColorRange? = null,
    val spin: List<PackRange>? = null,
    val velocity: List<PackRange>? = null,
    val velocityInWorld: Boolean = false,
    val speedLimit: PackRange? = null,
    val dampen: Float = 0f,
    val sheet: PackParticleSheet? = null,
    val mesh: PackParticleMesh? = null,
) {
    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun parse(text: String): List<PackEmitter> = json.decodeFromString(text)
    }
}

@Serializable
data class PackBurst(val time: Float, val count: Float)

@Serializable
data class PackParticleRender(
    val mode: Int = 0,
    val alignment: Int = 0,
    val lengthScale: Float = 1f,
    val velocityScale: Float = 0f,
    val pivot: List<Float> = emptyList(),
)

@Serializable
data class PackParticleShape(
    val type: Int,
    val angle: Float = 0f,
    val length: Float = 0f,
    val radius: Float = 0f,
    val thickness: Float = 1f,
    val position: List<Float>,
    val rotation: List<Float>,
    val scale: List<Float>,
)

@Serializable
data class PackParticleSheet(
    val columns: Int,
    val rows: Int,
    val cycles: Float = 1f,
    val frame: PackRange,
    val start: PackRange,
)

@Serializable
data class PackParticleMesh(val positions: List<Float>, val uv: List<Float>, val colors: List<Float> = emptyList())
