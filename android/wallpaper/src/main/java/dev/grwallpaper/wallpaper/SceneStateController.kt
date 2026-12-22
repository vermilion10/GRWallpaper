package dev.grwallpaper.wallpaper

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.Surface
import dev.grwallpaper.packs.PackClock
import dev.grwallpaper.packs.PackStateSwitch
import java.time.LocalTime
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
    private val handler = Handler(Looper.getMainLooper())
    private val clockCheck = Runnable { followClock(immediately = false) }
    private var clock: PackClock? = null
    private var tilt: TiltSwitch? = null
    private var mode = SceneMode.AUTO
    var tiltEnabled = true
        set(value) {
            if (field == value) return
            field = value
            tilt?.reset()
            apply(immediately = false)
        }

    private var firstEventNanos = 0L
    private var started = false
    private var listening = false

    fun setRules(rules: PackStateSwitch?) {
        clock = rules?.clock
        tilt = rules?.takeIf { it.clock == null }?.let(::TiltSwitch)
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
        followClock(immediately = true)
    }

    fun stop() {
        started = false
        updateListening()
        handler.removeCallbacks(clockCheck)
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
        onState(if (mode == SceneMode.AUTO) clockState() ?: tilt?.state ?: 0 else mode, immediately)
        updateListening()
        scheduleClock()
    }

    private fun clockState() = clock?.stateAt(LocalTime.now().hour)

    private fun followClock(immediately: Boolean) {
        val state = clockState()
        if (mode == SceneMode.AUTO && state != null) onState(state, immediately)
        scheduleClock()
    }

    private fun scheduleClock() {
        handler.removeCallbacks(clockCheck)
        if (started && mode == SceneMode.AUTO && clock != null) handler.postDelayed(clockCheck, CLOCK_CHECK_MILLIS)
    }

    private fun updateListening() {
        val wanted = started && mode == SceneMode.AUTO && tiltEnabled && tilt != null && gravity != null
        if (wanted == listening) return
        listening = wanted
        if (wanted) {
            sensors.registerListener(this, gravity, SensorManager.SENSOR_DELAY_NORMAL)
        } else {
            sensors.unregisterListener(this)
        }
    }

    private companion object {
        const val CLOCK_CHECK_MILLIS = 30_000L
    }
}
