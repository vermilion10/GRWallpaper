package dev.grwallpaper.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleaseTest {
    private fun release(tag: String, url: String = "https://github.com/a/b/releases/download/x/App.apk", extra: String = "") = """
        {"tag_name":"$tag","published_at":"2026-12-24T03:59:00Z","body":"Notes","draft":false,"prerelease":false,"id":1,
         "assets":[{"name":"notes.txt","browser_download_url":"https://github.com/x","size":1},
                   {"name":"App.apk","browser_download_url":"$url","size":42,"digest":"sha256:ab12"}]$extra}
    """

    @Test
    fun `reads version, date, notes and apk`() {
        val release = Release.parse("[${release("v0.2.0")}]").single()
        assertEquals("0.2.0", release.version)
        assertEquals("2026-12-24", release.date)
        assertEquals("Notes", release.notes)
        assertEquals(42L, release.apk?.size)
        assertEquals("ab12", release.apk?.sha256)
    }

    @Test
    fun `skips drafts and prereleases`() {
        val draft = release("v2").replace("\"draft\":false", "\"draft\":true")
        val preview = release("v3").replace("\"prerelease\":false", "\"prerelease\":true")
        assertEquals(listOf("1"), Release.parse("[$draft,$preview,${release("v1")}]").map { it.version })
    }

    @Test
    fun `ignores downloads from other hosts`() {
        assertNull(Release.parse("[${release("v1", url = "https://github.com.example.org/App.apk")}]").single().apk)
    }

    @Test
    fun `compares versions by number`() {
        assertTrue(Release.isNewer("0.10.0", "0.9.0"))
        assertTrue(Release.isNewer("0.2", "0.1.9"))
        assertFalse(Release.isNewer("0.1.0", "0.1.0"))
        assertFalse(Release.isNewer("0.1", "0.1.0"))
        assertFalse(Release.isNewer("0.1.0", "0.2.0"))
    }

    @Test
    fun `turns notes into plain lines`() {
        assertEquals(
            listOf(NoteLine.Heading("New"), NoteLine.Bullet("Read the guide"), NoteLine.Plain("Bold text")),
            noteLines("## New\r\n\r\n- Read [the guide](https://example.org)\n**Bold** text"),
        )
    }
}
