package dev.grwallpaper.render

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MaterialExtrasTest {
    private fun effect(source: Int, destination: Int, depth: Int, mask: Int) = MaterialExtras.parse(
        """{"shader":"XEffect/Effect","floats":{"_SrcBlend":$source,"_DstBlend":$destination,"_ZWrite":$depth,"_ColorMask":$mask}}""",
    )

    @Test
    fun effectSurfaceThatReplacesWhatIsBehindItIsSolid() = assertTrue(effect(1, 0, 1, 14).isSolidEffect)

    @Test
    fun blendedAndAddedSurfacesAreNotSolid() {
        assertFalse(effect(5, 10, 1, 14).isSolidEffect)
        assertFalse(effect(5, 1, 0, 14).isSolidEffect)
    }

    @Test
    fun particlesAreNotSolid() = assertFalse(effect(1, 0, 1, 15).isSolidEffect)

    @Test
    fun effectWithoutBlendSettingsIsNotSolid() =
        assertFalse(MaterialExtras.parse("""{"shader":"XEffect/Effect"}""").isSolidEffect)

    @Test
    fun characterEffectsKeepTheirTextureTransforms() {
        val extras = MaterialExtras.parse("""{"shader":"XEffect/Effect","textureTransforms":{"_SecondTex":[4,4,0,0.5]}}""")
        assertArrayEquals(floatArrayOf(4f, 4f, 0f, 0.5f), extras.transform("_SecondTex"), 0f)
    }

    @Test
    fun ownTransformsComeFirst() {
        val extras = MaterialExtras.parse(
            """{"shader":"XEffect/Effect","transforms":{"_MainTex":[2,2,0,0]},"textureTransforms":{"_MainTex":[4,4,0,0]}}""",
        )
        assertArrayEquals(floatArrayOf(2f, 2f, 0f, 0f), extras.transform("_MainTex"), 0f)
    }
}
