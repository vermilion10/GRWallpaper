package dev.grwallpaper.render

import android.content.res.AssetManager
import com.google.android.filament.Engine
import com.google.android.filament.Material
import com.google.android.filament.MaterialInstance
import com.google.android.filament.Texture
import com.google.android.filament.TextureSampler
import com.google.android.filament.gltfio.MaterialProvider
import com.google.android.filament.gltfio.MaterialProvider.MaterialKey
import dev.grwallpaper.packs.PackManifest
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.max

internal class GrMaterialProvider(
    private val engine: Engine,
    private val assets: AssetManager,
) : MaterialProvider {
    var manifest: PackManifest? = null
    var environments: List<Texture> = emptyList()

    private val materials = HashMap<String, Material>()
    private val created = ArrayList<SurfaceMaterial>()
    private val white = solidTexture(engine, 255, 255, 255)
    private val flatNormal = solidTexture(engine, 128, 128, 255)
    private val noEnvironment = blackCubemap(engine)
    private val sampler = TextureSampler(
        TextureSampler.MinFilter.LINEAR,
        TextureSampler.MagFilter.LINEAR,
        TextureSampler.WrapMode.REPEAT,
    )
    private val environmentSampler = TextureSampler(
        TextureSampler.MinFilter.LINEAR_MIPMAP_LINEAR,
        TextureSampler.MagFilter.LINEAR,
        TextureSampler.WrapMode.CLAMP_TO_EDGE,
    )

    fun takeCreated(): List<SurfaceMaterial> = created.toList().also { created.clear() }

    fun material(name: String): Material = materials.getOrPut(name) {
        val bytes = assets.open("materials/$name.filamat").use { it.readBytes() }
        val payload = ByteBuffer.allocateDirect(bytes.size)
        payload.put(bytes)
        payload.flip()
        Material.Builder().payload(payload, payload.remaining()).build(engine)
    }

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
            name == "sky" -> configureSky(instance, key)
            name == "water" -> configureWater(instance, parsed)
            name == "outline" -> configureOutline(instance, parsed)
            name.startsWith("effect") -> configureEffect(instance, parsed, key)
            name.startsWith("toon") -> configureToon(instance, parsed)
            else -> configureScene(instance, parsed)
        }
        if (name in TWO_SIDED && key.doubleSided) {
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

    override fun destroy() = listOf(white, flatNormal, noEnvironment).forEach(engine::destroyTexture)

    private fun mapUvSets(uvMap: IntArray) {
        uvMap.fill(0)
        uvMap[0] = 1
        uvMap[1] = 2
    }

    private fun materialName(key: MaterialKey, extras: MaterialExtras): String = when {
        extras.shader == "XSkybox/XAtmosphere" -> "sky"
        extras.shader.startsWith("XWater/") -> "water"
        extras.shader == "XCharacter/Outline" -> "outline"
        extras.shader == "XEffect/Effect" -> if (extras.float("_DstBlend") == 1f) "effect_add" else "effect_blend"
        "XCharacter" in extras.shader -> if (key.alphaMode == ALPHA_BLEND) "toon_blend" else "toon_opaque"
        key.alphaMode == ALPHA_BLEND -> "scene_blend"
        key.alphaMode == ALPHA_MASK -> "scene_masked"
        else -> "scene_opaque"
    }

    private fun configureTextures(instance: MaterialInstance, vararg maps: String) {
        UV_MATRICES.forEach { instance.setMatrix(it, IDENTITY) }
        instance.setParameter("normalMap", flatNormal, sampler)
        maps.forEach { instance.setParameter(it, white, sampler) }
    }

    private fun configureScene(instance: MaterialInstance, extras: MaterialExtras) {
        configureTextures(
            instance,
            "baseColorMap",
            "metallicRoughnessMap",
            "occlusionMap",
            "clearCoatMap",
            "clearCoatRoughnessMap",
        )
        val lightmaps = manifest?.lightmaps
        val environment = manifest?.states?.firstOrNull()?.settings?.environment
        val first = environments.firstOrNull() ?: noEnvironment
        val lastLevel = (environment?.levels ?: 1) - 1
        val (scaleX, scaleY, offsetX, offsetY) = extras.secondLightmapTransform
        instance.setParameter("environment0", first, environmentSampler)
        instance.setParameter("environment1", environments.getOrNull(1) ?: first, environmentSampler)
        instance.setParameter("environmentLod", (environment?.skipped ?: 0).toFloat(), lastLevel.toFloat())
        instance.setParameter("lightmapped", if (extras.lightmapped) 1f else 0f)
        instance.setParameter("rgbm", lightmaps?.scale ?: 1f, lightmaps?.exponent ?: 1f)
        instance.setParameter("secondLightmapTransform", scaleX, scaleY, offsetX, offsetY)
        instance.setParameter("occlusionAndBloom", extras.float("_AOScale", 1f), extras.float("_BloomFactor"))
        instance.setParameter("cutoff", extras.float("_Cutoff", 0.5f))
        instance.setVector("tint", ONE, -1f)
        instance.setVector("bloomTint", bloomTint(extras))
        instance.setParameter("wind", 0f, 0f, 0f, 0f)
        val wind = extras.vector("_Wind_Dir", ZERO)
        val direction = normalize(floatArrayOf(-wind[0], 0f, wind[2]))
        val scale = extras.windLimits?.get(1) ?: 1f
        instance.setVector("windDirection", FloatArray(3) { direction[it] * scale })
        created += SceneSurface(instance, extras)
    }

    private fun configureSky(instance: MaterialInstance, key: MaterialKey) {
        listOf("baseColorUvMatrix", "emissiveUvMatrix").forEach { instance.setMatrix(it, IDENTITY) }
        listOf("baseColorMap", "emissiveMap").forEach { instance.setParameter(it, white, sampler) }
        instance.setParameter("hasSky", if (key.hasBaseColorTexture) 1f else 0f)
        val local = manifest?.skyFromWorld?.takeIf { it.size == 16 } ?: IDENTITY_TRANSFORM
        val rotation = FloatArray(9) { local[it / 3 * 4 + it % 3] }
        val scale = 1f / max(rotation.maxOf(::abs), 1e-9f)
        instance.setMatrix("skyRotation", FloatArray(9) { rotation[it] * scale })
        instance.setVector("skyTranslation", FloatArray(3) { local[12 + it] * scale })
        created += SkySurface(instance)
    }

    private fun configureWater(instance: MaterialInstance, extras: MaterialExtras) {
        WATER_MATRICES.forEach { instance.setMatrix(it, IDENTITY) }
        listOf("normalMap", "metallicRoughnessMap").forEach { instance.setParameter(it, flatNormal, sampler) }
        instance.setParameter("occlusionMap", white, sampler)
        created += WaterSurface(instance, extras)
    }

    private fun configureEffect(instance: MaterialInstance, extras: MaterialExtras, key: MaterialKey) {
        EFFECT_MATRICES.forEach { instance.setMatrix(it, IDENTITY) }
        EFFECT_MAPS.forEach { instance.setParameter(it, white, sampler) }
        created += EffectSurface(instance, extras, key)
    }

    private fun configureOutline(instance: MaterialInstance, extras: MaterialExtras) {
        instance.setVector("outlineColor", extras.linearColor("_OutlineColor", ZERO), extras.float("_OutlineBloom"))
        instance.setParameter("useVertexWidth", if ("_OUTLINE_VERTEX_COLOR" in extras.keywords) 1f else 0f)
        created += OutlineSurface(instance, OUTLINE_WIDTH * extras.float("_XCharOutlineWidth", 1f))
    }

    private fun configureToon(instance: MaterialInstance, extras: MaterialExtras) {
        configureTextures(instance, "baseColorMap", "metallicRoughnessMap", "emissiveMap")
        instance.setParameter(
            "shadowThresholds",
            extras.float("_FirstShadow", 0.51f),
            extras.float("_SecondShadow", 0.51f),
        )
        instance.setVector(
            "specular",
            scaledColor(extras, "_SpecularColor", ONE, extras.float("_SpecularIntensity")),
            max(extras.float("_SpecularShiness", 10f), 0.01f),
        )
        val rimStrength = if (extras.float("IF_RIM") > 0.1f) extras.float("_RimIntensity") else 0f
        val rimMin = extras.float("_RimMin", 0.8f)
        val rimNear = extras.float("_RimDistanceMin", 8f)
        instance.setVector(
            "rimColor",
            scaledColor(extras, "_RimColor", ONE, rimStrength),
            1f - extras.float("IF_DISABLE_DISTANCE_RIM"),
        )
        instance.setParameter(
            "rimRange",
            rimMin,
            max(extras.float("_RimMax", 0.82f), rimMin + 0.005f),
            rimNear,
            max(extras.float("_RimDistanceMax", 20f), rimNear + 0.01f),
        )
        val usesRamp = extras.ramp == "_SkinRamp" && extras.float("IF_SKIN") > 0.1f
        instance.setVector(
            "skin",
            scaledColor(extras, "_SkinColor", ONE, extras.float("_SkinIntensity", 1f)),
            if (usesRamp) extras.float("_SkinRate") else 0f,
        )
        instance.setParameter("matcap", if (extras.ramp == "_MatCapTex") 1f else 0f)
        instance.setVector(
            "emission",
            scaledColor(extras, "_EmissionColor", ZERO, extras.float("_EmissionIntensity")),
            extras.float("_EmissionBloomFactor"),
        )
        instance.setParameter("bloom", extras.float("_BloomFactor"))
        instance.setVector("bloomTint", bloomTint(extras))
        created += ToonSurface(instance, extras)
    }

    private fun bloomTint(extras: MaterialExtras) =
        scaledColor(extras, "_BloomModColor", ONE, extras.float("_BloomModIntensity", 1f))

    private fun scaledColor(extras: MaterialExtras, name: String, default: FloatArray, scale: Float): FloatArray {
        val color = extras.linearColor(name, default)
        return FloatArray(3) { color[it] * scale }
    }

    private fun MaterialInstance.setMatrix(name: String, value: FloatArray) =
        setParameter(name, MaterialInstance.FloatElement.MAT3, value, 0, 1)

    private companion object {
        const val ALPHA_MASK = 1
        const val ALPHA_BLEND = 2
        const val OUTLINE_WIDTH = 0.0014f
        val IDENTITY = floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)
        val IDENTITY_TRANSFORM = List(16) { if (it % 5 == 0) 1f else 0f }
        val TWO_SIDED = setOf("scene_opaque", "scene_masked", "scene_blend", "toon_opaque", "toon_blend")
        val EFFECT_MAPS = listOf("baseColorMap", "normalMap", "metallicRoughnessMap", "emissiveMap", "occlusionMap")
        val EFFECT_MATRICES = listOf(
            "baseColorUvMatrix",
            "metallicRoughnessUvMatrix",
            "normalUvMatrix",
            "occlusionUvMatrix",
            "emissiveUvMatrix",
        )
        val WATER_MATRICES =
            listOf("baseColorUvMatrix", "metallicRoughnessUvMatrix", "normalUvMatrix", "occlusionUvMatrix")
        val UV_MATRICES = listOf(
            "baseColorUvMatrix",
            "metallicRoughnessUvMatrix",
            "normalUvMatrix",
            "occlusionUvMatrix",
            "emissiveUvMatrix",
            "clearCoatUvMatrix",
            "clearCoatRoughnessUvMatrix",
        )
    }
}
