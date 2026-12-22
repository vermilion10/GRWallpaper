package dev.grwallpaper.render

import android.content.Context
import android.view.Surface
import com.google.android.filament.Engine
import com.google.android.filament.EntityManager
import com.google.android.filament.Fence
import com.google.android.filament.SwapChain
import com.google.android.filament.Texture
import com.google.android.filament.gltfio.AssetLoader
import com.google.android.filament.gltfio.Gltfio
import com.google.android.filament.gltfio.ResourceLoader
import dev.grwallpaper.packs.CharacterPosition
import dev.grwallpaper.packs.CharacterPositions
import dev.grwallpaper.packs.LoadedPack
import dev.grwallpaper.packs.PackCamera
import dev.grwallpaper.packs.PackManifest
import dev.grwallpaper.packs.PackPostProcess
import dev.grwallpaper.packs.PackStateSwitch
import dev.grwallpaper.packs.PackType
import kotlin.math.min

class GrRenderer(context: Context, backend: Engine.Backend = Engine.Backend.OPENGL) {
    private val engine = Engine.Builder().backend(backend).build()
    private val renderer = engine.createRenderer()
    private val sceneLayer = RenderLayer(engine)
    private val waterMirror = WaterMirror(engine, sceneLayer.scene)
    private val stageCamera = StageCamera()
    private val provider = GrMaterialProvider(engine, context.assets)
    private val postProcessor = PostProcessor(engine, provider.material("highlights"), provider.material("composite"))
    private val assetLoader = AssetLoader(engine, provider, EntityManager.get())
    private val queue = ArrayDeque<LoadedPack>()

    private val undrawn = mutableListOf<PackManifest>()
    private var firstFrame: FirstFrame? = null
    private var loading: LoadingModel? = null
    private var sceneModel: PackModel? = null
    private var characterModel: PackModel? = null
    private var swapChain: SwapChain? = null
    private var portrait = true
    private var lastFrameNanos = 0L
    private var clip: ClipPlayback? = null
    private var springs: SpringBones? = null
    private var idleTime = 0f
    private val jointWorld = FloatArray(16)

    private val stateBlend = StateBlend()

    var breeze = false
        set(value) {
            field = value
            springs?.breeze = value
        }

    var characterPositions: Map<String, CharacterPositions> = emptyMap()
        set(value) {
            if (field == value) return
            field = value
            placeCharacter()
        }

    var onModelReady: ((PackManifest) -> Unit)? = null

    fun load(pack: LoadedPack) {
        queue.removeAll { it.manifest.type == pack.manifest.type }
        queue.addLast(pack)
    }

    fun clear(type: PackType) {
        queue.removeAll { it.manifest.type == type }
        loading?.takeIf { it.model.manifest.type == type }?.let {
            loading = null
            cancel(it)
        }
        if (type == PackType.SCENE) {
            waterMirror.setSurfaces(emptyList(), PackCamera())
            sceneModel?.let(::destroyModel)
            sceneModel = null
            postProcessor.configure(PackPostProcess(), null)
        } else {
            characterModel?.let(::destroyModel)
            characterModel = null
            springs = null
            clip = null
        }
        updateLook()
    }

    fun setSceneState(index: Int, immediately: Boolean = false) {
        stateBlend.switchTo(index, immediately || sceneModel == null)
        if (immediately) {
            updateLook()
            sceneModel?.settle(stateBlend.target)
        }
    }

    fun setTilt(horizontalDegrees: Float, verticalDegrees: Float, scenePanDegrees: Float) {
        sceneLayer.setTilt(horizontalDegrees + scenePanDegrees, verticalDegrees)
        stageCamera.setTilt(horizontalDegrees, verticalDegrees)
        characterModel?.project(stageCamera)
    }

    val isReacting: Boolean get() = clip != null

    fun play(animation: String) {
        val model = characterModel ?: return
        val index = model.animations.indexOf(animation)
        if (index >= 0) clip = ClipPlayback(index, model.asset.instance.animator.getAnimationDuration(index))
    }

    fun touchesCharacter(x: Float, y: Float): Boolean {
        val instance = characterModel?.asset?.instance ?: return false
        val transforms = engine.transformManager
        val world = FloatArray(16)
        return (0 until instance.skinCount).any { skin ->
            instance.getJointsAt(skin).any { joint ->
                transforms.getWorldTransform(transforms.getInstance(joint), world)
                stageCamera.covers(world[12], world[13], world[14], TOUCH_RADIUS, x, y)
            }
        }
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
        sceneLayer.view.renderTarget = null
        postProcessor.resize(width, height)
        sceneLayer.resize(width, height, postProcessor.target)
        waterMirror.resize(width, height)
        stageCamera.resize(width, height)
        placeCharacter()
        springs?.reset()
    }

    fun render(frameTimeNanos: Long) {
        val elapsed = if (lastFrameNanos == 0L) 0f else (frameTimeNanos - lastFrameNanos) / 1e9f
        val delta = min(elapsed, MAX_FRAME_SECONDS)
        lastFrameNanos = frameTimeNanos
        updateLoading()
        reportDrawn()
        if (stateBlend.advance(delta)) updateLook()
        sceneModel?.animate(delta, stateBlend.target, sceneLayer.particleCamera)
        updateAnimation(delta)
        val target = swapChain ?: return
        if (renderer.beginFrame(target, frameTimeNanos)) {
            waterMirror.render(renderer)
            renderer.render(sceneLayer.view)
            postProcessor.render(renderer)
            renderer.endFrame()
            watchFirstFrame()
        }
    }

