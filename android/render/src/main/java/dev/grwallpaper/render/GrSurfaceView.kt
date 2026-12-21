package dev.grwallpaper.render

import android.content.Context
import android.view.SurfaceView

class GrSurfaceView(context: Context) : SurfaceView(context) {
    val loop = RenderLoop(context)

    init {
        loop.attachTo(this)
    }
}
