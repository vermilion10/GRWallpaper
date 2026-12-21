package dev.grwallpaper.render

import com.google.android.filament.Engine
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
) {
    val animations: List<String> by lazy {
        val animator = asset.instance.animator
        List(animator.animationCount) { animator.getAnimationName(it) }
    }

    fun addTo(engine: Engine, scene: Scene) {
        if (manifest.type == PackType.CHARACTER) {
            val renderables = engine.renderableManager
            asset.renderableEntities.forEach { renderables.setCulling(renderables.getInstance(it), false) }
        }
        scene.addEntities(asset.renderableEntities)
    }

    fun removeFrom(scene: Scene) = scene.removeEntities(asset.renderableEntities)

    fun apply(look: SceneLook) = surfaces.forEach { it.apply(look) }

    fun project(camera: StageCamera) = surfaces.forEach { it.project(camera) }

    fun animate(seconds: Float) = surfaces.forEach { it.animate(seconds) }

    fun destroyTextures(engine: Engine) = (environments + listOfNotNull(lut)).forEach(engine::destroyTexture)
}
