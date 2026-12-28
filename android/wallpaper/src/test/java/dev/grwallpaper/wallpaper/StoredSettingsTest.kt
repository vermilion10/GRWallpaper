package dev.grwallpaper.wallpaper

import androidx.datastore.preferences.core.mutablePreferencesOf
import org.junit.Assert.assertEquals
import org.junit.Test

class StoredSettingsTest {
    private val stored = mutablePreferencesOf(
        StoredSettings.SCENE_ID to "first",
        StoredSettings.CHARACTER_ID to "someone",
        StoredSettings.SHARED_SCENE_MODE to 1,
    )

    @Test
    fun `picks stay in the app until they are applied`() {
        StoredSettings.apply(stored)
        stored[StoredSettings.SCENE_ID] = "second"
        StoredSettings.setSceneMode(stored, "first", 0)

        assertEquals("second", StoredSettings.draft(stored).packs.sceneId)
        assertEquals("first", StoredSettings.applied(stored).packs.sceneId)
        assertEquals(1, StoredSettings.applied(stored).sceneMode("first"))

        StoredSettings.apply(stored)
        assertEquals(StoredSettings.draft(stored), StoredSettings.applied(stored))
    }

    @Test
    fun `the bracelet shows until it is turned off`() {
        assertEquals(true, StoredSettings.applied(stored).bracelet)
        stored[StoredSettings.BRACELET] = false
        assertEquals(false, StoredSettings.applied(stored).bracelet)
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

    @Test
    fun `each scene keeps its own state`() {
        StoredSettings.setSceneMode(stored, "second", 0)

        val settings = StoredSettings.draft(stored)
        assertEquals(1, settings.sceneMode("first"))
        assertEquals(0, settings.sceneMode("second"))
        assertEquals(SceneMode.AUTO, settings.sceneMode("third"))
    }

    @Test
    fun `the state once shared by all scenes stays with the chosen scene`() {
        assertEquals(1, StoredSettings.draft(stored).sceneMode("first"))
        assertEquals(SceneMode.AUTO, StoredSettings.draft(stored).sceneMode("second"))
    }
}
