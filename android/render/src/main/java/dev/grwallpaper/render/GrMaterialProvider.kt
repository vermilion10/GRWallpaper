package dev.grwallpaper.render

import android.content.res.AssetManager
import com.google.android.filament.Engine
import com.google.android.filament.Material
import com.google.android.filament.MaterialInstance
import com.google.android.filament.Texture
import com.google.android.filament.TextureSampler
import com.google.android.filament.gltfio.MaterialProvider
import com.google.android.filament.gltfio.MaterialProvider.MaterialKey
import dev.grwallpaper.packs.PackLighting
import dev.grwallpaper.packs.PackManifest
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.min

internal class GrMaterialProvider(private val engine: Engine, private val assets: AssetManager) : MaterialProvider {
    var scene: PackManifest? = null

    private val materials = HashMap<String, Material>()
    private val white = solidTexture(255, 255, 255)
    private val flatNormal = solidTexture(128, 128, 255)
    private val sampler = TextureSampler(
        TextureSampler.MinFilter.LINEAR,
        TextureSampler.MagFilter.LINEAR,
        TextureSampler.WrapMode.REPEAT,
    )

    override fun createMaterialInstance(
        key: MaterialKey,
        uvMap: IntArray,
        label: String?,
        extras: String?,
    ): MaterialInstance {
        mapUvSets(uvMap)
        val parsed = MaterialExtras.parse(extras)
        val name = materialName(key, parsed)
        val instance = material(name).createInstance(label ?: name)
        when {
            name == "sky" -> configureSky(instance)
            name == "outline" -> configureOutline(instance, parsed)
            name.startsWith("toon") -> configureToon(instance, parsed)
            else -> configureScene(instance, parsed)
        }
        if (name != "sky" && name != "outline" && key.doubleSided) {
            instance.setDoubleSided(true)
            instance.setCullingMode(Material.CullingMode.NONE)
        }
        return instance
    }

    override fun getMaterial(key: MaterialKey, uvMap: IntArray, label: String?): Material {
        mapUvSets(uvMap)
        return material(materialName(key, MaterialExtras.parse(null)))
    }

    override fun getMaterials(): Array<Material> = materials.values.toTypedArray()

    override fun needsDummyData(attribute: Int) = true

    override fun destroyMaterials() {
        materials.values.forEach(engine::destroyMaterial)
        materials.clear()
    }

    override fun destroy() {
        engine.destroyTexture(white)
        engine.destroyTexture(flatNormal)
    }

    private fun mapUvSets(uvMap: IntArray) {
        uvMap.fill(0)
        uvMap[0] = 1
        uvMap[1] = 2
    }

    private fun materialName(key: MaterialKey, extras: MaterialExtras): String = when {
        extras.shader == "XSkybox/XAtmosphere" -> "sky"
        extras.shader == "XCharacter/Outline" -> "outline"
        "XCharacter" in extras.shader -> if (key.alphaMode == ALPHA_BLEND) "toon_blend" else "toon_opaque"
        key.alphaMode == ALPHA_BLEND -> "scene_blend"
        key.alphaMode == ALPHA_MASK -> "scene_masked"
        else -> "scene_opaque"
    }

    private fun material(name: String) = materials.getOrPut(name) {
        val bytes = assets.open("materials/$name.filamat").use { it.readBytes() }
        val payload = ByteBuffer.allocateDirect(bytes.size)
        payload.put(bytes)
        payload.flip()
        Material.Builder().payload(payload, payload.remaining()).build(engine)
    }

    private fun configureTextures(instance: MaterialInstance, vararg maps: String) {
        UV_MATRICES.forEach { instance.setParameter(it, MaterialInstance.FloatElement.MAT3, IDENTITY, 0, 1) }
        instance.setParameter("normalMap", flatNormal, sampler)
        maps.forEach { instance.setParameter(it, white, sampler) }
    }

    private fun configureScene(instance: MaterialInstance, extras: MaterialExtras) {
        configureTextures(instance, "baseColorMap", "metallicRoughnessMap", "emissiveMap", "occlusionMap", "clearCoatMap")
        val lighting = scene?.lighting ?: PackLighting()
        val lightmaps = scene?.lightmaps
        instance.setParameter("lightmapped", if (extras.lightmapped) 1f else 0f)
        instance.setParameter("rgbm", lightmaps?.scale ?: 1f, lightmaps?.exponent ?: 1f)
        val (scaleX, scaleY, offsetX, offsetY) = extras.secondLightmapTransform
        instance.setParameter("secondLightmapTransform", scaleX, scaleY, offsetX, offsetY)
        instance.setParameter("sceneState", 0f)
        instance.setVector("lightDirection", lighting.lightDirection.toFloatArray())
        instance.setVector("lightColor", lighting.lightColor.linear(lighting.lightIntensity))
        instance.setVector("ambientColor", lighting.ambientColor.linear(lighting.ambientIntensity))
        configureFog(instance)
    }

