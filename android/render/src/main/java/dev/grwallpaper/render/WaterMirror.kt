package dev.grwallpaper.render

import com.google.android.filament.Engine
import com.google.android.filament.EntityManager
import com.google.android.filament.RenderTarget
import com.google.android.filament.Renderer
import com.google.android.filament.Scene
import com.google.android.filament.Texture
import com.google.android.filament.TextureSampler
import com.google.android.filament.Viewport
import dev.grwallpaper.packs.PackCamera

internal class WaterMirror(private val engine: Engine, scene: Scene) {
    private val cameraEntity = EntityManager.get().create()
    private val camera = engine.createCamera(cameraEntity)
    private val view = engine.createView()
    private val placeholder = solidTexture(engine, 0, 0, 0)
    private val sampler = TextureSampler(
        TextureSampler.MinFilter.LINEAR,
        TextureSampler.MagFilter.LINEAR,
        TextureSampler.WrapMode.CLAMP_TO_EDGE,
    )
    private var surfaces: List<MirroringSurface> = emptyList()
    private var lens = PackCamera()
    private var aspect = 1f
    private var projection: MirrorProjection? = null
    private var targets: MirrorTargets? = null
    private var drawn: DrawnMirror? = null
    private var stale = true

    init {
        view.scene = scene
        view.camera = camera
        view.isPostProcessingEnabled = false
        view.setShadowingEnabled(false)
        view.viewport = Viewport(0, 0, MIRROR_WIDTH, MIRROR_HEIGHT)
        view.setVisibleLayers(ALL_LAYERS, SCENERY_LAYER)
    }

    fun setSurfaces(mirroring: List<MirroringSurface>, settings: PackCamera) {
        surfaces = mirroring
        lens = settings
        mirroring.forEach { it.hideMirror(placeholder, sampler) }
        update()
    }

    fun resize(width: Int, height: Int) {
        aspect = width.toFloat() / height
        update()
    }

    fun invalidate() {
        stale = true
    }

    fun render(renderer: Renderer) {
        drawn?.let { mirror ->
            surfaces.filter { it.mirrorPlane != null }.forEach { it.showMirror(mirror.map, sampler, mirror.clipFromWorld) }
        }
        drawn = null
        val current = projection ?: return
        val buffers = targets ?: return
        if (!stale) return
        val (map, target) = buffers.next()
        view.renderTarget = target
        renderer.render(view)
        drawn = DrawnMirror(map, current.clipFromWorld)
        stale = false
    }

    fun destroy() {
        release()
        engine.destroyView(view)
        engine.destroyCameraComponent(cameraEntity)
        EntityManager.get().destroy(cameraEntity)
        engine.destroyTexture(placeholder)
    }

    private fun update() {
        val plane = surfaces.firstNotNullOfOrNull { it.mirrorPlane }
        if (plane == null) {
            release()
            return
        }
        val next = MirrorProjection(lens, aspect, plane)
        projection = next
        if (targets == null) targets = MirrorTargets(engine)
        camera.lookAt(next.eye, DoubleArray(3) { next.eye[it] + next.direction[it] }, next.up)
        camera.setCustomProjection(next.clippedProjection, next.projection, next.near, next.far)
        stale = true
    }

    private fun release() {
        projection = null
        drawn = null
        view.renderTarget = null
        targets?.destroy(engine)
        targets = null
    }

    companion object {
        const val ALL_LAYERS = 0xFF
        const val SCENERY_LAYER = 0x1
        const val MOVING_LAYER = 0x2
    }
}

private const val MIRROR_WIDTH = 1024
private const val MIRROR_HEIGHT = 512

private class DrawnMirror(val map: Texture, val clipFromWorld: FloatArray)

private class MirrorTargets(engine: Engine) {
    private val depth = attachment(engine, Texture.InternalFormat.DEPTH32F, Texture.Usage.DEPTH_ATTACHMENT)
    private val maps = List(2) {
        attachment(engine, Texture.InternalFormat.R11F_G11F_B10F, Texture.Usage.COLOR_ATTACHMENT)
    }
    private val targets = maps.map {
        RenderTarget.Builder()
            .texture(RenderTarget.AttachmentPoint.COLOR, it)
            .texture(RenderTarget.AttachmentPoint.DEPTH, depth)
            .build(engine)
    }
    private var index = 0

    fun next(): Pair<Texture, RenderTarget> {
        index = 1 - index
        return maps[index] to targets[index]
    }

    fun destroy(engine: Engine) {
        targets.forEach(engine::destroyRenderTarget)
        maps.forEach(engine::destroyTexture)
        engine.destroyTexture(depth)
    }

    private fun attachment(engine: Engine, format: Texture.InternalFormat, usage: Int): Texture = Texture.Builder()
        .width(MIRROR_WIDTH)
        .height(MIRROR_HEIGHT)
        .levels(1)
        .sampler(Texture.Sampler.SAMPLER_2D)
        .format(format)
        .usage(usage or Texture.Usage.SAMPLEABLE)
        .build(engine)
}
