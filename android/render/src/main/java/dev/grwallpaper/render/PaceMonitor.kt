package dev.grwallpaper.render

internal class PaceMonitor {
    private var startNanos = 0L
    private var lastNanos = 0L
    private var frames = 0
    private var reported = false

    fun reset() {
        startNanos = 0L
        frames = 0
        reported = false
    }

    fun isSlowAfter(frameNanos: Long): Boolean {
        if (reported) return false
        if (startNanos == 0L || frameNanos - lastNanos > PAUSE_NANOS) {
            startNanos = frameNanos + SETTLE_NANOS
            frames = 0
        }
        lastNanos = frameNanos
        if (frameNanos < startNanos) return false
        if (frames == 0) startNanos = frameNanos
        val elapsed = frameNanos - startNanos
        if (elapsed < WINDOW_NANOS) {
            frames++
            return false
        }
        val framesPerSecond = frames * NANOS_PER_SECOND / elapsed
        startNanos = frameNanos
        frames = 1
        reported = framesPerSecond < SLOW_FRAMES_PER_SECOND
        return reported
    }

    private companion object {
        const val NANOS_PER_SECOND = 1e9
        const val PAUSE_NANOS = 1_500_000_000L
        const val SETTLE_NANOS = 3_000_000_000L
        const val WINDOW_NANOS = 5_000_000_000L
        const val SLOW_FRAMES_PER_SECOND = 22.0
    }
}
