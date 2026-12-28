package dev.grwallpaper.wallpaper

import android.app.WallpaperColors
import android.app.WallpaperManager
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.service.wallpaper.WallpaperService
import android.view.SurfaceHolder
import dev.grwallpaper.packs.LoadedPack
import dev.grwallpaper.packs.PackLibrary
import dev.grwallpaper.packs.PackTrigger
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

        private val shake = ShakeSensor(this@GrWallpaperService) { if (reactions?.respond(PackTrigger.SHAKE) == true) greeter?.touched() }
        private var greeter: Greeter? = null
        private var visible = false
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
            greeter = Greeter(this@GrWallpaperService, reactions)
            val store = WallpaperSettingsStore(this@GrWallpaperService)
            scope.launch {
                store.applied.collect {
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
                store.applied.map { it.packs }.distinctUntilChanged().collect(session::show)
            }
        }

        override fun onVisibilityChanged(visible: Boolean) {
            val loop = loop ?: return
            this.visible = visible
            if (visible) {
                applySettings()
                states.start()
                loop.resume()
                music.start()
                reactions?.start()
                if (!isLockScreenOnly()) greeter?.start()
            } else {
                loop.pause()
                updateSensors()
                greeter?.stop()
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
            if (action == WallpaperManager.COMMAND_TAP) {
                greeter?.touched()
                reactions?.tap(x.toFloat(), y.toFloat())
            }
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
            visible = false
            updateSensors()
            greeter?.stop()
            greeter = null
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
            states.configure(settings)
            loop.renderer.resolutionScale = Detail.scaleOf(settings.detail)
            loop.renderer.simplified = Detail.isSimplified(settings.detail)
            loop.renderer.still = settings.idle == IdleMode.STILL
            loop.renderer.breeze = settings.breeze
            loop.renderer.bracelet = settings.bracelet
            loop.renderer.characterPositions = settings.characterPositions
            reactions?.voiceEnabled = settings.voice
            reactions?.touchEnabled = settings.touch
            reactions?.lively = settings.idle == IdleMode.LIVELY
            greeter?.enabled = settings.greetings
            music.configure(settings)
            updateSensors()
        }

        private fun isLockScreenOnly() =
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && wallpaperFlags == WallpaperManager.FLAG_LOCK

        private fun updateSensors() {
            gyro.listen(visible && settings.motion)
            shake.listen(visible && settings.motion && settings.touch)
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
