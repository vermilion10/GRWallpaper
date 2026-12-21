package dev.grwallpaper.render

import android.content.Context
import android.view.Choreographer
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import com.google.android.filament.android.UiHelper

class RenderLoop(context: Context) {
    val renderer = GrRenderer(context)

    var frameRate = 60

    private val choreographer = Choreographer.getInstance()
    private val uiHelper = UiHelper(UiHelper.ContextErrorPolicy.DONT_CHECK)
    private var running = false
    private var released = false
    private var lastFrameNanos = 0L

    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!running) return
            choreographer.postFrameCallback(this)
            if (frameTimeNanos - lastFrameNanos < NANOS_PER_SECOND / frameRate - FRAME_TOLERANCE_NANOS) return
            if (!uiHelper.isReadyToRender) return
            lastFrameNanos = frameTimeNanos
            renderer.render(frameTimeNanos)
        }
    }

    init {
        uiHelper.renderCallback = object : UiHelper.RendererCallback {
            override fun onNativeWindowChanged(surface: Surface) =
                renderer.attachSurface(surface, uiHelper.swapChainFlags)

            override fun onDetachedFromSurface() = renderer.detachSurface()

            override fun onResized(width: Int, height: Int) = renderer.resize(width, height)
        }
    }

    fun attachTo(view: SurfaceView) = uiHelper.attachTo(view)

    fun attachTo(holder: SurfaceHolder) = uiHelper.attachTo(holder)

    fun resume() {
        if (running || released) return
        running = true
        choreographer.postFrameCallback(frameCallback)
    }

    fun pause() {
        running = false
        choreographer.removeFrameCallback(frameCallback)
    }

    fun release() {
        if (released) return
        pause()
        released = true
        uiHelper.detach()
        renderer.destroy()
    }

    private companion object {
        const val NANOS_PER_SECOND = 1_000_000_000L
        const val FRAME_TOLERANCE_NANOS = 4_000_000L
    }
}
