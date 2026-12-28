package dev.grwallpaper.render

import com.google.android.filament.Engine
import com.google.android.filament.Scene
import com.google.android.filament.gltfio.FilamentAsset
import dev.grwallpaper.packs.PackManifest
import dev.grwallpaper.packs.PackProp

internal class Props(source: List<PackProp>, asset: FilamentAsset, surfaces: List<SurfaceMaterial>, engine: Engine) {
    private val items = source.map { prop ->
        val renderables = engine.renderableManager
        val entities = asset.renderableEntities.filter { entity ->
            val renderable = renderables.getInstance(entity)
            (0 until renderables.getPrimitiveCount(renderable)).any {
                renderables.getMaterialInstanceAt(renderable, it).name in prop.materials
            }
        }
        val fading = surfaces.filterIsInstance<SpectralSurface>().filter { it.materialName in prop.materials }
        Item(prop.animation, entities.toIntArray(), fading, FadeCurve(prop.fade))
    }

    val entities: Set<Int> = items.flatMap { it.entities.toList() }.toSet()

    fun show(scene: Scene, animation: String?, seconds: Float, bracelet: Boolean) {
        val (visible, hidden) = items.partition {
            if (it.animation == PackManifest.BRACELET) bracelet else it.animation == animation && it.fade.at(seconds).first > 0f
        }
        hidden.filter { it.shown }.forEach {
            it.shown = false
            scene.removeEntities(it.entities)
        }
        visible.forEach { item ->
            val (presence, rim) = item.fade.at(seconds)
            item.surfaces.forEach { it.fade(presence, rim) }
            if (item.shown) return@forEach
            item.shown = true
            scene.addEntities(item.entities)
        }
    }

    private class Item(
        val animation: String,
        val entities: IntArray,
        val surfaces: List<SpectralSurface>,
        val fade: FadeCurve,
        var shown: Boolean = false,
    )
}

class FadeCurve(private val keys: List<List<Float>>) {
    fun at(seconds: Float): Pair<Float, Float> {
        if (keys.isEmpty()) return 1f to 1f
        val next = keys.indexOfFirst { it[0] > seconds }
        if (next < 0) return keys.last().let { it[1] to it[2] }
        if (next == 0) return keys.first().let { it[1] to it[2] }
        val from = keys[next - 1]
        val to = keys[next]
        val progress = (seconds - from[0]) / (to[0] - from[0])
        return lerp(from[1], to[1], progress) to lerp(from[2], to[2], progress)
    }
}
