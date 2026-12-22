package dev.grwallpaper.wallpaper

import android.app.WallpaperColors
import android.app.WallpaperManager
import android.graphics.BitmapFactory
import android.os.Bundle
import android.os.PowerManager
import android.service.wallpaper.WallpaperService
import android.view.SurfaceHolder
import dev.grwallpaper.packs.LoadedPack
import dev.grwallpaper.packs.PackLibrary
import dev.grwallpaper.packs.PackType
import dev.grwallpaper.render.RenderLoop
import kotlin.math.min
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class GrWallpaperService : WallpaperService() {
    override fun onCreateEngine(): Engine = GrEngine()

    private inner class GrEngine : Engine() {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        private val power = getSystemService(PowerManager::class.java)
        private val gyro = GyroTilt(this@GrWallpaperService) { horizontal, vertical ->
            gyroHorizontal = horizontal
            gyroVertical = vertical
            updateTilt()
        }

        private val states = SceneStateController(this@GrWallpaperService) { index, immediately ->
            loop?.renderer?.setSceneState(index, immediately)
        }

        private val music = SceneMusic(this@GrWallpaperService)
        private var loop: RenderLoop? = null
        private var reactions: ReactionController? = null
        private var settings = WallpaperSettings()
        private var colors: WallpaperColors? = null
        private var gyroHorizontal = 0f
        private var gyroVertical = 0f
        private var scenePan = 0f

        override fun onCreate(surfaceHolder: SurfaceHolder) {
            super.onCreate(surfaceHolder)
            val loop = RenderLoop(this@GrWallpaperService).also { loop = it }
            loop.attachTo(surfaceHolder)
            val reactions = ReactionController(this@GrWallpaperService, loop.renderer).also { reactions = it }
            val store = WallpaperSettingsStore(this@GrWallpaperService)
            scope.launch {
                store.settings.collect {
                    settings = it
                    applySettings()
                }
            }
            scope.launch {
                val library = PackLibrary(this@GrWallpaperService)
                val session = PackSession(library, loop.renderer, states, reactions, music) { type, pack ->
                    if (type == PackType.SCENE) {
                        colors = withContext(Dispatchers.Default) { paletteOf(pack) }
                        notifyColorsChanged()
                    }
                }
                store.settings.map { it.packs }.distinctUntilChanged().collect(session::show)
            }
        }

        override fun onVisibilityChanged(visible: Boolean) {
            val loop = loop ?: return
            if (visible) {
                applySettings()
                if (settings.cameraSway) gyro.start()
                states.start()
                loop.resume()
                music.start()
            } else {
                loop.pause()
                gyro.stop()
                states.stop()
                reactions?.stop()
                music.stop()
            }
        }

        override fun onCommand(
            action: String?,
            x: Int,
            y: Int,
            z: Int,
            extras: Bundle?,
            resultRequested: Boolean,
        ): Bundle? {
            if (action == WallpaperManager.COMMAND_TAP) reactions?.tap(x.toFloat(), y.toFloat())
            return super.onCommand(action, x, y, z, extras, resultRequested)
        }

        override fun onOffsetsChanged(
            xOffset: Float,
            yOffset: Float,
            xOffsetStep: Float,
            yOffsetStep: Float,
            xPixelOffset: Int,
            yPixelOffset: Int,
        ) {
            scenePan = if (xOffsetStep > 0f) (0.5f - xOffset) * PAGE_PAN_DEGREES else 0f
            updateTilt()
        }

        override fun onComputeColors(): WallpaperColors? = colors

        override fun onDestroy() {
            scope.cancel()
            gyro.stop()
            states.stop()
            reactions?.stop()
            reactions = null
            music.stop()
            loop?.release()
            loop = null
            super.onDestroy()
        }

        private fun applySettings() {
            val loop = loop ?: return
            loop.frameRate = if (power.isPowerSaveMode) min(settings.frameRate, SAVER_FRAME_RATE) else settings.frameRate
            states.setMode(settings.sceneMode)
            loop.renderer.breeze = settings.breeze
            loop.renderer.characterPositions = settings.characterPositions
            reactions?.voiceEnabled = settings.voice
            music.configure(settings)
            if (!settings.cameraSway) gyro.stop()
        }

        private fun updateTilt() {
            loop?.renderer?.setTilt(gyroHorizontal, gyroVertical, scenePan)
        }
    }

    private fun paletteOf(scene: LoadedPack?): WallpaperColors? {
        val bytes = scene?.thumbnail ?: return null
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.let(WallpaperColors::fromBitmap)
    }

    private companion object {
        const val PAGE_PAN_DEGREES = 24f
        const val SAVER_FRAME_RATE = 30
    }
}
