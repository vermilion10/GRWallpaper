package dev.grwallpaper.wallpaper

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dev.grwallpaper.packs.CharacterPositions
import dev.grwallpaper.packs.PackType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json

object SceneMode {
    const val AUTO = -1
}

object IdleMode {
    const val STILL = 0
    const val CALM = 1
    const val LIVELY = 2
}

object Detail {
    const val LIGHT = 0
    const val BALANCED = 1
    const val FULL = 2
    const val LOWEST = 3

    fun scaleOf(level: Int) = when (level) {
        LOWEST -> 0.4f
        LIGHT -> 0.5f
        BALANCED -> 0.7f
        else -> 1f
    }

    fun lighterThan(level: Int) = when (level) {
        FULL -> BALANCED
        BALANCED -> LIGHT
        LIGHT -> LOWEST
        else -> null
    }

    fun nameOf(level: Int) = when (level) {
        LOWEST -> "Lowest"
        LIGHT -> "Light"
        BALANCED -> "Balanced"
        else -> "Sharp"
    }

    fun isSimplified(level: Int) = level == LOWEST
}

data class PackSelection(val sceneId: String? = null, val characterId: String? = null, val revision: Int = 0) {
    fun idOf(type: PackType) = if (type == PackType.SCENE) sceneId else characterId
}

data class WallpaperSettings(
    val sceneModes: Map<String, Int> = emptyMap(),
    val frameRate: Int = 30,
    val voice: Boolean = true,
    val motion: Boolean = true,
    val touch: Boolean = true,
    val greetings: Boolean = true,
    val idle: Int = IdleMode.CALM,
    val detail: Int = Detail.BALANCED,
    val breeze: Boolean = true,
    val bracelet: Boolean = true,
    val music: Boolean = false,
    val musicVolume: Float = 0.6f,
    val packs: PackSelection = PackSelection(),
    val characterPositions: Map<String, CharacterPositions> = emptyMap(),
) {
    fun sceneMode(sceneId: String?) = sceneModes[sceneId] ?: SceneMode.AUTO
}

private val Context.wallpaperPreferences: DataStore<Preferences> by preferencesDataStore("wallpaper")

class WallpaperSettingsStore(context: Context) {
    private val preferences = context.applicationContext.wallpaperPreferences

    val draft: Flow<WallpaperSettings> = preferences.data.map(StoredSettings::draft).distinctUntilChanged()

    val applied: Flow<WallpaperSettings> = preferences.data.map(StoredSettings::applied).distinctUntilChanged()

    suspend fun apply() {
        preferences.edit(StoredSettings::apply)
    }

    suspend fun keepApplied() {
        preferences.edit(StoredSettings::keepApplied)
    }

    suspend fun setSceneMode(sceneId: String, value: Int) {
        preferences.edit { StoredSettings.setSceneMode(it, sceneId, value) }
    }

    suspend fun setFrameRate(value: Int) = set(StoredSettings.FRAME_RATE, value)

    suspend fun setVoice(value: Boolean) = set(StoredSettings.VOICE, value)

    suspend fun setMotion(value: Boolean) = set(StoredSettings.MOTION, value)

    suspend fun setTouch(value: Boolean) = set(StoredSettings.TOUCH, value)

    suspend fun setGreetings(value: Boolean) = set(StoredSettings.GREETINGS, value)

    suspend fun setIdle(value: Int) = set(StoredSettings.IDLE, value)

    suspend fun setDetail(value: Int) = set(StoredSettings.DETAIL, value)

    suspend fun setBreeze(value: Boolean) = set(StoredSettings.BREEZE, value)

    suspend fun setBracelet(value: Boolean) = set(StoredSettings.BRACELET, value)

    suspend fun setMusic(value: Boolean) = set(StoredSettings.MUSIC, value)

    suspend fun setMusicVolume(value: Float) = set(StoredSettings.MUSIC_VOLUME, value)

    suspend fun setCharacterPositions(value: Map<String, CharacterPositions>) =
        set(StoredSettings.CHARACTER_POSITIONS, CharacterPositions.encode(value))

    suspend fun selectPack(type: PackType, id: String) =
        set(if (type == PackType.SCENE) StoredSettings.SCENE_ID else StoredSettings.CHARACTER_ID, id)

    suspend fun markLibraryChanged() {
        preferences.edit { it[StoredSettings.LIBRARY_REVISION] = (it[StoredSettings.LIBRARY_REVISION] ?: 0) + 1 }
    }

    private suspend fun <T> set(key: Preferences.Key<T>, value: T) {
        preferences.edit { it[key] = value }
    }
}

