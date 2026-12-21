package dev.grwallpaper.render

import android.content.Context
import android.view.Surface
import com.google.android.filament.ColorGrading
import com.google.android.filament.Engine
import com.google.android.filament.EntityManager
import com.google.android.filament.LinearToneMapper
import com.google.android.filament.SwapChain
import com.google.android.filament.View
import com.google.android.filament.gltfio.AssetLoader
import com.google.android.filament.gltfio.Gltfio
import com.google.android.filament.gltfio.ResourceLoader
import dev.grwallpaper.packs.PackManifest
import dev.grwallpaper.packs.PackType
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sign

class GrRenderer(context: Context, backend: Engine.Backend = Engine.Backend.OPENGL) {
    private val engine = Engine.Builder().backend(backend).build()
    private val renderer = engine.createRenderer()
    private val colorGrading = ColorGrading.Builder().toneMapper(LinearToneMapper()).build(engine)
    private val sceneLayer = RenderLayer(engine, colorGrading)
    private val characterLayer = RenderLayer(engine, colorGrading).apply { view.blendMode = View.BlendMode.TRANSLUCENT }
    private val provider = GrMaterialProvider(engine, context.assets)
    private val assetLoader = AssetLoader(engine, provider, EntityManager.get())
    private val queue = ArrayDeque<PendingModel>()

    private var loading: LoadingModel? = null
    private var sceneModel: PackModel? = null
    private var characterModel: PackModel? = null
    private var swapChain: SwapChain? = null
    private var portrait = true
    private var lastFrameNanos = 0L
    private var stateTarget = 0f
    private var stateValue = 0f
    private var clip: ClipPlayback? = null
    private var idleTime = 0f

    var onModelReady: ((PackManifest) -> Unit)? = null

    fun load(manifest: PackManifest, model: ByteBuffer) {
        queue.removeAll { it.manifest.type == manifest.type }
        queue.addLast(PendingModel(manifest, model))
    }

    fun setSceneState(index: Int) {
        stateTarget = index.coerceIn(0, 1).toFloat()
    }

    fun setTilt(horizontalDegrees: Float, verticalDegrees: Float, scenePanDegrees: Float) {
        sceneLayer.setTilt(horizontalDegrees + scenePanDegrees, verticalDegrees)
        characterLayer.setTilt(horizontalDegrees, verticalDegrees)
    }

    fun play(animation: String) {
        val model = characterModel ?: return
        val index = model.animations.indexOf(animation)
        if (index >= 0) clip = ClipPlayback(index, model.asset.instance.animator.getAnimationDuration(index))
    }

    fun attachSurface(surface: Surface, flags: Long) {
        detachSurface()
        swapChain = engine.createSwapChain(surface, flags)
    }

    fun detachSurface() {
        swapChain?.let {
            engine.destroySwapChain(it)
            engine.flushAndWait()
        }
        swapChain = null
        lastFrameNanos = 0L
    }

    fun resize(width: Int, height: Int) {
        portrait = height > width
        sceneLayer.resize(width, height)
        characterLayer.resize(width, height)
        placeCharacter()
    }

    fun render(frameTimeNanos: Long) {
        val elapsed = if (lastFrameNanos == 0L) 0f else (frameTimeNanos - lastFrameNanos) / 1e9f
        val delta = min(elapsed, MAX_FRAME_SECONDS)
        lastFrameNanos = frameTimeNanos
        updateLoading()
        updateSceneState(delta)
        updateAnimation(delta)
        val target = swapChain ?: return
        if (renderer.beginFrame(target, frameTimeNanos)) {
            renderer.render(sceneLayer.view)
            if (characterModel != null) renderer.render(characterLayer.view)
            renderer.endFrame()
        }
    }

    fun destroy() {
        detachSurface()
        loading?.let {
            it.loader.asyncCancelLoad()
            it.loader.destroy()
            assetLoader.destroyAsset(it.model.asset)
        }
        listOfNotNull(sceneModel, characterModel).forEach(::destroyModel)
        assetLoader.destroy()
        provider.destroyMaterials()
        provider.destroy()
        engine.destroyRenderer(renderer)
        sceneLayer.destroy()
        characterLayer.destroy()
        engine.destroyColorGrading(colorGrading)
        engine.destroy()
    }

