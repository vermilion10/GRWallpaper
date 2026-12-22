package dev.grwallpaper.wallpaper

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

object SceneMode {
    const val AUTO = -1
}

data class WallpaperSettings(val sceneMode: Int = SceneMode.AUTO, val frameRate: Int = 30, val voice: Boolean = true)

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
            )
        }
        .distinctUntilChanged()

    suspend fun setSceneMode(value: Int) {
        preferences.edit { it[SCENE_MODE] = value }
    }

    suspend fun setFrameRate(value: Int) {
        preferences.edit { it[FRAME_RATE] = value }
    }

    suspend fun setVoice(value: Boolean) {
        preferences.edit { it[VOICE] = value }
    }

    private companion object {
        val VOICE = booleanPreferencesKey("voice")
        val SCENE_MODE = intPreferencesKey("scene_mode")
        val FRAME_RATE = intPreferencesKey("frame_rate")
    }
}
