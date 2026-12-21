package dev.grwallpaper.render

import com.google.android.filament.Camera
import com.google.android.filament.ColorGrading
import com.google.android.filament.Engine
import com.google.android.filament.EntityManager
import com.google.android.filament.View
import com.google.android.filament.Viewport
import dev.grwallpaper.packs.PackCamera

internal class RenderLayer(private val engine: Engine, colorGrading: ColorGrading) {
    val scene = engine.createScene()
    val view = engine.createView()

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
        view.colorGrading = colorGrading
        view.setShadowingEnabled(false)
        view.antiAliasing = View.AntiAliasing.FXAA
        view.dithering = View.Dithering.TEMPORAL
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

    fun resize(width: Int, height: Int) {
        this.width = width
        this.height = height
        view.viewport = Viewport(0, 0, width, height)
        updateProjection()
    }

    fun destroy() {
        engine.destroyView(view)
        engine.destroyScene(scene)
        engine.destroyCameraComponent(cameraEntity)
        EntityManager.get().destroy(cameraEntity)
    }

    private fun updateView() {
        val forward = lens.forward.toFloatArray()
        val up = lens.up.toFloatArray()
        val yaw = Math.toRadians((horizontalSway * lens.gyroHorizontal).toDouble()).toFloat()
        val pitch = Math.toRadians((verticalSway * lens.gyroVertical).toDouble()).toFloat()
        val yawed = rotate(forward, up, yaw)
        val right = cross(yawed, up)
        val direction = rotate(yawed, right, pitch)
        val eye = DoubleArray(3) { lens.position[it].toDouble() }
        val target = DoubleArray(3) { eye[it] + direction[it] }
        camera.lookAt(eye, target, DoubleArray(3) { up[it].toDouble() })
    }

    private fun updateProjection() {
        if (width == 0 || height == 0) return
        camera.setProjection(
            lens.fov.toDouble(),
            width.toDouble() / height,
            lens.near.toDouble(),
            lens.far.toDouble(),
            Camera.Fov.VERTICAL,
        )
    }
}
