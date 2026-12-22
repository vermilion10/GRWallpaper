package dev.grwallpaper.render

import com.google.android.filament.RenderableManager
import com.google.android.filament.gltfio.FilamentAsset

internal class Mouth(asset: FilamentAsset, private val renderables: RenderableManager) {
    private val shapes = asset.renderableEntities.flatMap { entity ->
        runsOf(asset.getMorphTargetNames(entity).map { "mouth" in it }).map { (start, count) ->
            Shapes(entity, start, FloatArray(count))
        }
    }

    fun close() = shapes.forEach {
        renderables.setMorphWeights(renderables.getInstance(it.entity), it.closed, it.offset)
    }

    private class Shapes(val entity: Int, val offset: Int, val closed: FloatArray)
}

internal fun runsOf(flags: List<Boolean>): List<Pair<Int, Int>> {
    val runs = mutableListOf<Pair<Int, Int>>()
    var start = -1
    (flags + false).forEachIndexed { index, set ->
        if (set && start < 0) start = index
        if (!set && start >= 0) {
            runs += start to index - start
            start = -1
        }
    }
    return runs
}
