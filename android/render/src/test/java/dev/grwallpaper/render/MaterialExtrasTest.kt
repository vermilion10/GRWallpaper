package dev.grwallpaper.render

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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

    private fun layer(queue: Int, depth: Int, keyword: String) = MaterialExtras.parse(
        """{"renderQueue":$queue,"keywords":["$keyword"],"floats":{"_ZWrite":$depth}}""",
    )

    @Test
    fun layersThatWriteDepthFollowTheOrderOfTheirPack() {
        val ice = layer(3001, 1, "_ALPHABLEND_ON").drawOrder
        val fade = layer(3118, 1, "_ALPHABLEND_ON").drawOrder
        assertTrue(ice != null && fade != null && ice < fade)
    }

    @Test
    fun baseLayersComeBeforeTheLayersOnTopOfThem() {
        val base = layer(2000, 1, "_ALPHABLEND_ON").drawOrder
        val top = layer(3000, 1, "_ALPHABLEND_ON").drawOrder
        assertTrue(base != null && top != null && base < top)
    }

    @Test
    fun otherSurfacesHaveNoFixedOrder() {
        assertNull(layer(3001, 0, "_ALPHABLEND_ON").drawOrder)
        assertNull(layer(3020, 1, "_PBR").drawOrder)
        assertNull(MaterialExtras.parse("""{"keywords":["_ALPHABLEND_ON"],"floats":{"_ZWrite":1}}""").drawOrder)
    }

    @Test
    fun outlineIsCutOnlyWhenItsPackSaysSo() {
        assertEquals(0.1f, MaterialExtras.parse("""{"shader":"XCharacter/Outline","cutout":0.1}""").cutout!!, 0f)
        assertNull(MaterialExtras.parse("""{"shader":"XCharacter/Outline"}""").cutout)
    }

    @Test
    fun insideOfClothIsRecognised() {
        fun cloth(cull: String) = MaterialExtras.parse("""{"shader":"XCharacter/Char","floats":{$cull}}""").showsOnlyInside
        assertTrue(cloth(""""_Cull":1"""))
        assertFalse(cloth(""""_Cull":2"""))
        assertFalse(cloth(""""_Cull":0"""))
        assertFalse(cloth(""))
    }

    @Test
    fun innerLayerKeepsItsTransform() {
        val extras = MaterialExtras.parse("""{"innerLayer":true,"textureTransforms":{"_ADDParallaxTex":[4,2,0.6,0]}}""")
        assertTrue(extras.hasInnerLayer)
        assertArrayEquals(floatArrayOf(4f, 2f, 0.6f, 0f), extras.innerLayerTransform, 0f)
        assertFalse(MaterialExtras.parse("{}").hasInnerLayer)
    }
}
