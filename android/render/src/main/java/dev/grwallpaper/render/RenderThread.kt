package dev.grwallpaper.render

import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.Process
import java.util.concurrent.CountDownLatch

internal class RenderThread(create: (RenderThread) -> StageRenderer) {
    private val thread = HandlerThread("GRWallpaper render", Process.THREAD_PRIORITY_DISPLAY).apply { start() }
    private val main = Handler(Looper.getMainLooper())

    val handler = Handler(thread.looper)

    @Volatile
    var stage: StageRenderer? = null
        private set

    init {
        handler.post { stage = create(this) }
    }

    fun post(block: StageRenderer.() -> Unit) {
        handler.post { stage?.block() }
    }

    fun postAndWait(block: StageRenderer.() -> Unit) {
        val done = CountDownLatch(1)
        val posted = handler.post {
            try {
                stage?.block()
            } finally {
                done.countDown()
            }
        }
        if (posted) done.await()
    }

    fun postToMain(block: () -> Unit) {
        main.post(block)
    }

    fun finish() {
        handler.post {
            stage?.destroy()
            stage = null
        }
        thread.quitSafely()
    }
}
