package dev.grwallpaper.render

import com.google.android.filament.Camera
import com.google.android.filament.Engine
import com.google.android.filament.EntityManager
import com.google.android.filament.RenderTarget
import com.google.android.filament.Viewport
import dev.grwallpaper.packs.PackCamera

internal class RenderLayer(private val engine: Engine) {
    val scene = engine.createScene()
    val view = engine.createView()

    val particleCamera = ParticleCamera()

    private val cameraEntity = EntityManager.get().create()
    private val camera = engine.createCamera(cameraEntity)
    private var lens = PackCamera()
    private var horizontalSway = 0f
    private var verticalSway = 0f
    private var width = 0
    private var height = 0

    init {
        view.scene = scene
        view.camera = camera
        view.isPostProcessingEnabled = false
        view.setShadowingEnabled(false)
        view.setVisibleLayers(WaterMirror.ALL_LAYERS, WaterMirror.SCENERY_LAYER or WaterMirror.MOVING_LAYER)
    }

    fun setCamera(settings: PackCamera) {
        lens = settings
        updateView()
        updateProjection()
    }

    fun setTilt(horizontalDegrees: Float, verticalDegrees: Float) {
        horizontalSway = horizontalDegrees
        verticalSway = verticalDegrees
        updateView()
    }

    fun resize(width: Int, height: Int, target: RenderTarget?) {
        this.width = width
        this.height = height
        view.viewport = Viewport(0, 0, width, height)
        view.renderTarget = target
        updateProjection()
    }

    fun destroy() {
        engine.destroyView(view)
        engine.destroyScene(scene)
        engine.destroyCameraComponent(cameraEntity)
        EntityManager.get().destroy(cameraEntity)
    }

    private fun updateView() {
        val direction = lens.sway(horizontalSway, verticalSway)
        particleCamera.update(lens.position.toFloatArray(), direction, lens.up.toFloatArray())
        val eye = DoubleArray(3) { lens.position[it].toDouble() }
        val target = DoubleArray(3) { eye[it] + direction[it] }
        camera.lookAt(eye, target, DoubleArray(3) { lens.up[it].toDouble() })
    }

    private fun updateProjection() {
        if (width == 0 || height == 0) return
        particleCamera.project(lens.fov, width.toFloat() / height)
        camera.setProjection(
            lens.fov.toDouble(),
            width.toDouble() / height,
            lens.near.toDouble(),
            lens.far.toDouble(),
            Camera.Fov.VERTICAL,
        )
    }
}
