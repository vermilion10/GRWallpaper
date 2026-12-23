package dev.grwallpaper.wallpaper

import androidx.datastore.preferences.core.mutablePreferencesOf
import org.junit.Assert.assertEquals
import org.junit.Test

class StoredSettingsTest {
    private val stored = mutablePreferencesOf(
        StoredSettings.SCENE_ID to "first",
        StoredSettings.CHARACTER_ID to "someone",
        StoredSettings.SCENE_MODE to 1,
    )

    @Test
    fun `picks stay in the app until they are applied`() {
        StoredSettings.apply(stored)
        stored[StoredSettings.SCENE_ID] = "second"
        stored[StoredSettings.SCENE_MODE] = 0

        assertEquals("second", StoredSettings.draft(stored).packs.sceneId)
        assertEquals("first", StoredSettings.applied(stored).packs.sceneId)
        assertEquals(1, StoredSettings.applied(stored).sceneMode)

        StoredSettings.apply(stored)
        assertEquals(StoredSettings.draft(stored), StoredSettings.applied(stored))
    }

    @Test
    fun `wallpaper follows the app before anything is applied`() {
        assertEquals("first", StoredSettings.applied(stored).packs.sceneId)
    }

    @Test
    fun `an applied choice is not replaced when it is kept`() {
        StoredSettings.keepApplied(stored)
        stored[StoredSettings.SCENE_ID] = "second"
        StoredSettings.keepApplied(stored)

        assertEquals("first", StoredSettings.applied(stored).packs.sceneId)
    }

    @Test
    fun `other settings reach the wallpaper directly`() {
        StoredSettings.apply(stored)
        stored[StoredSettings.FRAME_RATE] = 60

        assertEquals(60, StoredSettings.applied(stored).frameRate)
    }

    @Test
    fun `clearing a choice clears it when applied`() {
        StoredSettings.apply(stored)
        stored.remove(StoredSettings.CHARACTER_ID)
        StoredSettings.apply(stored)

        assertEquals(null, StoredSettings.applied(stored).packs.characterId)
    }
}
