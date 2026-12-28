package dev.grwallpaper.render

import android.content.res.AssetManager
import com.google.android.filament.Engine
import com.google.android.filament.Material
import com.google.android.filament.MaterialInstance
import com.google.android.filament.Texture
import com.google.android.filament.TextureSampler
import com.google.android.filament.gltfio.MaterialProvider
import com.google.android.filament.gltfio.MaterialProvider.MaterialKey
import dev.grwallpaper.packs.PackEnvironment
import dev.grwallpaper.packs.PackManifest
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.max

internal class GrMaterialProvider(
    private val engine: Engine,
    private val assets: AssetManager,
) : MaterialProvider {
    var manifest: PackManifest? = null
    var environments: List<Pair<PackEnvironment, Texture>> = emptyList()

    private val materials = HashMap<String, Material>()
    private val created = ArrayList<SurfaceMaterial>()
    private val used = LinkedHashSet<Material>()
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

    var onStage = false

    fun takeCreated(): List<SurfaceMaterial> = created.toList().also { created.clear() }

    fun takeUsed(): List<Material> = used.toList().also { used.clear() }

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
        val instance = material(name).also(used::add).createInstance(label ?: name)
        when {
            name == "sky" -> configureSky(instance, key)
            name == "water" -> configureWater(instance, parsed)
            name == "planet" -> configurePlanet(instance, parsed)
            name == "halo" -> created += HaloSurface(instance, parsed)
            name == "spectrum" -> created += SpectrumSurface(instance, parsed)
            name.startsWith("outline") -> configureOutline(instance, parsed)
            name.startsWith("glowmask") -> configureGlowMask(instance, parsed)
            name == "prop" || name == "spectral" -> configureProp(instance, parsed, name == "spectral")
            name.startsWith("effect") -> configureEffect(instance, parsed, key)
            name == "sparkle" -> configureSparkle(instance, parsed)
            name.startsWith("toon") -> configureToon(instance, parsed, key)
            else -> configureScene(instance, parsed)
        }
        if (key.doubleSided && (name.startsWith("scene") || name.startsWith("toon"))) {
            if (name.startsWith("toon")) instance.setDoubleSided(true)
            instance.setCullingMode(Material.CullingMode.NONE)
        } else if (parsed.showsOnlyInside && name.startsWith("toon")) {
            instance.setDoubleSided(true)
            instance.setCullingMode(Material.CullingMode.FRONT)
        } else if (name.startsWith("effect") && parsed.float("_CullMode") == CULLS_FRONT) {
            instance.setCullingMode(Material.CullingMode.FRONT)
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

    private fun materialName(key: MaterialKey, extras: MaterialExtras): String {
        val name = baseMaterialName(key, extras)
        val keepsGlow = extras.float("_ColorMask", ALL_CHANNELS) != ALL_CHANNELS
        return if (keepsGlow && (name.endsWith("_blend") || name.endsWith("_add"))) "${name}_quiet" else name
    }

    private fun baseMaterialName(key: MaterialKey, extras: MaterialExtras): String = when {
        extras.isProp -> if (extras.shader == "XEffect/Effect") "spectral" else "prop"
        extras.shader == "XSkybox/XAtmosphere" -> "sky"
        extras.shader.startsWith("XWater/") -> "water"
        extras.shader == "XPlanet/XPlanet" -> "planet"
        extras.shader == "XPlanet/XPlanetAtmosphere" -> "halo"
        extras.shader == "XAudioSpectrum/Bars" -> "spectrum"
        extras.shader == "XCharacter/Outline" -> if (extras.cutout != null) "outline_cut" else "outline"
        extras.shader == "XTransparentBloomModify" -> if (extras.float("_DstBlend") == ONE_MINUS_SOURCE_ALPHA) "glowmask_over" else "glowmask"
        extras.shader == "XEffect/Effect" -> {
            val family = if (extras.rimmed) "effect_rim" else if (onStage) "effect_stage" else "effect"
            when {
                family == "effect_stage" && extras.isSolidEffect -> "effect_stage_solid"
                extras.float("_DstBlend") == 1f -> "${family}_add"
                else -> "${family}_blend"
            }
        }
        extras.shader == "XCharacter/CharacterSparkle" -> "sparkle"
        "XCharacter" in extras.shader -> {
            val variant = if (extras.hasInnerLayer) "toon_inner" else if (extras.isDetailedCharacter) "toon_detailed" else "toon"
            when {
                key.alphaMode == ALPHA_BLEND -> "${variant}_blend"
                CLIP_KEYWORD in extras.keywords -> "${variant}_masked"
                else -> "${variant}_opaque"
            }
        }
        extras.layers == 2 -> "scene_two_layers"
        extras.layers == 4 -> "scene_four_layers"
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
            "emissiveMap",
        )
        val lightmaps = manifest?.lightmaps
        val ownReflections = manifest?.reflections?.size ?: 0
        val shared = environments.dropLast(ownReflections)
        val own = extras.reflection?.let { environments.takeLast(ownReflections)[it] }
        val first = own ?: shared.firstOrNull()
        val second = own ?: shared.getOrNull(1) ?: first
        val lastLevel = (first?.first?.levels ?: 1) - 1
        val (scaleX, scaleY, offsetX, offsetY) = extras.secondLightmapTransform
        instance.setParameter("environment0", first?.second ?: noEnvironment, environmentSampler)
        instance.setParameter("environment1", second?.second ?: noEnvironment, environmentSampler)
        instance.setParameter("environmentLod", (first?.first?.skipped ?: 0).toFloat(), lastLevel.toFloat())
        instance.setParameter("lightmapped", if (extras.lightmapped) 1f else 0f)
        instance.setParameter("rgbm", lightmaps?.scale ?: 1f, lightmaps?.exponent ?: 1f, MOBILE_LIGHTMAP_LIMIT)
        instance.setParameter("secondLightmapTransform", scaleX, scaleY, offsetX, offsetY)
        instance.setParameter("occlusionAndBloom", extras.float("_AOScale", 1f), extras.float("_BloomFactor"))
        instance.setParameter("cutoff", extras.float("_Cutoff", 0.5f))
        if (extras.layers > 0) {
            instance.setVector("tint", extras.linearColor("_Color", ONE), extras.alpha("_Color", 0f))
        } else {
            instance.setVector("tint", ONE, -1f)
        }
        val tilings = List(4) { extras.transform("_Splat$it")[0] }
        instance.setParameter("layerTiling", tilings[0], tilings[1], tilings[2], tilings[3])
        instance.setVector4("layerMask", extras.layerMask)
        instance.setParameter("glowWrite", if (extras.float("_ColorMask", ALL_CHANNELS) == ALL_CHANNELS) 1f else 0f)
        instance.setVector("bloomTint", bloomTint(extras))
        instance.setParameter("wind", 0f, 0f, 0f, 0f)
        instance.setParameter("snow", 0f, 0f, 0f, 0f)
        instance.setParameter("emissionPicture", if (extras.hasEmissionPicture) 1f else 0f)
        instance.setVector4("emissionFlow", extras.transform(EMISSION_PICTURE))
        instance.setParameter(
            "film",
            extras.float("_ThinFlim_LightSpan"),
            extras.float("_ThinFlim_LightOffset"),
            extras.float("_ThinFlim_Saturation"),
            extras.float("_ThinFlim_Birghness"),
        )
        instance.setParameter("filmRange", extras.float("_ThinFlim_ValidRange"))
        instance.setParameter("softHighlight", extras.float("_SpecularRange"))
        instance.setParameter("floorMirror", 0f, 0f, 0f)
        instance.setParameter("mirrorMap", white, sampler)
        instance.setParameter("snowOnSurface", if ("_XSNOW_MASK" in extras.keywords) 1f else 0f)
        instance.setVector4("snowTransform", extras.vector("_SnowMaskST", floatArrayOf(1f, 1f, 0f, 0f)))
        val snowDrift = extras.vector("_SnowWorldUvOffset", FloatArray(4))
        instance.setParameter("snowWorldScale", snowDrift[0], snowDrift[1])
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

    private fun configurePlanet(instance: MaterialInstance, extras: MaterialExtras) {
        listOf("baseColorUvMatrix", "metallicRoughnessUvMatrix", "occlusionUvMatrix")
            .forEach { instance.setMatrix(it, IDENTITY) }
        listOf("baseColorMap", "metallicRoughnessMap", "occlusionMap").forEach { instance.setParameter(it, white, sampler) }
        created += PlanetSurface(instance, extras)
    }

    private fun configureEffect(instance: MaterialInstance, extras: MaterialExtras, key: MaterialKey) {
        EFFECT_MATRICES.forEach { instance.setMatrix(it, IDENTITY) }
        EFFECT_MAPS.forEach { instance.setParameter(it, white, sampler) }
        if (extras.isSolidEffect && onStage && !extras.rimmed) instance.setDepthWrite(true)
        created += EffectSurface(instance, extras, key, staged = onStage && !extras.rimmed)
    }

    private fun configureProp(instance: MaterialInstance, extras: MaterialExtras, spectral: Boolean) {
        instance.setMatrix("baseColorUvMatrix", IDENTITY)
        instance.setParameter("baseColorMap", white, sampler)
        created += if (spectral) SpectralSurface(instance, extras) else PropSurface(instance, extras)
    }

    private fun configureGlowMask(instance: MaterialInstance, extras: MaterialExtras) {
        instance.setMatrix("baseColorUvMatrix", IDENTITY)
        instance.setParameter("baseColorMap", white, sampler)
        created += GlowMaskSurface(instance, extras)
    }

    private fun configureOutline(instance: MaterialInstance, extras: MaterialExtras) {
        instance.setMatrix("baseColorUvMatrix", IDENTITY)
        instance.setParameter("baseColorMap", white, sampler)
        instance.setParameter("cutoff", extras.cutout ?: 0f)
        instance.setVector("outlineColor", extras.linearColor("_OutlineColor", ZERO), extras.float("_OutlineBloom"))
        instance.setParameter("useVertexWidth", if ("_OUTLINE_VERTEX_COLOR" in extras.keywords) 1f else 0f)
        instance.setParameter("setBack", 0.5f * extras.float("_XOutlineZMaxOffset") * extras.float("_XOutlineDitanceScale") - extras.float("_XOutlineZOffset"))
        created += OutlineSurface(instance, OUTLINE_WIDTH * extras.float("_XCharOutlineWidth", 1f))
    }

    private fun configureSparkle(instance: MaterialInstance, extras: MaterialExtras) {
        listOf("baseColorUvMatrix", "metallicRoughnessUvMatrix").forEach { instance.setMatrix(it, IDENTITY) }
        listOf("baseColorMap", "metallicRoughnessMap").forEach { instance.setParameter(it, white, sampler) }
        created += SparkleSurface(instance, extras)
    }

    private fun configureDetails(instance: MaterialInstance, extras: MaterialExtras, key: MaterialKey) {
        fun use(keyword: String) = if (keyword in extras.keywords) 1f else 0f
        fun flag(name: String) = if (extras.float(name) > 0.1f) 1f else 0f
        val skinChannels = use("_MUTLI_CHANEL_SKIN") > 0f
        val intensities = extras.vector("_MutliSkinIntensity", FULL)
        val rates = extras.vector("_MutliSkinRate", FULL)
        instance.setChannels("skinChannels") { channel ->
            val color = extras.linearColor(if (skinChannels) "_SkinColor${channel + 1}" else "_SkinColor", ONE)
            val intensity = if (skinChannels) intensities[channel] else extras.float("_SkinIntensity", 1f)
            val rate = if (skinChannels) rates[channel] else extras.float("_SkinRate")
            floatArrayOf(color[0] * intensity, color[1] * intensity, color[2] * intensity, rate * flag("IF_SKIN"))
        }
        instance.setParameter(
            "softness",
            if (flag("IF_SMOOTH_SHADOW") > 0f) extras.float("_SmoothFactor") else 0f,
            max(extras.float("_SpecularSmoothFactor"), 0.0001f),
            if (flag("IF_SPECULAR_SHADOW_INTENSITY") > 0f) extras.float("_SpecularShadowIntensity", 1f) else 1f,
            extras.float("IF_MAIN_ALPHA_FOR_SHADOWMASK"),
        )
        instance.setParameter(
            "channelUse",
            use("_MASK_UV2"),
            if (extras.overlay == "detail") 2f else use("_ALBEDO_DETAIL"),
            use("_MUTLI_CHANEL_SKIN"),
            use("_MUTLI_CHANEL_SHADOW_COLOR"),
        )
        instance.setParameter(
            "vertexUse",
            use("_SKIN_VERTEX_COLOR"),
            use("_VERTEX_COLOR"),
            use("_SHADOW_OBJECT_SPACE_NORMAL_MAP"),
            extras.float("IF_SHADOW_OBJECT_SPACE_NORMAL_MAP_Y"),
        )
        instance.setParameter(
            "metal",
            extras.float("_MetallicMapScale", 1f),
            extras.float("_RoughnessMapScale", 1f),
            extras.float("_AOScale", 1f),
            extras.float("_PBRRate", 1f) * use("_PBR"),
        )
        instance.setVector(
            "metalSpecular",
            extras.linearColor("_PBRSpecularColor", ONE),
            extras.float("_PBRSpecularIntensity", 1f),
        )
        instance.setVector(
            "reflection",
            scaledColor(extras, "_CubemapColor", ONE, extras.float("_CubemapIntensity", 1f)),
            if (key.hasClearCoatTexture) use("_PBR") else 0f,
        )
        instance.setParameter(
            "matcapShape",
            when {
                extras.overlay == "matcap" -> 2f
                key.hasClearCoatTexture -> use("_USE_MATCAP")
                else -> 0f
            },
            extras.float("_MatCapYScale", 1f),
            extras.float("_MatcapMask"),
            extras.float("_MapCapShadowStrength"),
        )
        val fades = extras.fadesAtEdges && "_CHARACTER_DISSOLUTION" in extras.keywords
        val fadeEnd = extras.float("_CharacterDissolutionThreshold", 0.5f) * (1f + extras.float("_CharacterDissolutionSoftness"))
        instance.setVector4("fadeWeights", extras.fadeWeights)
        instance.setVector4("fadeShape", extras.fadeShape)
        instance.setParameter(
            "fadeUse",
            fadeEnd - max(extras.float("_CharacterDissolutionSoftness"), 1e-4f),
            if (fades) fadeEnd else 0f,
            extras.fadeMix ?: 1f,
            AVERAGE_NOISE * (1f + extras.vector("_CharacterDissolutionNoiseParam", FloatArray(4))[2]),
        )
        instance.setParameter(
            "matcapBlend",
            if (extras.overlay == "matcap") flag("IF_USE_MATCAP_ALPHA") else 0f,
            extras.float("_MatCapIntensity", 1f),
            if (extras.float("_MapCapAlphaUseMask") > 0.5f) 1f else 0f,
        )
        instance.setParameter(
            "placement",
            if (extras.channelsInColor) 1f else 0f,
            use("_CHARACTER_DISSOLUTION_UV3"),
            if (extras.hasInnerLayer) 1f else 0f,
        )
        if (extras.hasInnerLayer) configureInnerLayer(instance, extras)
        instance.setVector("faceAhead", floatArrayOf(0f, 1f, 0f))
        instance.setVector("faceSide", floatArrayOf(0f, 0f, 1f))
    }

    private fun configureInnerLayer(instance: MaterialInstance, extras: MaterialExtras) {
        fun flag(name: String) = if (extras.float(name) > 0.1f) 1f else 0f
        val scale = extras.vector("_ParallaxScale", FloatArray(4))
        val heightInLayer = flag("IF_PARALLAX_TEX_ALPHA_FOR_HEIGHT")
        instance.setParameter("parallaxScale", scale[0], scale[1], scale[2], extras.float("_ParallaxMaskStep", 0.5f))
        instance.setVector4("parallaxTransform", extras.innerLayerTransform)
        instance.setVector(
            "parallaxFront",
            scaledColor(extras, "_ADDParallaxColor1", ONE, extras.alpha("_ADDParallaxColor1", 0f)),
            extras.float("_ParallaxAttenuationPow"),
        )
        instance.setVector(
            "parallaxBack",
            scaledColor(extras, "_ADDParallaxColor2", ONE, extras.alpha("_ADDParallaxColor2", 0f)),
            max(extras.float("_ParallaxAttenuationSmoothness", 0.01f), 1e-4f),
        )
        instance.setParameter(
            "parallaxUse",
            flag("IF_MAIN_ALPHA_FOR_PARALLAX_MASK"),
            if (flag("IF_MAIN_ALPHA_FOR_HEIGHT") > 0f) 1f else heightInLayer * 2f,
            if (heightInLayer > 0f) 0f else flag("IF_USE_ADD_PARALLAX_TEX_ALPHA"),
            flag("IF_ONEMINUS_PARALLAX_MASK"),
        )
    }

    private fun configureToon(instance: MaterialInstance, extras: MaterialExtras, key: MaterialKey) {
        configureTextures(
            instance,
            "baseColorMap",
            "metallicRoughnessMap",
            "emissiveMap",
            "occlusionMap",
            "clearCoatMap",
            "clearCoatRoughnessMap",
            "sheenColorMap",
        )
        if (extras.isDetailedCharacter) {
            configureDetails(instance, extras, key)
        } else {
            instance.setParameter(
                "matcapShape",
                0f,
                extras.float("_MatCapYScale", 1f),
                extras.float("_MatcapMask"),
                extras.float("_MapCapShadowStrength"),
            )
        }
        instance.setParameter("cutoff", if (CLIP_KEYWORD in extras.keywords) extras.float("_Cutoff", 0.5f) else INVISIBLE)
        if (key.alphaMode == ALPHA_BLEND) instance.setDepthWrite(extras.float("_ZWrite") > 0.5f)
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
        instance.setParameter("matcap", if (extras.ramp == "_MatCapTex") extras.float("_MatCapIntensity", 1f) else 0f)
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
        const val AVERAGE_NOISE = 0.5f
        const val ALPHA_BLEND = 2
        const val EMISSION_PICTURE = "_EmissionTex"
        const val CLIP_KEYWORD = "_ALPHACLIP"
        const val INVISIBLE = 0.004f
        const val OUTLINE_WIDTH = 0.0014f
        const val MOBILE_LIGHTMAP_LIMIT = 4.594793f
        val IDENTITY = floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)
        val FULL = floatArrayOf(1f, 1f, 1f, 1f)
        val IDENTITY_TRANSFORM = List(16) { if (it % 5 == 0) 1f else 0f }
        const val ALL_CHANNELS = 15f
        const val CULLS_FRONT = 1f
        const val ONE_MINUS_SOURCE_ALPHA = 10f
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