    private fun updateLoading() {
        val current = loading
        if (current != null) {
            current.loader.asyncUpdateLoad()
            if (current.loader.asyncGetLoadProgress() < 1f) return
            loading = null
            install(current.model)
            current.loader.destroy()
            return
        }
        val next = queue.removeFirstOrNull() ?: return
        if (next.manifest.type == PackType.SCENE) provider.scene = next.manifest
        val asset = checkNotNull(assetLoader.createAsset(next.data)) { "${next.manifest.name} is not a valid model" }
        val loader = ResourceLoader(engine, false)
        check(loader.asyncBeginLoad(asset)) { "${next.manifest.name} could not be loaded" }
        loading = LoadingModel(PackModel(next.manifest, asset), loader)
    }

    private fun install(model: PackModel) {
        if (model.manifest.type == PackType.SCENE) {
            sceneModel?.let(::destroyModel)
            sceneModel = model
            model.manifest.camera?.let(sceneLayer::setCamera)
            model.setSceneState(stateValue)
        } else {
            characterModel?.let(::destroyModel)
            characterModel = model
            clip = null
            idleTime = 0f
        }
        placeCharacter()
        model.addTo(engine, layerOf(model).scene)
        onModelReady?.invoke(model.manifest)
    }

    private fun destroyModel(model: PackModel) {
        model.removeFrom(layerOf(model).scene)
        assetLoader.destroyAsset(model.asset)
    }

    private fun updateSceneState(delta: Float) {
        if (stateValue == stateTarget) return
        val step = delta / STATE_FADE_SECONDS
        val remaining = stateTarget - stateValue
        stateValue = if (abs(remaining) <= step) stateTarget else stateValue + sign(remaining) * step
        sceneModel?.setSceneState(stateValue)
    }

    private fun updateAnimation(delta: Float) {
        val model = characterModel ?: return
        val animator = model.asset.instance.animator
        val idle = model.animations.indexOf(model.manifest.animations.idle)
        if (idle >= 0) {
            idleTime = (idleTime + delta) % animator.getAnimationDuration(idle).coerceAtLeast(MAX_FRAME_SECONDS)
        }
        val active = clip
        if (active != null) {
            active.time = min(active.time + delta, active.duration)
            animator.applyAnimation(active.index, active.time)
            val edge = min(active.time, active.duration - active.time)
            val weight = (edge / CLIP_FADE_SECONDS).coerceIn(0f, 1f)
            if (idle >= 0 && weight < 1f) animator.applyCrossFade(idle, idleTime, weight)
            if (active.time >= active.duration) clip = null
        } else if (idle >= 0) {
            animator.applyAnimation(idle, idleTime)
        }
        animator.updateBoneMatrices()
    }

    private fun layerOf(model: PackModel) =
        if (model.manifest.type == PackType.SCENE) sceneLayer else characterLayer

    private fun placeCharacter() {
        val character = characterModel ?: return
        val stage = sceneModel?.manifest?.stage ?: return
        val placement = character.manifest.placements.let { if (portrait) it.portrait else it.landscape }
        val override = placement.camera
        characterLayer.setCamera(
            if (override == null) {
                stage.camera
            } else {
                stage.camera.copy(
                    position = override.position,
                    forward = override.forward,
                    up = override.up,
                    fov = override.fov ?: stage.camera.fov,
                )
            },
        )
        val transforms = engine.transformManager
        transforms.setTransform(transforms.getInstance(character.asset.root), stageMatrix(stage, placement))
    }

    private class PendingModel(val manifest: PackManifest, val data: ByteBuffer)

    private class LoadingModel(val model: PackModel, val loader: ResourceLoader)

    private class ClipPlayback(val index: Int, val duration: Float, var time: Float = 0f)

    companion object {
        private const val MAX_FRAME_SECONDS = 0.1f
        private const val STATE_FADE_SECONDS = 1.2f
        private const val CLIP_FADE_SECONDS = 0.25f

        init {
            Gltfio.init()
        }
    }
}
