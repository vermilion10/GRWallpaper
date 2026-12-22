package dev.grwallpaper.wallpaper

import android.content.Context
import androidx.datastore.core.DataStore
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

    fun scaleOf(level: Int) = when (level) {
        LIGHT -> 0.5f
        BALANCED -> 0.7f
        else -> 1f
    }
}

data class PackSelection(val sceneId: String? = null, val characterId: String? = null, val revision: Int = 0) {
    fun idOf(type: PackType) = if (type == PackType.SCENE) sceneId else characterId
}

data class WallpaperSettings(
    val sceneMode: Int = SceneMode.AUTO,
    val frameRate: Int = 30,
    val voice: Boolean = true,
    val motion: Boolean = true,
    val touch: Boolean = true,
    val greetings: Boolean = true,
    val idle: Int = IdleMode.CALM,
    val detail: Int = Detail.BALANCED,
    val breeze: Boolean = true,
    val music: Boolean = false,
    val musicVolume: Float = 0.6f,
    val packs: PackSelection = PackSelection(),
    val characterPositions: Map<String, CharacterPositions> = emptyMap(),
)

private val Context.wallpaperPreferences: DataStore<Preferences> by preferencesDataStore("wallpaper")

class WallpaperSettingsStore(context: Context) {
    private val preferences = context.applicationContext.wallpaperPreferences

    val settings: Flow<WallpaperSettings> = preferences.data
        .map { stored ->
            val defaults = WallpaperSettings()
            WallpaperSettings(
                sceneMode = stored[SCENE_MODE] ?: defaults.sceneMode,
                frameRate = stored[FRAME_RATE] ?: defaults.frameRate,
                voice = stored[VOICE] ?: defaults.voice,
                motion = stored[MOTION] ?: defaults.motion,
                touch = stored[TOUCH] ?: defaults.touch,
                greetings = stored[GREETINGS] ?: defaults.greetings,
                idle = stored[IDLE] ?: defaults.idle,
                detail = stored[DETAIL] ?: defaults.detail,
                breeze = stored[BREEZE] ?: defaults.breeze,
                music = stored[MUSIC] ?: defaults.music,
                musicVolume = stored[MUSIC_VOLUME] ?: defaults.musicVolume,
                packs = PackSelection(stored[SCENE_ID], stored[CHARACTER_ID], stored[LIBRARY_REVISION] ?: 0),
                characterPositions = CharacterPositions.decode(stored[CHARACTER_POSITIONS]),
            )
        }
        .distinctUntilChanged()

    suspend fun setSceneMode(value: Int) = set(SCENE_MODE, value)

    suspend fun setFrameRate(value: Int) = set(FRAME_RATE, value)

    suspend fun setVoice(value: Boolean) = set(VOICE, value)

    suspend fun setMotion(value: Boolean) = set(MOTION, value)

    suspend fun setTouch(value: Boolean) = set(TOUCH, value)

    suspend fun setGreetings(value: Boolean) = set(GREETINGS, value)

    suspend fun setIdle(value: Int) = set(IDLE, value)

    suspend fun setDetail(value: Int) = set(DETAIL, value)

    suspend fun setBreeze(value: Boolean) = set(BREEZE, value)

    suspend fun setMusic(value: Boolean) = set(MUSIC, value)

    suspend fun setMusicVolume(value: Float) = set(MUSIC_VOLUME, value)

    suspend fun setCharacterPositions(value: Map<String, CharacterPositions>) =
        set(CHARACTER_POSITIONS, CharacterPositions.encode(value))

    suspend fun selectPack(type: PackType, id: String) =
        set(if (type == PackType.SCENE) SCENE_ID else CHARACTER_ID, id)

    suspend fun markLibraryChanged() {
        preferences.edit { it[LIBRARY_REVISION] = (it[LIBRARY_REVISION] ?: 0) + 1 }
    }

    private suspend fun <T> set(key: Preferences.Key<T>, value: T) {
        preferences.edit { it[key] = value }
    }

    private companion object {
        val SCENE_MODE = intPreferencesKey("scene_mode")
        val FRAME_RATE = intPreferencesKey("frame_rate")
        val VOICE = booleanPreferencesKey("voice")
        val MOTION = booleanPreferencesKey("camera_sway")
        val TOUCH = booleanPreferencesKey("touch")
        val GREETINGS = booleanPreferencesKey("greetings")
        val IDLE = intPreferencesKey("idle")
        val DETAIL = intPreferencesKey("detail")
        val BREEZE = booleanPreferencesKey("breeze")
        val MUSIC = booleanPreferencesKey("music")
        val MUSIC_VOLUME = floatPreferencesKey("music_volume")
        val SCENE_ID = stringPreferencesKey("scene_id")
        val CHARACTER_ID = stringPreferencesKey("character_id")
        val CHARACTER_POSITIONS = stringPreferencesKey("character_positions")
        val LIBRARY_REVISION = intPreferencesKey("library_revision")
    }
}