    private fun configureFog(instance: MaterialInstance) {
        val distance = scene?.fog?.distance
        val height = scene?.fog?.height
        val far = distance?.color?.linear() ?: BLACK
        val low = height?.color?.linear() ?: BLACK
        val start = distance?.start ?: 0f
        val end = distance?.end ?: 0f
        val top = height?.start ?: 0f
        val bottom = height?.end ?: 0f
        instance.setParameter("distanceFogColor", far[0], far[1], far[2], distance?.intensity ?: 0f)
        instance.setParameter("distanceFogRange", start, inverse(end - start))
        instance.setParameter("heightFogColor", low[0], low[1], low[2], height?.intensity ?: 0f)
        instance.setParameter("heightFogRange", top, inverse(top - bottom), height?.distanceImpact ?: 0f)
    }

    private fun configureSky(instance: MaterialInstance) {
        instance.setVector("horizonColor", scene?.fog?.height?.color?.linear() ?: WHITE)
        instance.setVector("zenithColor", scene?.lighting?.ambientColor?.linear() ?: WHITE)
    }

    private fun configureOutline(instance: MaterialInstance, extras: MaterialExtras) {
        instance.setVector("outlineColor", extras.linearColor("_OutlineColor", BLACK))
        instance.setParameter("outlineWidth", OUTLINE_WIDTH * extras.float("_XCharOutlineWidth", 1f))
        instance.setParameter("useVertexWidth", if ("_OUTLINE_VERTEX_COLOR" in extras.keywords) 1f else 0f)
    }

    private fun configureToon(instance: MaterialInstance, extras: MaterialExtras) {
        configureTextures(instance, "baseColorMap", "metallicRoughnessMap", "emissiveMap")
        val lighting = scene?.lighting ?: PackLighting()
        instance.setVector("firstShadowColor", extras.linearColor("_FirstShadowColor", WHITE))
        instance.setVector("secondShadowColor", extras.linearColor("_SecondShadowColor", WHITE))
        instance.setParameter(
            "shadowParams",
            extras.float("_FirstShadow", 0.51f),
            extras.float("_SecondShadow", 0.51f),
            0f,
            if ("_VERTEX_COLOR" in extras.keywords) 1f else 0f,
        )
        val specular = extras.linearColor("_SpecularColor", WHITE)
        val specularStrength = min(extras.float("_SpecularIntensity", 0f), MAX_SPECULAR)
        instance.setParameter(
            "specularColor",
            specular[0] * specularStrength,
            specular[1] * specularStrength,
            specular[2] * specularStrength,
            max(extras.float("_SpecularShiness", 10f), 1f),
        )
        val rim = extras.linearColor("_RimColor", WHITE)
        val rimStrength = if (extras.float("IF_RIM", 0f) > 0f) extras.float("_RimIntensity", 0f) else 0f
        val rimMin = extras.float("_RimMin", 0.8f)
        instance.setParameter("rimColor", rim[0], rim[1], rim[2], rimStrength)
        instance.setParameter("rimRange", rimMin, max(extras.float("_RimMax", 0.82f), rimMin + 0.01f))
        instance.setParameter(
            "rampParams",
            if (extras.ramp == "_SkinRamp") extras.float("_SkinRate", 0f) else 0f,
            if (extras.ramp == "_MatCapTex") 1f else 0f,
        )
        instance.setVector("characterLight", lighting.characterLightColor.linear(lighting.characterLightIntensity))
        instance.setVector("lightDirection", lighting.lightDirection.toFloatArray())
    }

    private fun solidTexture(red: Int, green: Int, blue: Int): Texture {
        val pixel = ByteBuffer.allocateDirect(4)
        intArrayOf(red, green, blue, 255).forEach { pixel.put(it.toByte()) }
        pixel.flip()
        return Texture.Builder()
            .width(1)
            .height(1)
            .levels(1)
            .format(Texture.InternalFormat.RGBA8)
            .sampler(Texture.Sampler.SAMPLER_2D)
            .build(engine)
            .apply { setImage(engine, 0, Texture.PixelBufferDescriptor(pixel, Texture.Format.RGBA, Texture.Type.UBYTE)) }
    }

    private fun MaterialInstance.setVector(name: String, value: FloatArray) =
        setParameter(name, value[0], value[1], value[2])

    private fun inverse(value: Float) = if (value == 0f) 0f else 1f / value

    private companion object {
        const val ALPHA_MASK = 1
        const val ALPHA_BLEND = 2
        const val OUTLINE_WIDTH = 0.0014f
        const val MAX_SPECULAR = 1.5f
        val BLACK = floatArrayOf(0f, 0f, 0f)
        val WHITE = floatArrayOf(1f, 1f, 1f)
        val IDENTITY = floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)
        val UV_MATRICES = listOf(
            "baseColorUvMatrix",
            "metallicRoughnessUvMatrix",
            "normalUvMatrix",
            "occlusionUvMatrix",
            "emissiveUvMatrix",
            "clearCoatUvMatrix",
        )
    }
}
