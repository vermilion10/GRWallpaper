package dev.grwallpaper.render

import android.content.Context
import android.os.Handler
import android.view.Surface
import com.google.android.filament.Engine
import com.google.android.filament.EntityManager
import com.google.android.filament.Fence
import com.google.android.filament.Material
import com.google.android.filament.Renderer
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
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

internal class StageRenderer(
    context: Context,
    private val handler: Handler,
    backend: Engine.Backend = Engine.Backend.OPENGL,
) {
    private val engine = Engine.Builder().backend(backend).build()
    private val renderer = engine.createRenderer().apply {
        clearOptions = Renderer.ClearOptions().apply { clear = true }
    }
    private val sceneLayer = RenderLayer(engine)
    private val waterMirror = WaterMirror(engine, sceneLayer.scene)
    private val stageCamera = StageCamera()
    private val provider = GrMaterialProvider(engine, context.assets)
    private val postProcessor =
        PostProcessor(engine, provider.material("highlights"), provider.material("glow"), provider.material("composite"))
    private val assetLoader = AssetLoader(engine, provider, EntityManager.get())
    private val queue = ArrayDeque<LoadedPack>()
    private var characterPack: LoadedPack? = null
    private var characterLimit = Int.MAX_VALUE

    private val undrawn = mutableListOf<PackManifest>()
    private var firstFrame: FirstFrame? = null
    private val pace = PaceMonitor()
    private var loading: LoadingModel? = null
    private var sceneModel: PackModel? = null
    @Volatile
    private var characterModel: PackModel? = null

    private var swapChain: SwapChain? = null
    private var portrait = true
    private var lastFrameNanos = 0L
    private var frameRefused = false

    @Volatile
    private var clip: ClipPlayback? = null

    private var springs: SpringBones? = null
    private var idleTime = 0f
    private var braceletTime = 0f
    private val drawnTilt = FloatArray(2)
    private val jointWorld = FloatArray(16)
    private val leash = Leash(WALK_REACH)
    private var standing = FloatArray(16)
    private val moved = FloatArray(16)

    private val stateBlend = StateBlend()
    private var width = 0
    private var height = 0
    private var restlessSeconds = SETTLE_SECONDS

    var resolutionScale = 1f
        set(value) {
            if (field == value) return
            field = value
            if (width > 0) resizeTargets()
            refreshTextures()
            wake()
        }

    var simplified = false
        set(value) {
            if (field == value) return
            field = value
            if (width > 0) resizeTargets()
            updateLook()
            wake()
        }

    var still = false
        set(value) {
            if (field == value) return
            field = value
            wake()
        }

    val needsFrame: Boolean
        get() = !still || restlessSeconds > 0f || isReacting || loading != null || queue.isNotEmpty() ||
            characterModel?.clipEffects?.isPlaying == true || undrawn.isNotEmpty() || firstFrame != null || stateBlend.isMoving

    var breeze = false
        set(value) {
            field = value
            springs?.breeze = value
            wake()
        }

    var bracelet = true
        set(value) {
            if (field == value) return
            field = value
            wake()
        }

    var characterPositions: Map<String, CharacterPositions> = emptyMap()
        set(value) {
            if (field == value) return
            field = value
            placeCharacter()
            wake()
        }

    var onModelReady: ((PackManifest) -> Unit)? = null

    var onSlow: (() -> Unit)? = null

    fun load(pack: LoadedPack) {
        queue.removeAll { it.manifest.type == pack.manifest.type }
        queue.addLast(pack)
        if (pack.manifest.type == PackType.CHARACTER) characterPack = pack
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
            characterPack = null
            springs = null
            clip = null
        }
        updateLook()
        wake()
    }

    fun setSceneState(index: Int, immediately: Boolean = false) {
        stateBlend.switchTo(index, immediately || sceneModel == null)
        if (immediately) {
            updateLook()
            sceneModel?.settle(stateBlend.target)
        }
        wake()
    }

    fun setTilt(horizontalDegrees: Float, verticalDegrees: Float, scenePanDegrees: Float) {
        val moved = abs(horizontalDegrees + scenePanDegrees - drawnTilt[0]) + abs(verticalDegrees - drawnTilt[1])
        if (still && moved < STILL_TILT_DEGREES) return
        drawnTilt[0] = horizontalDegrees + scenePanDegrees
        drawnTilt[1] = verticalDegrees
        if (still) restlessSeconds = max(restlessSeconds, TILT_SECONDS)
        sceneLayer.setTilt(horizontalDegrees + scenePanDegrees, verticalDegrees)
        stageCamera.setTilt(horizontalDegrees, verticalDegrees)
        characterModel?.project(stageCamera)
    }

    val isReacting: Boolean get() = clip != null

    val hasCharacter: Boolean get() = characterModel != null

    fun play(animation: String, speaking: Boolean = true) {
        val model = characterModel ?: return
        val index = model.animations.indexOf(animation)
        if (index < 0) return
        clip = ClipPlayback(animation, index, model.asset.instance.animator.getAnimationDuration(index), speaking)
    }

    fun stopPlaying() {
        if (clip == null) return
        clip = null
        wake()
    }

    fun wake() {
        restlessSeconds = SETTLE_SECONDS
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

    val canDraw: Boolean get() = swapChain != null && width > 0

    fun attachSurface(surface: Surface, flags: Long) {
        detachSurface()
        swapChain = engine.createSwapChain(surface, flags)
        wake()
    }

    fun detachSurface() {
        swapChain?.let {
            engine.destroySwapChain(it)
            engine.flushAndWait()
        }
        swapChain = null
        lastFrameNanos = 0L
        frameRefused = false
    }

    fun resize(width: Int, height: Int) {
        this.width = width
        this.height = height
        portrait = height > width
        resizeTargets()
        refreshTextures()
        waterMirror.resize(width, height)
        stageCamera.resize(width, height)
        placeCharacter()
        springs?.reset()
        wake()
    }

    fun render(frameTimeNanos: Long) {
        updateLoading()
        reportDrawn()
        if (!frameRefused) advance(frameTimeNanos)
        val target = swapChain ?: return
        frameRefused = !renderer.beginFrame(target, frameTimeNanos)
        if (frameRefused) return
        if (sceneModel == null) {
            postProcessor.renderBlack(renderer)
        } else {
            waterMirror.render(renderer)
            renderer.render(sceneLayer.view)
            postProcessor.render(renderer)
        }
        renderer.endFrame()
        watchFirstFrame()
        watchPace(frameTimeNanos)
    }

    private fun advance(frameTimeNanos: Long) {
        val elapsed = if (lastFrameNanos == 0L) 0f else (frameTimeNanos - lastFrameNanos) / 1e9f
        val delta = min(elapsed, MAX_FRAME_SECONDS)
        lastFrameNanos = frameTimeNanos
        restlessSeconds = max(restlessSeconds - delta, 0f)
        val sceneryDelta = if (still && !stateBlend.isMoving) 0f else delta
        if (stateBlend.advance(delta)) updateLook()
        sceneModel?.animate(sceneryDelta, stateBlend.target, sceneLayer.particleCamera)
        updateAnimation(delta)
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
            if (current.loader.asyncGetLoadProgress() < 1f || current.shadersLeft > 0) return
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
            environments = manifest.environments
                .map { environmentTexture(engine, pack.images.getValue(it.image), it) }
            provider.manifest = manifest
            provider.environments = manifest.environments.zip(environments)
        }
        val emitters = pack.effects.mapIndexed { index, emitter -> ParticleEmitter(emitter, index) }
        val lut = manifest.postProcess?.lut?.let { imageTexture(engine, pack.images.getValue(it)) }
        provider.onStage = manifest.type == PackType.CHARACTER
        val limit = if (manifest.type == PackType.CHARACTER) textureLimit().also { characterLimit = it } else Int.MAX_VALUE
        val created = withTrimmedTextures(pack.model, limit) { assetLoader.createAsset(pack.model) }
        val asset = checkNotNull(created) { "${manifest.name} is not a valid model" }
        val loader = ResourceLoader(engine, false)
        check(loader.asyncBeginLoad(asset)) { "${manifest.name} could not be loaded" }
        val pending = LoadingModel(PackModel(manifest, asset, provider.takeCreated(), environments, lut, emitters), loader)
        val variants = if (asset.instance.skinCount > 0) Material.UserVariantFilterBit.SKINNING else 0
        val shaders = provider.takeUsed()
        pending.shadersLeft = shaders.size
        shaders.forEach { it.compile(Material.CompilerPriorityQueue.HIGH, variants, handler) { pending.shadersLeft-- } }
        return pending
    }

    private fun install(model: PackModel) {
        if (model.manifest.type == PackType.SCENE) {
            sceneModel?.let(::destroyModel)
            sceneModel = model
            model.manifest.camera?.let(sceneLayer::setCamera)
            waterMirror.setSurfaces(model.mirroring, model.manifest.camera ?: PackCamera())
            stateBlend.configure(model.manifest.stateSwitch ?: PackStateSwitch(), model.turns, model.manifest.states.size)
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
        model.asset.releaseSourceData()
        wake()
        model.settle(stateBlend.target)
        frameRefused = false
        undrawn += model.manifest
    }

    private fun watchPace(frameTimeNanos: Long) {
        if (still || sceneModel == null || loading != null || queue.isNotEmpty()) pace.reset()
        else if (pace.isSlowAfter(frameTimeNanos)) onSlow?.invoke()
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
        val look = SceneLook.of(sceneModel?.manifest, stateBlend.value, simplified)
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
            val step = if (still && clip == null) 0f else delta
            idleTime = (idleTime + step) % animator.getAnimationDuration(idle).coerceAtLeast(MAX_FRAME_SECONDS)
        }
        springs?.restore()
        val active = clip
        if (active != null) {
            active.time = min(active.time + delta, active.duration)
            animator.applyAnimation(active.index, active.time)
            val edge = min(active.time, active.duration - active.time)
            val weight = (edge / CLIP_FADE_SECONDS).coerceIn(0f, 1f)
            if (idle >= 0 && weight < 1f) animator.applyCrossFade(idle, idleTime, weight)
            if (!active.speaking) model.mouth?.close()
            if (active.time >= active.duration) {
                clip = null
                wake()
            }
        } else if (idle >= 0) {
            animator.applyAnimation(idle, idleTime)
        }
        if (bracelet && model.braceletAnimation >= 0) {
            if (!still || active != null) braceletTime += delta
            braceletTime %= animator.getAnimationDuration(model.braceletAnimation).coerceAtLeast(MAX_FRAME_SECONDS)
            animator.applyAnimation(model.braceletAnimation, braceletTime)
        }
        keepInView(model, resting = active == null)
        model.props?.show(sceneLayer.scene, clip?.name ?: model.manifest.animations.idle, active?.time ?: 0f, bracelet)
        springs?.simulate(delta)
        animator.updateBoneMatrices()
        model.clipEffects?.update(sceneLayer.scene, clip, clip?.name, delta, stageCamera.particleCamera, bracelet)
        model.surfaces.forEach { it.animate(delta) }
        val transforms = engine.transformManager
        model.lamps.forEach { (light, node) ->
            if (transforms.hasComponent(node)) {
                val world = transforms.getWorldTransform(transforms.getInstance(node), jointWorld)
                model.toons.forEach { it.lightNearby(light, world, bracelet) }
            }
        }
        model.faces.forEach { (surface, joint) ->
            if (transforms.hasComponent(joint)) surface.face(transforms.getWorldTransform(transforms.getInstance(joint), jointWorld))
        }
    }

    private fun resizeTargets() {
        pace.reset()
        val scaledWidth = max((width * resolutionScale).roundToInt(), 1)
        val scaledHeight = max((height * resolutionScale).roundToInt(), 1)
        sceneLayer.view.renderTarget = null
        postProcessor.resize(scaledWidth, scaledHeight, width, height, !simplified)
        sceneLayer.resize(scaledWidth, scaledHeight, postProcessor.target)
    }

    private fun textureLimit() =
        if (width > 0 && min(width, height) * resolutionScale < LARGE_PICTURE) SMALL_TEXTURE else Int.MAX_VALUE

    private fun refreshTextures() {
        if (width == 0 || textureLimit() == characterLimit) return
        characterPack?.takeIf { characterModel != null || loading?.model?.manifest?.type == PackType.CHARACTER }?.let(::load)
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
        standing = stageMatrix(stage, placement, position.turn)
        leash.release()
        val transforms = engine.transformManager
        transforms.setTransform(transforms.getInstance(character.asset.root), standing)
    }

    private fun keepInView(model: PackModel, resting: Boolean) {
        val head = model.faces.firstOrNull()?.second ?: return
        val transforms = engine.transformManager
        if (sceneModel == null || !transforms.hasComponent(head)) return
        transforms.getWorldTransform(transforms.getInstance(head), jointWorld)
        val headX = jointWorld[12] - leash.x
        val headZ = jointWorld[14] - leash.z
        val pulled = leash.x != 0f || leash.z != 0f
        if (resting) leash.rest(headX, headZ) else leash.pull(headX, headZ)
        if (!pulled && leash.x == 0f && leash.z == 0f) return
        standing.copyInto(moved)
        moved[12] += leash.x
        moved[14] += leash.z
        transforms.setTransform(transforms.getInstance(model.asset.root), moved)
    }

    private class LoadingModel(val model: PackModel, val loader: ResourceLoader, var shadersLeft: Int = 0)

    private class FirstFrame(val fence: Fence, val models: List<PackManifest>)

    private class ClipPlayback(
        val name: String,
        val index: Int,
        val duration: Float,
        val speaking: Boolean,
        var time: Float = 0f,
    )

    companion object {
        private const val LARGE_PICTURE = 800
        private const val SMALL_TEXTURE = 1024
        private const val MAX_FRAME_SECONDS = 0.1f
        private const val CLIP_FADE_SECONDS = 0.25f
        private const val TOUCH_RADIUS = 0.12f
        private const val WALK_REACH = 0.4f
        private const val SETTLE_SECONDS = 2f
        private const val TILT_SECONDS = 0.1f
        private const val STILL_TILT_DEGREES = 0.05f

        init {
            Gltfio.init()
        }
    }
}
