package dev.grwallpaper.wallpaper

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

data class WallpaperSettings(val sceneState: Int = 0, val frameRate: Int = 30)

private val Context.wallpaperPreferences: DataStore<Preferences> by preferencesDataStore("wallpaper")

class WallpaperSettingsStore(context: Context) {
    private val preferences = context.applicationContext.wallpaperPreferences

    val settings: Flow<WallpaperSettings> = preferences.data
        .map { stored ->
            val defaults = WallpaperSettings()
            WallpaperSettings(
                sceneState = stored[SCENE_STATE] ?: defaults.sceneState,
                frameRate = stored[FRAME_RATE] ?: defaults.frameRate,
            )
        }
        .distinctUntilChanged()

    suspend fun setSceneState(value: Int) {
        preferences.edit { it[SCENE_STATE] = value }
    }

    suspend fun setFrameRate(value: Int) {
        preferences.edit { it[FRAME_RATE] = value }
    }

    private companion object {
        val SCENE_STATE = intPreferencesKey("scene_state")
        val FRAME_RATE = intPreferencesKey("frame_rate")
    }
}
