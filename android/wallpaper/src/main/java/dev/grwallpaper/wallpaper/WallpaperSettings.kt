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

data class PackSelection(val sceneId: String? = null, val characterId: String? = null, val revision: Int = 0) {
    fun idOf(type: PackType) = if (type == PackType.SCENE) sceneId else characterId
}

data class WallpaperSettings(
    val sceneMode: Int = SceneMode.AUTO,
    val frameRate: Int = 30,
    val voice: Boolean = true,
    val cameraSway: Boolean = true,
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
                cameraSway = stored[CAMERA_SWAY] ?: defaults.cameraSway,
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

    suspend fun setCameraSway(value: Boolean) = set(CAMERA_SWAY, value)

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
        val CAMERA_SWAY = booleanPreferencesKey("camera_sway")
        val BREEZE = booleanPreferencesKey("breeze")
        val MUSIC = booleanPreferencesKey("music")
        val MUSIC_VOLUME = floatPreferencesKey("music_volume")
        val SCENE_ID = stringPreferencesKey("scene_id")
        val CHARACTER_ID = stringPreferencesKey("character_id")
        val CHARACTER_POSITIONS = stringPreferencesKey("character_positions")
        val LIBRARY_REVISION = intPreferencesKey("library_revision")
    }
}
