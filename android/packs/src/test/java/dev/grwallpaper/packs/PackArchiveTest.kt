package dev.grwallpaper.packs

import java.io.File
import java.io.FileNotFoundException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class PackArchiveTest {
    private fun pack(vararg entries: Pair<String, ByteArray>): File {
        val file = File.createTempFile("pack", ".grpack").apply { deleteOnExit() }
        ZipOutputStream(file.outputStream()).use { zip ->
            entries.forEach { (name, bytes) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        return file
    }

    @Test
    fun readsManifestAndModel() {
        val manifest = """
            {"format":2,"type":"scene","id":"1","name":"Test","model":"model.glb","unknown":true,
             "camera":{"position":[0.0,1.5,0.0],"fov":40.0},"stateSwitch":{"tiltDegrees":25.0},
             "states":[{"id":"a","name":"A","lightmapSet":0}],"music":null}
        """.trimIndent()
        PackArchive(pack("manifest.json" to manifest.toByteArray(), "model.glb" to byteArrayOf(1, 2, 3))).use { archive ->
            assertEquals(PackType.SCENE, archive.manifest.type)
            assertEquals(40f, archive.manifest.camera?.fov)
            assertEquals(listOf(0f, 1.5f, 0f), archive.manifest.camera?.position)
            assertEquals(0, archive.manifest.states.single().lightmapSet)
            val buffer = archive.readBuffer(archive.manifest.model)
            assertEquals(25f, archive.manifest.stateSwitch?.tiltDegrees)
            assertEquals(3, buffer.remaining())
            assertEquals(2.toByte(), buffer.get(1))
        }
    }

    @Test
    fun requiresTheMusicFile() {
        val manifest = """{"format":2,"type":"scene","id":"1","name":"x","model":"m",
            "music":{"file":"music.ogg","name":"Track"}}""".toByteArray()
        PackArchive(pack("manifest.json" to manifest, "m" to byteArrayOf(1))).use { archive ->
            assertEquals("Track", archive.manifest.music?.name)
            assertThrows(FileNotFoundException::class.java) { archive.requireComplete() }
        }
        PackArchive(pack("manifest.json" to manifest, "m" to byteArrayOf(1), "music.ogg" to byteArrayOf(2)))
            .use { it.requireComplete() }
    }

    @Test
    fun rejectsUnknownFormat() {
        val file = pack("manifest.json" to """{"format":99,"type":"scene","id":"1","name":"x","model":"m"}""".toByteArray())
        assertThrows(IllegalArgumentException::class.java) { PackArchive(file) }
    }

    @Test
    fun rejectsArchiveWithoutManifest() {
        assertThrows(FileNotFoundException::class.java) { PackArchive(pack("other" to byteArrayOf())) }
    }
}
