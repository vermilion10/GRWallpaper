package dev.grwallpaper.wallpaper

import dev.grwallpaper.packs.PackReaction
import dev.grwallpaper.packs.PackTrigger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReactionPickerTest {
    private fun reaction(id: String, vararg triggers: PackTrigger) = PackReaction(id, triggers = triggers.toList())

    private val picker = ReactionPicker(
        listOf(
            reaction("a", PackTrigger("tap", 1)),
            reaction("b", PackTrigger("tap", 1)),
            reaction("c", PackTrigger("tap", 1), PackTrigger("select")),
            reaction("many", PackTrigger("tap", 3), PackTrigger("tap", 4), PackTrigger("tap", 5)),
            reaction("idle", PackTrigger("idle", 900)),
        ),
    )

    @Test
    fun playsEveryReactionBeforeRepeating() {
        repeat(5) { assertEquals(setOf("a", "b", "c"), List(3) { picker.pick(1)?.id }.toSet()) }
    }

    @Test
    fun repeatedTapsUseTheClosestTrigger() {
        assertEquals("many", picker.pick(3)?.id)
        assertEquals("many", picker.pick(9)?.id)
        assertEquals(true, picker.pick(2)?.id in setOf("a", "b", "c"))
    }

    @Test
    fun keepsSceneReactionsToTheirScene() {
        val bound = listOf(reaction("bound", PackTrigger("tap", 1)).copy(scene = "7", animation = "wave"))
        assertNull(ReactionPicker(bound).pick(1))
        assertNull(ReactionPicker(bound, "8").pickMove())
        assertEquals("bound", ReactionPicker(bound, "7").pick(1)?.id)
    }

    @Test
    fun ignoresCharactersWithoutTapReactions() {
        assertNull(ReactionPicker(listOf(reaction("idle", PackTrigger("idle", 900)))).pick(1))
    }
}
