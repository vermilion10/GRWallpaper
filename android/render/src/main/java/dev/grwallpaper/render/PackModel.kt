package dev.grwallpaper.render

import com.google.android.filament.Engine
import com.google.android.filament.Scene
import com.google.android.filament.gltfio.FilamentAsset
import dev.grwallpaper.packs.PackManifest
import dev.grwallpaper.packs.PackType

internal class PackModel(val manifest: PackManifest, val asset: FilamentAsset) {
    val animations: List<String> by lazy {
        val animator = asset.instance.animator
        List(animator.animationCount) { animator.getAnimationName(it) }
    }

    private val stateMaterials by lazy {
        asset.instance.materialInstances.filter { it.material.hasParameter(SCENE_STATE) }
    }

    fun addTo(engine: Engine, scene: Scene) {
        if (manifest.type == PackType.CHARACTER) {
            val renderables = engine.renderableManager
            asset.renderableEntities.forEach { renderables.setCulling(renderables.getInstance(it), false) }
        }
        scene.addEntities(asset.renderableEntities)
    }

    fun removeFrom(scene: Scene) = scene.removeEntities(asset.renderableEntities)

    fun setSceneState(value: Float) = stateMaterials.forEach { it.setParameter(SCENE_STATE, value) }

    private companion object {
        const val SCENE_STATE = "sceneState"
    }
}
