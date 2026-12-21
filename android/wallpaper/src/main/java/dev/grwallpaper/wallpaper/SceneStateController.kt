package dev.grwallpaper.wallpaper

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.display.DisplayManager
import android.view.Display
import android.view.Surface
import dev.grwallpaper.packs.PackStateSwitch
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

class SceneStateController(
    context: Context,
    private val onState: (index: Int, immediately: Boolean) -> Unit,
) : SensorEventListener {
    private val sensors = context.getSystemService(SensorManager::class.java)
    private val display = context.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
    private val gravity =
        sensors.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private var tilt: TiltSwitch? = null
    private var mode = SceneMode.AUTO
    private var firstEventNanos = 0L
    private var started = false
    private var listening = false

    fun setRules(rules: PackStateSwitch?) {
        tilt = rules?.let(::TiltSwitch)
        apply(immediately = true)
    }

    fun setMode(value: Int) {
        if (mode == value) return
        mode = value
        tilt?.reset()
        apply(immediately = false)
    }

    fun start() {
        started = true
        updateListening()
    }

    fun stop() {
        started = false
        updateListening()
    }

    override fun onSensorChanged(event: SensorEvent) {
        val switch = tilt ?: return
        if (firstEventNanos == 0L) firstEventNanos = event.timestamp
        val (x, y, z) = event.values
        val (right, up) = when (display.rotation) {
            Surface.ROTATION_90 -> -y to x
            Surface.ROTATION_180 -> -x to -y
            Surface.ROTATION_270 -> y to -x
            else -> x to y
        }
        val roll = Math.toDegrees(atan2(right, up).toDouble()).toFloat()
        val lean = Math.toDegrees(atan2(abs(z), hypot(right, up)).toDouble()).toFloat()
        val seconds = (event.timestamp - firstEventNanos) / 1e9f
        if (switch.update(roll, lean, seconds)) onState(switch.state, false)
    }

    override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit

    private fun apply(immediately: Boolean) {
        onState(if (mode == SceneMode.AUTO) tilt?.state ?: 0 else mode, immediately)
        updateListening()
    }

    private fun updateListening() {
        val wanted = started && mode == SceneMode.AUTO && tilt != null && gravity != null
        if (wanted == listening) return
        listening = wanted
        if (wanted) {
            sensors.registerListener(this, gravity, SensorManager.SENSOR_DELAY_NORMAL)
        } else {
            sensors.unregisterListener(this)
        }
    }
}
