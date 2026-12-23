package dev.grwallpaper.wallpaper

import dev.grwallpaper.packs.LoadedPack
import dev.grwallpaper.packs.PackLibrary
import dev.grwallpaper.packs.PackType
import dev.grwallpaper.packs.choose
import dev.grwallpaper.render.GrRenderer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class PackSession(
    private val library: PackLibrary,
    private val renderer: GrRenderer,
    private val states: SceneStateController,
    private val reactions: ReactionController,
    private val music: SceneMusic,
    private val onPack: suspend (PackType, LoadedPack?) -> Unit,
) {
    private val shown = mutableMapOf<PackType, String>()

    suspend fun show(selection: PackSelection) {
        val entries = withContext(Dispatchers.IO) { library.list() }
        for (type in PackType.entries) {
            val entry = entries.choose(type, selection.idOf(type))
            if (shown[type] == entry?.key) continue
            val pack = entry?.let { withContext(Dispatchers.IO) { library.read(it) } }
            if (pack == null) {
                shown -= type
                renderer.clear(type)
            } else {
                shown[type] = entry.key
                renderer.load(pack)
            }
            when (type) {
                PackType.SCENE -> {
                    states.setScene(pack?.manifest?.id, pack?.manifest?.stateSwitch)
                    music.setScene(pack)
                    reactions.setScene(pack?.manifest?.id)
                }
                PackType.CHARACTER -> reactions.setCharacter(pack)
            }
            onPack(type, pack)
        }
    }
}
