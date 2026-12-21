package dev.grwallpaper.wallpaper

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.display.DisplayManager
import android.view.Display
import android.view.Surface

class GyroTilt(context: Context, private val onTilt: (Float, Float) -> Unit) : SensorEventListener {
    private val sensors = context.getSystemService(SensorManager::class.java)
    private val display = context.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
    private val gyroscope = sensors.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
    private val integrator = TiltIntegrator()
    private var lastEventNanos = 0L

    fun start() {
        lastEventNanos = 0L
        gyroscope?.let { sensors.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) }
    }

    fun stop() {
        sensors.unregisterListener(this)
        integrator.reset()
        onTilt(0f, 0f)
    }

    override fun onSensorChanged(event: SensorEvent) {
        val previous = lastEventNanos
        lastEventNanos = event.timestamp
        if (previous == 0L) return
        val x = Math.toDegrees(event.values[0].toDouble()).toFloat()
        val y = Math.toDegrees(event.values[1].toDouble()).toFloat()
        val (aroundVertical, aroundHorizontal) = when (display.rotation) {
            Surface.ROTATION_90 -> x to -y
            Surface.ROTATION_180 -> -y to -x
            Surface.ROTATION_270 -> -x to y
            else -> y to x
        }
        integrator.add(aroundVertical, aroundHorizontal, (event.timestamp - previous) / 1e9f)
        onTilt(integrator.horizontal, integrator.vertical)
    }

    override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit
}
