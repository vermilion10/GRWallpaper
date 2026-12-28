package dev.grwallpaper.render

import com.google.android.filament.Engine
import com.google.android.filament.Material
import com.google.android.filament.RenderableManager
import com.google.android.filament.Scene
import com.google.android.filament.Texture
import com.google.android.filament.gltfio.FilamentAsset
import dev.grwallpaper.packs.PackManifest
import dev.grwallpaper.packs.PackType

internal class PackModel(
    val manifest: PackManifest,
    val asset: FilamentAsset,
    val surfaces: List<SurfaceMaterial>,
    val environments: List<Texture>,
    val lut: Texture?,
    private val emitters: List<ParticleEmitter>,
) {
    private val effects = surfaces.filterIsInstance<EffectSurface>().associateBy { it.materialName }
    val faces = surfaces.filterIsInstance<ToonSurface>().mapNotNull { surface ->
        surface.facing?.let { surface to asset.getFirstEntityByName(it) }
    }
    var props: Props? = null
        private set
    var mouth: Mouth? = null
        private set
    var clipEffects: ClipEffects? = null
        private set
    private var clock: ClockHands? = null
    val mirroring = surfaces.filterIsInstance<MirroringSurface>()

    private var batches: List<ParticleBatch> = emptyList()

    val animations: List<String> by lazy {
        val animator = asset.instance.animator
        List(animator.animationCount) { animator.getAnimationName(it) }
    }

    val lamps = manifest.props.filter { it.animation == PackManifest.BRACELET }.mapNotNull { it.light }
        .map { it to asset.getFirstEntityByName(it.node) }
    val toons = surfaces.filterIsInstance<ToonSurface>()
    val braceletAnimation: Int by lazy { animations.indexOf(PackManifest.BRACELET) }

    fun addTo(engine: Engine, scene: Scene) {
        val renderables = engine.renderableManager
        if (manifest.type == PackType.CHARACTER) {
            asset.renderableEntities.forEach {
                val renderable = renderables.getInstance(it)
                renderables.setCulling(renderable, false)
                renderables.setLayerMask(renderable, WaterMirror.ALL_LAYERS, WaterMirror.MOVING_LAYER)
            }
            layerPasses(renderables)
            props = Props(manifest.props, asset, surfaces, engine)
            mouth = Mouth(asset, renderables)
        }
        if (manifest.type == PackType.SCENE && asset.instance.skinCount > 0) {
            asset.getEntitiesByPrefix(SKINNED).forEach { entity ->
                if (renderables.hasComponent(entity)) renderables.setCulling(renderables.getInstance(entity), false)
            }
            asset.instance.animator.updateBoneMatrices()
        }
        clock = ClockHands(manifest.clockHands, asset, engine.transformManager)
        val waterNames = surfaces.filterIsInstance<WaterSurface>().map { it.materialName }.toSet()
        asset.renderableEntities.map(renderables::getInstance).filter { renderable ->
            (0 until renderables.getPrimitiveCount(renderable)).any {
                renderables.getMaterialInstanceAt(renderable, it).name in waterNames
            }
        }.forEach { renderables.setPriority(it, WATER_PRIORITY) }
        val hidden = props?.entities.orEmpty()
        scene.addEntities(asset.renderableEntities.filter { it !in hidden }.toIntArray())
        val materials = asset.instance.materialInstances.associateBy { it.name }
        val scratch = ParticleScratch()
        emitters.forEach { materials[it.materialName]?.setCullingMode(Material.CullingMode.NONE) }
        val worn = manifest.props.filter { it.animation == PackManifest.BRACELET }.flatMap { it.materials } +
            emitters.filter { it.animation == PackManifest.BRACELET }.map { it.materialName }
        worn.forEach { effects[it]?.glowFully() }
        val (played, constant) = emitters.partition { it.animation != null }
        if (played.isNotEmpty()) clipEffects = ClipEffects(played, materials, asset, engine)
        batches = constant.groupBy { it.materialName }.mapNotNull { (name, group) ->
            materials[name]?.let { ParticleBatch(engine, group, it, scratch) }
        }
        batches.forEach {
            renderables.setLayerMask(renderables.getInstance(it.entity), WaterMirror.ALL_LAYERS, WaterMirror.MOVING_LAYER)
        }
        scene.addEntities(batches.map { it.entity }.toIntArray())
    }

    private fun layerPasses(renderables: RenderableManager) {
        val orders = surfaces.filterIsInstance<ToonSurface>().mapNotNull { surface -> surface.drawOrder?.let { surface.materialName to it } }.toMap()
        val worn = manifest.props.filter { it.animation == PackManifest.BRACELET }.flatMap { it.materials }.toSet()
        asset.renderableEntities.map(renderables::getInstance).forEach { renderable ->
            val names = List(renderables.getPrimitiveCount(renderable)) { renderables.getMaterialInstanceAt(renderable, it).name }
            val first = names.mapNotNull(orders::get).maxOrNull()
            names.forEachIndexed { index, name ->
                val pass = if (name.endsWith(GLOW_PASS)) 2 else if (name.endsWith(LATER_PASS)) 1 else 0
                if (first != null) {
                    val order = orders[name]?.takeIf { pass == 0 } ?: first
                    renderables.setBlendOrderAt(renderable, index, order * PASSES + pass)
                    renderables.setGlobalBlendOrderEnabledAt(renderable, index, true)
                } else if (pass > 0) {
                    renderables.setBlendOrderAt(renderable, index, pass)
                }
            }
            if (names.any(worn::contains)) renderables.setPriority(renderable, WORN_PRIORITY)
        }
    }

    fun removeFrom(scene: Scene) {
        scene.removeEntities(asset.renderableEntities)
        scene.removeEntities(batches.map { it.entity }.toIntArray())
        batches.forEach { it.destroy() }
        clipEffects?.removeFrom(scene)
        clipEffects = null
        batches = emptyList()
    }

    fun apply(look: SceneLook) = surfaces.forEach { it.apply(look) }

    fun project(camera: StageCamera) = surfaces.forEach { it.project(camera) }

    val turns by lazy { "switch0" in animations }

    private val motions by lazy {
        if (manifest.type == PackType.SCENE) SceneMotion.listOf(animations, asset.instance.animator::getAnimationDuration) else emptyList()
    }

    fun turn(blend: StateBlend) {
        if (!turns) return
        val animator = asset.instance.animator
        val index = animations.indexOf(if (blend.turning) "switch${1 - blend.target}" else "switch${blend.target}")
        if (index < 0) return
        val time = if (blend.turning) blend.elapsed else 0f
        animator.applyAnimation(index, minOf(time, animator.getAnimationDuration(index)))
    }

    fun settle(state: Int) = batches.forEach { it.settle(state) }

    fun animate(seconds: Float, state: Int, camera: ParticleCamera) {
        surfaces.forEach { it.animate(seconds) }
        val moved = motions.count { motion ->
            motion.advance(seconds, state).also { if (it) asset.instance.animator.applyAnimation(motion.index, motion.time) }
        }
        if (moved > 0 && asset.instance.skinCount > 0) asset.instance.animator.updateBoneMatrices()
        clock?.update()
        batches.forEach { if (effects[it.materialName]?.visible != false) it.update(seconds, state, camera) }
    }

    fun destroyTextures(engine: Engine) = (environments + listOfNotNull(lut)).forEach(engine::destroyTexture)

    private companion object {
        const val WATER_PRIORITY = 3
        const val WORN_PRIORITY = 5
        const val PASSES = 4
        const val SKINNED = "skinned"
        const val LATER_PASS = "Pass"
        const val GLOW_PASS = "Glow"
    }
}