    fun destroy() {
        detachSurface()
        firstFrame?.let { engine.destroyFence(it.fence) }
        loading?.let(::cancel)
        listOfNotNull(sceneModel, characterModel).forEach(::destroyModel)
        waterMirror.destroy()
        postProcessor.destroy()
        assetLoader.destroy()
        provider.destroyMaterials()
        provider.destroy()
        engine.destroyRenderer(renderer)
        sceneLayer.destroy()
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
        loading = begin(queue.removeFirstOrNull() ?: return)
    }

    private fun begin(pack: LoadedPack): LoadingModel {
        val manifest = pack.manifest
        var environments = emptyList<Texture>()
        if (manifest.type == PackType.SCENE) {
            environments = manifest.states.mapNotNull { it.settings.environment }
                .map { environmentTexture(engine, pack.images.getValue(it.image), it) }
            provider.manifest = manifest
            provider.environments = environments
        }
        val emitters = pack.effects.mapIndexed { index, emitter -> ParticleEmitter(emitter, index) }
        val lut = manifest.postProcess?.lut?.let { imageTexture(engine, pack.images.getValue(it)) }
        val asset = checkNotNull(assetLoader.createAsset(pack.model)) { "${manifest.name} is not a valid model" }
        val loader = ResourceLoader(engine, false)
        check(loader.asyncBeginLoad(asset)) { "${manifest.name} could not be loaded" }
        return LoadingModel(PackModel(manifest, asset, provider.takeCreated(), environments, lut, emitters), loader)
    }

    private fun install(model: PackModel) {
        if (model.manifest.type == PackType.SCENE) {
            sceneModel?.let(::destroyModel)
            sceneModel = model
            model.manifest.camera?.let(sceneLayer::setCamera)
            waterMirror.setSurfaces(model.water, model.manifest.camera ?: PackCamera())
            stateBlend.configure(model.manifest.stateSwitch ?: PackStateSwitch(), model.turns)
            postProcessor.configure(model.manifest.postProcess ?: PackPostProcess(), model.lut)
        } else {
            characterModel?.let(::destroyModel)
            characterModel = model
            springs = model.manifest.springs?.let { SpringBones(it, model.asset, engine.transformManager) }
            springs?.breeze = breeze
            clip = null
            idleTime = 0f
        }
        updateLook()
        placeCharacter()
        springs?.reset()
        model.addTo(engine, sceneLayer.scene)
        model.settle(stateBlend.target)
        undrawn += model.manifest
    }

    private fun watchFirstFrame() {
        if (undrawn.isEmpty() || firstFrame != null) return
        firstFrame = FirstFrame(engine.createFence(), undrawn.toList())
        undrawn.clear()
    }

    private fun reportDrawn() {
        val frame = firstFrame ?: return
        if (frame.fence.wait(Fence.Mode.FLUSH, 0L) == Fence.FenceStatus.TIMEOUT_EXPIRED) return
        engine.destroyFence(frame.fence)
        firstFrame = null
        frame.models.forEach { onModelReady?.invoke(it) }
    }

    private fun cancel(pending: LoadingModel) {
        pending.loader.asyncCancelLoad()
        pending.loader.destroy()
        assetLoader.destroyAsset(pending.model.asset)
        pending.model.destroyTextures(engine)
    }

    private fun destroyModel(model: PackModel) {
        model.removeFrom(sceneLayer.scene)
        assetLoader.destroyAsset(model.asset)
        model.destroyTextures(engine)
    }

    private fun updateLook() {
        val look = SceneLook.of(sceneModel?.manifest, stateBlend.value)
        sceneModel?.apply(look)
        sceneModel?.turn(stateBlend)
        waterMirror.invalidate()
        characterModel?.apply(look)
        postProcessor.setLutRate(look.lutRate)
    }

    private fun updateAnimation(delta: Float) {
        val model = characterModel ?: return
        val animator = model.asset.instance.animator
        val idle = model.animations.indexOf(model.manifest.animations.idle)
        if (idle >= 0) {
            idleTime = (idleTime + delta) % animator.getAnimationDuration(idle).coerceAtLeast(MAX_FRAME_SECONDS)
        }
        springs?.restore()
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
        springs?.simulate(delta)
        animator.updateBoneMatrices()
        model.surfaces.forEach { it.animate(delta) }
        val transforms = engine.transformManager
        model.faces.forEach { (surface, joint) ->
            if (transforms.hasComponent(joint)) surface.face(transforms.getWorldTransform(transforms.getInstance(joint), jointWorld))
        }
    }

    private fun placeCharacter() {
        val character = characterModel ?: return
        val stage = sceneModel?.manifest?.stage ?: return
        val placement = character.manifest.placements.let { if (portrait) it.portrait else it.landscape }
        val override = placement.camera
        val position = characterPositions[character.manifest.id]?.get(portrait) ?: CharacterPosition()
        stageCamera.setLens(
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
        stageCamera.setPosition(position)
        character.project(stageCamera)
        val transforms = engine.transformManager
        transforms.setTransform(transforms.getInstance(character.asset.root), stageMatrix(stage, placement, position.turn))
    }

    private class LoadingModel(val model: PackModel, val loader: ResourceLoader)

    private class FirstFrame(val fence: Fence, val models: List<PackManifest>)

    private class ClipPlayback(val index: Int, val duration: Float, var time: Float = 0f)

    companion object {
        private const val MAX_FRAME_SECONDS = 0.1f
        private const val CLIP_FADE_SECONDS = 0.25f
        private const val TOUCH_RADIUS = 0.12f

        init {
            Gltfio.init()
        }
    }
}
