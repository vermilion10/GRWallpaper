package dev.grwallpaper.wallpaper

import android.app.KeyguardManager
import android.content.Context
import android.os.Handler
import android.os.Looper

class Greeter(context: Context, private val reactions: ReactionController) {
    private val keyguard = context.getSystemService(KeyguardManager::class.java)
    private val store = context.getSharedPreferences("presence", Context.MODE_PRIVATE)
    private val presence = shared ?: Presence(read()).also { shared = it }
    private val handler = Handler(Looper.getMainLooper())
    private val check = Runnable(::look)
    private var visible = false

    var enabled = true

    fun start() {
        visible = true
        handler.removeCallbacks(check)
        handler.postDelayed(check, ARRIVAL_MILLIS)
    }

    fun stop() {
        if (!visible) return
        visible = false
        handler.removeCallbacks(check)
        save()
    }

    fun touched() = presence.touched(System.currentTimeMillis())

    private fun look() {
        if (!visible) return
        if (keyguard.isKeyguardLocked) {
            handler.postDelayed(check, ARRIVAL_MILLIS)
            return
        }
        val now = System.currentTimeMillis()
        val trigger = presence.seen(now)
        if (trigger != null && (!enabled || reactions.respond(trigger))) {
            presence.answered(trigger, now)
            save()
        }
        handler.postDelayed(check, WATCH_MILLIS)
    }

    private fun read() = PresenceRecord(
        lastSeen = store.getLong(LAST_SEEN, 0L),
        sessionStart = store.getLong(SESSION_START, 0L),
        played = store.getStringSet(PLAYED, null).orEmpty().toSet(),
    )

    private fun save() = store.edit()
        .putLong(LAST_SEEN, presence.record.lastSeen)
        .putLong(SESSION_START, presence.record.sessionStart)
        .putStringSet(PLAYED, presence.record.played)
        .apply()

    private companion object {
        var shared: Presence? = null
        const val ARRIVAL_MILLIS = 1000L
        const val WATCH_MILLIS = 5000L
        const val LAST_SEEN = "last_seen"
        const val SESSION_START = "session_start"
        const val PLAYED = "played"
    }
}
