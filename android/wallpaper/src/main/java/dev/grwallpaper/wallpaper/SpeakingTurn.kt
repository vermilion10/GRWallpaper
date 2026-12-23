package dev.grwallpaper.wallpaper

internal class SpeakingTurn {
    private var speaker: Any? = null
    private var interrupt: () -> Unit = {}

    fun take(next: Any, onInterrupted: () -> Unit) {
        val previous = interrupt.takeIf { speaker != null && speaker !== next }
        speaker = next
        interrupt = onInterrupted
        previous?.invoke()
    }

    fun leave(who: Any) {
        if (speaker !== who) return
        speaker = null
        interrupt = {}
    }

    fun isTakenFrom(who: Any) = speaker != null && speaker !== who

    companion object {
        val shared = SpeakingTurn()
    }
}
