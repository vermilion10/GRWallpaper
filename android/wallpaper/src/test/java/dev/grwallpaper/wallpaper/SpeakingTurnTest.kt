package dev.grwallpaper.wallpaper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeakingTurnTest {
    private val turn = SpeakingTurn()
    private val stopped = mutableListOf<String>()

    private fun speak(who: String) = turn.take(who) {
        stopped += who
        turn.leave(who)
    }

    @Test
    fun aNewSpeakerStopsThePreviousOne() {
        speak("home")
        speak("app")
        assertEquals(listOf("home"), stopped)
        assertTrue(turn.isTakenFrom("home"))
        assertFalse(turn.isTakenFrom("app"))
    }

    @Test
    fun speakingAgainDoesNotInterruptItself() {
        speak("home")
        speak("home")
        assertEquals(emptyList<String>(), stopped)
    }

    @Test
    fun onlyTheSpeakerCanLeave() {
        speak("home")
        turn.leave("lock")
        assertTrue(turn.isTakenFrom("lock"))
        turn.leave("home")
        assertFalse(turn.isTakenFrom("lock"))
    }
}
