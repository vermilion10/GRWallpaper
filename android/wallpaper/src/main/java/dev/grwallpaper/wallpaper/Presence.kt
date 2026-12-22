package dev.grwallpaper.wallpaper

import dev.grwallpaper.packs.PackTrigger

data class PresenceRecord(val lastSeen: Long = 0L, val sessionStart: Long = 0L, val played: Set<String> = emptySet())

class Presence(record: PresenceRecord = PresenceRecord()) {
    var record = record
        private set

    private var pending: String? = null
    private var undisturbedSince = 0L

    fun touched(now: Long) {
        undisturbedSince = now
    }

    fun seen(now: Long): String? {
        val away = now - record.lastSeen
        if (away < 0 || away >= LOGIN_MILLIS) {
            pending = if (record.lastSeen != 0L && away >= RETURN_MILLIS) PackTrigger.RETURN else PackTrigger.LOGIN
            record = PresenceRecord(now, now)
        }
        if (undisturbedSince == 0L || away !in 0 until GLANCE_MILLIS) undisturbedSince = now
        record = record.copy(lastSeen = now)
        pending?.let { return it }
        return when {
            now - record.sessionStart >= SESSION_MILLIS && PackTrigger.SESSION !in record.played -> PackTrigger.SESSION
            now - undisturbedSince >= IDLE_MILLIS && PackTrigger.IDLE !in record.played -> PackTrigger.IDLE
            else -> null
        }
    }

    fun answered(trigger: String, now: Long) {
        if (pending == trigger) pending = null
        record = record.copy(played = record.played + trigger)
        undisturbedSince = now
    }

    companion object {
        const val LOGIN_MILLIS = 60 * 60_000L
        const val RETURN_MILLIS = 8 * 60 * 60_000L
        const val SESSION_MILLIS = 60 * 60_000L
        const val IDLE_MILLIS = 2 * 60_000L
        const val GLANCE_MILLIS = 15_000L
    }
}
