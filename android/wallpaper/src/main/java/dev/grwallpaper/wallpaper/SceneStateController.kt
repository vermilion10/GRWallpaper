package dev.grwallpaper.wallpaper

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.display.DisplayManager
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.Surface
import dev.grwallpaper.packs.PackBattery
import dev.grwallpaper.packs.PackClock
import dev.grwallpaper.packs.PackStateSwitch
import java.time.LocalTime
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

class SceneStateController(
    private val context: Context,
    private val onState: (index: Int, immediately: Boolean) -> Unit,
) : SensorEventListener {
    private val sensors = context.getSystemService(SensorManager::class.java)
    private val display = context.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
    private val gravity =
        sensors.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val handler = Handler(Looper.getMainLooper())
    private val clockCheck = Runnable { followClock(immediately = false) }
    private val batteryChanges = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val state = readBattery(intent)
            if (state == batteryState) return
            batteryState = state
            if (mode == SceneMode.AUTO) apply(immediately = false)
        }
    }
    private var clock: PackClock? = null
    private var battery: PackBattery? = null
    private var batteryState = 0
    private var watchingBattery = false
    private var tilt: TiltSwitch? = null
    private var sceneId: String? = null
    private var settings = WallpaperSettings()
    private val mode: Int get() = settings.sceneMode(sceneId)
    private var tiltEnabled = true
        set(value) {
            if (field == value) return
            field = value
            tilt?.reset()
            apply(immediately = false)
        }

    private var firstEventNanos = 0L
    private var started = false
    private var listening = false

    fun setScene(id: String?, rules: PackStateSwitch?) {
        sceneId = id
        clock = rules?.clock
        battery = rules?.battery
        tilt = rules?.takeIf { it.clock == null && it.battery == null }?.let(::TiltSwitch)
        watchBattery()
        apply(immediately = true)
    }

    fun configure(value: WallpaperSettings) {
        val previous = mode
        settings = value
        tiltEnabled = value.motion
        if (mode == previous) return
        tilt?.reset()
        apply(immediately = false)
    }

    fun start() {
        started = true
        updateListening()
        watchBattery()
        followClock(immediately = true)
    }

    fun stop() {
        started = false
        updateListening()
        watchBattery()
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
        onState(if (mode == SceneMode.AUTO) automaticState() else mode, immediately)
        updateListening()
        scheduleClock()
    }

    private fun automaticState() = clockState() ?: battery?.let { batteryState } ?: tilt?.state ?: 0

    private fun watchBattery() {
        val wanted = started && battery != null
        if (wanted == watchingBattery) return
        watchingBattery = wanted
        if (!wanted) {
            context.unregisterReceiver(batteryChanges)
            return
        }
        val current = context.registerReceiver(batteryChanges, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        batteryState = current?.let(::readBattery) ?: 0
        if (mode == SceneMode.AUTO) apply(immediately = true)
    }

    private fun readBattery(intent: Intent): Int {
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        if (level < 0 || scale <= 0) return 0
        val charging = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
        return battery?.stateAt(level / scale.toFloat(), charging) ?: 0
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
