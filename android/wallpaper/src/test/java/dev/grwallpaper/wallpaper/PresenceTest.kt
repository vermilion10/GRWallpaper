package dev.grwallpaper.wallpaper

import dev.grwallpaper.packs.PackTrigger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PresenceTest {
    private val start = 1_000_000_000_000L
    private val second = 1000L
    private val hour = 60 * 60 * second

    private fun settled(at: Long = start) = Presence(PresenceRecord(at, at))

    @Test
    fun firstLookGreetsUntilAnswered() {
        val presence = Presence()
        assertEquals(PackTrigger.LOGIN, presence.seen(start))
        assertEquals(PackTrigger.LOGIN, presence.seen(start + second))
        presence.answered(PackTrigger.LOGIN, start + second)
        assertNull(presence.seen(start + 2 * second))
    }

    @Test
    fun shortAbsenceIsNotGreeted() = assertNull(settled().seen(start + hour / 2))

    @Test
    fun longerAbsenceChangesTheGreeting() {
        assertEquals(PackTrigger.LOGIN, settled().seen(start + 2 * hour))
        assertEquals(PackTrigger.RETURN, settled().seen(start + 9 * hour))
    }

    @Test
    fun idleComesOnceAndTouchPostponesIt() {
        val presence = settled()
        var now = start
        fun watch(seconds: Int): List<String> = (0 until seconds step 5).mapNotNull {
            now += 5 * second
            presence.seen(now)?.also { trigger -> presence.answered(trigger, now) }
        }
        assertEquals(emptyList<String>(), watch(100))
        presence.touched(now)
        assertEquals(emptyList<String>(), watch(100))
        assertEquals(listOf(PackTrigger.IDLE), watch(60))
        assertEquals(emptyList<String>(), watch(600))
    }

    @Test
    fun glancesDoNotAddUpToIdle() {
        val presence = settled()
        repeat(20) { assertNull(presence.seen(start + it * 60 * second)) }
    }

    @Test
    fun longSessionIsNoticedOnce() {
        val presence = settled()
        repeat(119) { assertNull(presence.seen(start + it * 30 * second)) }
        assertEquals(PackTrigger.SESSION, presence.seen(start + hour))
        presence.answered(PackTrigger.SESSION, start + hour)
        assertNull(presence.seen(start + hour + 30 * second))
    }

    @Test
    fun clockSetBackStartsAFreshSession() = assertEquals(PackTrigger.LOGIN, settled().seen(start - hour))
}