internal object StoredSettings {
    val SCENE_MODES = stringPreferencesKey("scene_modes")
    val SHARED_SCENE_MODE = intPreferencesKey("scene_mode")
    val FRAME_RATE = intPreferencesKey("frame_rate")
    val VOICE = booleanPreferencesKey("voice")
    val MOTION = booleanPreferencesKey("camera_sway")
    val TOUCH = booleanPreferencesKey("touch")
    val GREETINGS = booleanPreferencesKey("greetings")
    val IDLE = intPreferencesKey("idle")
    val DETAIL = intPreferencesKey("detail")
    val BREEZE = booleanPreferencesKey("breeze")
    val BRACELET = booleanPreferencesKey("bracelet")
    val MUSIC = booleanPreferencesKey("music")
    val MUSIC_VOLUME = floatPreferencesKey("music_volume")
    val SCENE_ID = stringPreferencesKey("scene_id")
    val CHARACTER_ID = stringPreferencesKey("character_id")
    val CHARACTER_POSITIONS = stringPreferencesKey("character_positions")
    val LIBRARY_REVISION = intPreferencesKey("library_revision")
    private val APPLIED = booleanPreferencesKey("applied")
    private val APPLIED_SCENE_MODES = stringPreferencesKey("applied_scene_modes")
    private val APPLIED_SHARED_SCENE_MODE = intPreferencesKey("applied_scene_mode")
    private val APPLIED_SCENE_ID = stringPreferencesKey("applied_scene_id")
    private val APPLIED_CHARACTER_ID = stringPreferencesKey("applied_character_id")
    private val APPLIED_CHARACTER_POSITIONS = stringPreferencesKey("applied_character_positions")

    fun draft(stored: Preferences) = read(stored, sceneModes(stored, SCENE_MODES, SHARED_SCENE_MODE, SCENE_ID), SCENE_ID, CHARACTER_ID, CHARACTER_POSITIONS)

    fun applied(stored: Preferences) = if (stored[APPLIED] == true) {
        read(
            stored,
            sceneModes(stored, APPLIED_SCENE_MODES, APPLIED_SHARED_SCENE_MODE, APPLIED_SCENE_ID),
            APPLIED_SCENE_ID,
            APPLIED_CHARACTER_ID,
            APPLIED_CHARACTER_POSITIONS,
        )
    } else {
        draft(stored)
    }

    fun apply(stored: MutablePreferences) {
        stored[APPLIED] = true
        stored[APPLIED_SCENE_MODES] = Json.encodeToString(draft(stored).sceneModes)
        stored.copy(SCENE_ID, APPLIED_SCENE_ID)
        stored.copy(CHARACTER_ID, APPLIED_CHARACTER_ID)
        stored.copy(CHARACTER_POSITIONS, APPLIED_CHARACTER_POSITIONS)
    }

    fun keepApplied(stored: MutablePreferences) {
        if (stored[APPLIED] != true) apply(stored)
    }

    fun setSceneMode(stored: MutablePreferences, sceneId: String, value: Int) {
        stored[SCENE_MODES] = Json.encodeToString(draft(stored).sceneModes + (sceneId to value))
    }

    private fun sceneModes(
        stored: Preferences,
        modes: Preferences.Key<String>,
        sharedMode: Preferences.Key<Int>,
        sceneId: Preferences.Key<String>,
    ): Map<String, Int> {
        val saved = stored[modes]
        if (saved != null) return runCatching { Json.decodeFromString<Map<String, Int>>(saved) }.getOrDefault(emptyMap())
        val scene = stored[sceneId] ?: return emptyMap()
        val shared = stored[sharedMode] ?: return emptyMap()
        return mapOf(scene to shared)
    }

    private fun <T> MutablePreferences.copy(from: Preferences.Key<T>, to: Preferences.Key<T>) {
        val value = this[from]
        if (value == null) remove(to) else this[to] = value
    }

    private fun read(
        stored: Preferences,
        sceneModes: Map<String, Int>,
        sceneId: Preferences.Key<String>,
        characterId: Preferences.Key<String>,
        positions: Preferences.Key<String>,
    ): WallpaperSettings {
        val defaults = WallpaperSettings()
        return WallpaperSettings(
            sceneModes = sceneModes,
            frameRate = stored[FRAME_RATE] ?: defaults.frameRate,
            voice = stored[VOICE] ?: defaults.voice,
            motion = stored[MOTION] ?: defaults.motion,
            touch = stored[TOUCH] ?: defaults.touch,
            greetings = stored[GREETINGS] ?: defaults.greetings,
            idle = stored[IDLE] ?: defaults.idle,
            detail = stored[DETAIL] ?: defaults.detail,
            breeze = stored[BREEZE] ?: defaults.breeze,
            bracelet = stored[BRACELET] ?: defaults.bracelet,
            music = stored[MUSIC] ?: defaults.music,
            musicVolume = stored[MUSIC_VOLUME] ?: defaults.musicVolume,
            packs = PackSelection(stored[sceneId], stored[characterId], stored[LIBRARY_REVISION] ?: 0),
            characterPositions = CharacterPositions.decode(stored[positions]),
        )
    }
}
