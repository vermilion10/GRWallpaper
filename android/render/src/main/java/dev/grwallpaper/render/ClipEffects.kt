package dev.grwallpaper.render

import com.google.android.filament.Engine
import com.google.android.filament.MaterialInstance
import com.google.android.filament.Scene
import com.google.android.filament.gltfio.FilamentAsset
import dev.grwallpaper.packs.PackManifest
import kotlin.math.sqrt

internal class ClipEffects(
    emitters: List<ParticleEmitter>,
    materials: Map<String, MaterialInstance>,
    asset: FilamentAsset,
    private val engine: Engine,
) {
    private val scratch = ParticleScratch()
    private val everything = emitters.groupBy { it.animation }.map { (animation, played) ->
        val batches = played.groupBy { it.materialName }.mapNotNull { (name, group) ->
            materials[name]?.let { ParticleBatch(engine, group, it, scratch) }
        }
        Group(animation, batches, played.map { Anchor(it, it.node?.let(asset::getFirstEntityByName) ?: 0) })
    }
    private val worn = everything.filter { it.animation == PackManifest.BRACELET }
    private val groups = everything - worn.toSet()
    private val world = FloatArray(16)
    private val local = FloatArray(16)
    private val ownScale = FloatArray(3)
    private var clip: Any? = null

    val isPlaying: Boolean get() = groups.any { it.shown }

    init {
        val renderables = engine.renderableManager
        everything.flatMap { it.batches }.forEach {
            val renderable = renderables.getInstance(it.entity)
            renderables.setLayerMask(renderable, WaterMirror.ALL_LAYERS, WaterMirror.MOVING_LAYER)
            renderables.setPriority(renderable, PRIORITY)
        }
    }

    fun update(scene: Scene, playing: Any?, animation: String?, seconds: Float, camera: ParticleCamera, bracelet: Boolean) {
        worn.filter { it.shown != bracelet }.forEach { group ->
            if (bracelet) {
                group.anchors.forEach { it.emitter.start() }
                show(scene, group)
            } else {
                hide(scene, group)
            }
        }
        if (playing !== clip) {
            clip = playing
            groups.forEach { group ->
                if (playing != null && group.animation == animation) {
                    group.anchors.forEach { it.emitter.start() }
                    show(scene, group)
                } else {
                    group.anchors.forEach { it.emitter.stop() }
                    if (playing != null) hide(scene, group)
                }
            }
        }
        everything.filter { it.shown }.forEach { group ->
            group.anchors.forEach(::follow)
            group.batches.forEach { it.play(seconds, camera) }
            if (group !in worn && clip == null && group.batches.all { it.isEmpty }) hide(scene, group)
        }
    }

    fun removeFrom(scene: Scene) = everything.forEach { group ->
        hide(scene, group)
        group.batches.forEach { it.destroy() }
    }

    private fun follow(anchor: Anchor) {
        val transforms = engine.transformManager
        if (anchor.entity == 0 || !transforms.hasComponent(anchor.entity)) return
        val instance = transforms.getInstance(anchor.entity)
        transforms.getWorldTransform(instance, world)
        if (!anchor.emitter.isLocallyScaled) return anchor.emitter.follow(world, null)
        transforms.getTransform(instance, local)
        repeat(3) { axis ->
            val at = axis * 4
            ownScale[axis] = sqrt(local[at] * local[at] + local[at + 1] * local[at + 1] + local[at + 2] * local[at + 2])
        }
        anchor.emitter.follow(world, ownScale)
    }

    private fun show(scene: Scene, group: Group) {
        if (group.shown) return
        group.shown = true
        scene.addEntities(group.entities)
    }

    private fun hide(scene: Scene, group: Group) {
        if (!group.shown) return
        group.shown = false
        scene.removeEntities(group.entities)
    }

    private class Anchor(val emitter: ParticleEmitter, val entity: Int)

    private class Group(
        val animation: String?,
        val batches: List<ParticleBatch>,
        val anchors: List<Anchor>,
        var shown: Boolean = false,
    ) {
        val entities = batches.map { it.entity }.toIntArray()
    }

    private companion object {
        const val PRIORITY = 5
    }
}
