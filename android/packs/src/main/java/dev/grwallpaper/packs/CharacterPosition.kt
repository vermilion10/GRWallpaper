package dev.grwallpaper.packs

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class CharacterPosition(
    val x: Float = 0f,
    val y: Float = 0f,
    val scale: Float = 1f,
    val turn: Float = 0f,
) {
    fun moved(deltaX: Float, deltaY: Float) = copy(x = x + deltaX, y = y + deltaY).limited()

    fun zoomed(factor: Float, focusX: Float, focusY: Float): CharacterPosition {
        val next = (scale * factor).coerceIn(MIN_SCALE, MAX_SCALE)
        if (next == scale) return this
        val applied = next / scale
        return copy(
            x = focusX - applied * (focusX - x),
            y = focusY - applied * (focusY - y),
            scale = next,
        ).limited()
    }

    fun resized(value: Float) = copy(scale = value.coerceIn(MIN_SCALE, MAX_SCALE)).limited()

    fun turned(degrees: Float) = copy(turn = degrees.coerceIn(-MAX_TURN, MAX_TURN))

    private fun limited(): CharacterPosition {
        val reach = maxOf(1f, scale)
        return copy(x = x.coerceIn(-1f, 1f), y = y.coerceIn(-reach, reach))
    }

    companion object {
        const val MIN_SCALE = 0.5f
        const val MAX_SCALE = 3f
        const val MAX_TURN = 180f
    }
}

@Serializable
data class CharacterPositions(
    val portrait: CharacterPosition = CharacterPosition(),
    val landscape: CharacterPosition = CharacterPosition(),
) {
    fun get(portrait: Boolean) = if (portrait) this.portrait else landscape

    fun with(portrait: Boolean, position: CharacterPosition) =
        if (portrait) copy(portrait = position) else copy(landscape = position)

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun encode(positions: Map<String, CharacterPositions>): String = json.encodeToString(positions)

        fun decode(text: String?): Map<String, CharacterPositions> =
            text?.let { runCatching { json.decodeFromString<Map<String, CharacterPositions>>(it) }.getOrNull() }.orEmpty()
    }
}
