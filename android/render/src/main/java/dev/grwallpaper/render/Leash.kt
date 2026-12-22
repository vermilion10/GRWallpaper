package dev.grwallpaper.render

import kotlin.math.sqrt
import kotlin.math.tanh

internal class Leash(private val reach: Float) {
    private val home = FloatArray(2)
    private var anchored = false

    var x = 0f
        private set
    var z = 0f
        private set

    fun release() {
        anchored = false
        x = 0f
        z = 0f
    }

    fun rest(headX: Float, headZ: Float) {
        home[0] = headX
        home[1] = headZ
        anchored = true
        x = 0f
        z = 0f
    }

    fun pull(headX: Float, headZ: Float) {
        if (!anchored) return rest(headX, headZ)
        val walkedX = headX - home[0]
        val walkedZ = headZ - home[1]
        val distance = sqrt(walkedX * walkedX + walkedZ * walkedZ)
        val excess = if (distance > 0f) reach * tanh(distance / reach) / distance - 1f else 0f
        x = walkedX * excess
        z = walkedZ * excess
    }
}
