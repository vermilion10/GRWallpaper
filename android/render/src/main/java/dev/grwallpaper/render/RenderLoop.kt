package dev.grwallpaper.render

import android.content.Context
import android.view.Choreographer
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import com.google.android.filament.android.UiHelper
import kotlin.math.max

class RenderLoop(context: Context) {
    val renderer = GrRenderer(context)

    var frameRate = 60
        set(value) {
            if (field == value) return
            field = value
            requestDisplayRate()
        }

    private var surface: Surface? = null

    private val choreographer = Choreographer.getInstance()
    private val uiHelper = UiHelper(UiHelper.ContextErrorPolicy.DONT_CHECK)
    private var running = false
    private var released = false
    private var lastFrameNanos = 0L

    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!running) return
            choreographer.postFrameCallbackDelayed(this, max(MILLIS_PER_SECOND / frameRate - VSYNC_MARGIN_MILLIS, 0L))
            if (frameTimeNanos - lastFrameNanos < NANOS_PER_SECOND / frameRate - FRAME_TOLERANCE_NANOS) return
            if (!uiHelper.isReadyToRender) return
            if (!renderer.needsFrame) return
            lastFrameNanos = frameTimeNanos
            renderer.render(frameTimeNanos)
        }
    }

    init {
        uiHelper.renderCallback = object : UiHelper.RendererCallback {
            override fun onNativeWindowChanged(surface: Surface) {
                this@RenderLoop.surface = surface
                requestDisplayRate()
                renderer.attachSurface(surface, uiHelper.swapChainFlags)
            }

            override fun onDetachedFromSurface() {
                surface = null
                renderer.detachSurface()
            }

            override fun onResized(width: Int, height: Int) = renderer.resize(width, height)
        }
    }

    fun attachTo(view: SurfaceView) = uiHelper.attachTo(view)

    fun attachTo(holder: SurfaceHolder) = uiHelper.attachTo(holder)

    fun resume() {
        if (running || released) return
        running = true
        renderer.wake()
        choreographer.postFrameCallback(frameCallback)
    }

    fun pause() {
        running = false
        choreographer.removeFrameCallback(frameCallback)
    }

    private fun requestDisplayRate() {
        val target = surface?.takeIf { it.isValid } ?: return
        target.setFrameRate(frameRate.toFloat(), Surface.FRAME_RATE_COMPATIBILITY_DEFAULT)
    }

    fun release() {
        if (released) return
        pause()
        released = true
        uiHelper.detach()
        renderer.destroy()
    }

    private companion object {
        const val MILLIS_PER_SECOND = 1000L
        const val VSYNC_MARGIN_MILLIS = 10L
        const val NANOS_PER_SECOND = 1_000_000_000L
        const val FRAME_TOLERANCE_NANOS = 4_000_000L
    }
}
