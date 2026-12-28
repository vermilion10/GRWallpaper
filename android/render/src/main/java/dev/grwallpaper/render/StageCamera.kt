package dev.grwallpaper.render

import android.opengl.Matrix
import dev.grwallpaper.packs.CharacterPosition
import dev.grwallpaper.packs.PackCamera
import kotlin.math.hypot
import kotlin.math.tan

internal class StageCamera {
    val clipFromWorld = FloatArray(16)
    val eye = FloatArray(3)
    val particleCamera = ParticleCamera().apply { seeEverything() }
    var near = 0.3f
        private set
    var outlineScale = 1f
        private set

    private var lens = PackCamera()
    private var position = CharacterPosition()
    private var horizontalSway = 0f
    private var verticalSway = 0f
    private var aspect = 1f
    private var width = 1
    private var height = 1

    fun setLens(settings: PackCamera) {
        lens = settings
        update()
    }

    fun setPosition(value: CharacterPosition) {
        position = value
        update()
    }

    fun setTilt(horizontalDegrees: Float, verticalDegrees: Float) {
        horizontalSway = horizontalDegrees
        verticalSway = verticalDegrees
        update()
    }

    fun resize(width: Int, height: Int) {
        this.width = width
        this.height = height
        aspect = width.toFloat() / height
        update()
    }

    fun covers(worldX: Float, worldY: Float, worldZ: Float, radius: Float, x: Float, y: Float): Boolean {
        val m = clipFromWorld
        val w = m[3] * worldX + m[7] * worldY + m[11] * worldZ + m[15]
        if (w <= near) return false
        val clipX = m[0] * worldX + m[4] * worldY + m[8] * worldZ + m[12]
        val clipY = m[1] * worldX + m[5] * worldY + m[9] * worldZ + m[13]
        val screenX = (clipX / w + 1f) * 0.5f * width
        val screenY = (1f - clipY / w) * 0.5f * height
        return hypot(screenX - x, screenY - y) <= radius * position.scale / (w * outlineScale) * height * 0.5f
    }

    private fun update() {
        val up = lens.up
        val direction = lens.sway(horizontalSway, verticalSway)
        repeat(3) { eye[it] = lens.position[it] }
        particleCamera.update(eye, direction, up.toFloatArray())
        near = lens.near
        outlineScale = tan(Math.toRadians(lens.fov / 2.0)).toFloat()
        val view = FloatArray(16)
        val projection = FloatArray(16)
        Matrix.setLookAtM(
            view, 0,
            eye[0], eye[1], eye[2],
            eye[0] + direction[0], eye[1] + direction[1], eye[2] + direction[2],
            up[0], up[1], up[2],
        )
        Matrix.perspectiveM(projection, 0, lens.fov, aspect, lens.near, lens.far)
        Matrix.multiplyMM(clipFromWorld, 0, projection, 0, view, 0)
        repeat(4) { column ->
            val row = column * 4
            val w = clipFromWorld[row + 3]
            clipFromWorld[row] = clipFromWorld[row] * position.scale + position.x * w
            clipFromWorld[row + 1] = clipFromWorld[row + 1] * position.scale + position.y * w
        }
    }
}

internal fun PackCamera.sway(horizontalDegrees: Float, verticalDegrees: Float): FloatArray {
    val upward = up.toFloatArray()
    val yaw = Math.toRadians((horizontalDegrees * gyroHorizontal).toDouble()).toFloat()
    val pitch = Math.toRadians((verticalDegrees * gyroVertical).toDouble()).toFloat()
    val yawed = rotate(forward.toFloatArray(), upward, yaw)
    return rotate(yawed, cross(yawed, upward), pitch)
}
