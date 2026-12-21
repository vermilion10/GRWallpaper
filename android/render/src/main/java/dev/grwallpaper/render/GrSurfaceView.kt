package dev.grwallpaper.render

import android.content.Context
import android.view.Choreographer
import android.view.Surface
import android.view.SurfaceView
import com.google.android.filament.android.UiHelper

class GrSurfaceView(context: Context) : SurfaceView(context) {
    val renderer = GrRenderer(context)

    private val choreographer = Choreographer.getInstance()
    private val uiHelper = UiHelper(UiHelper.ContextErrorPolicy.DONT_CHECK)
    private var running = false
    private var released = false

    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!running) return
            choreographer.postFrameCallback(this)
            if (uiHelper.isReadyToRender) renderer.render(frameTimeNanos)
        }
    }

    init {
        uiHelper.renderCallback = object : UiHelper.RendererCallback {
            override fun onNativeWindowChanged(surface: Surface) =
                renderer.attachSurface(surface, uiHelper.swapChainFlags)

            override fun onDetachedFromSurface() = renderer.detachSurface()

            override fun onResized(width: Int, height: Int) = renderer.resize(width, height)
        }
        uiHelper.attachTo(this)
    }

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
}
