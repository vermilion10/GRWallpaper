package dev.grwallpaper.packs

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PackLibraryTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val library by lazy { PackLibrary(folder.root) }

    private fun pack(id: String, name: String = "Test", type: String = "scene", withModel: Boolean = true, extra: String = ""): ByteArray {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            zip.putNextEntry(ZipEntry("manifest.json"))
            zip.write("""{"format":2,"type":"$type","id":"$id","name":"$name","model":"model.glb"$extra}""".toByteArray())
            if (withModel) {
                zip.putNextEntry(ZipEntry("model.glb"))
                zip.write(1)
            }
        }
        return bytes.toByteArray()
    }

    private fun import(bytes: ByteArray) = library.import(ByteArrayInputStream(bytes))

    @Test
    fun importsAndReplacesPacks() {
        File(folder.root, "copied.grpack").writeBytes(pack("1", "Old"))
        import(pack("1", "New"))
        import(pack("2"))
        assertEquals(listOf("New", "Test"), library.list().map { it.manifest.name })
        assertEquals(setOf("scene-1.grpack", "scene-2.grpack"), folder.root.list()?.toSet())
    }

    @Test
    fun keepsUnsafeIdsInsideTheLibrary() {
        import(pack("../../evil"))
        assertEquals(listOf("scene-______evil.grpack"), folder.root.list()?.toList())
    }

    @Test
    fun rejectsBrokenPacksWithoutLeftovers() {
        assertThrows(FileNotFoundException::class.java) { import(pack("1", withModel = false)) }
        assertThrows(ZipException::class.java) { import("not a pack".toByteArray()) }
        assertEquals(0, folder.root.list()?.size)
    }

    @Test
    fun choosesTheSelectedPackOrTheFirst() {
        import(pack("1"))
        import(pack("2"))
        val entries = library.list()
        assertEquals("2", entries.choose(PackType.SCENE, "2")?.manifest?.id)
        assertEquals("1", entries.choose(PackType.SCENE, "gone")?.manifest?.id)
        assertNull(entries.choose(PackType.CHARACTER, "1"))
    }

    @Test
    fun fallsBackToACoatingOfTheSameAssistant() {
        import(pack("0", type = "character"))
        import(pack("7-1", type = "character", extra = ""","coating":{"group":"7","name":"Generic"}"""))
        val entries = library.list()
        assertEquals("7-1", entries.choose(PackType.CHARACTER, "7")?.manifest?.id)
        assertEquals("0", entries.choose(PackType.CHARACTER, "8")?.manifest?.id)
    }
}
