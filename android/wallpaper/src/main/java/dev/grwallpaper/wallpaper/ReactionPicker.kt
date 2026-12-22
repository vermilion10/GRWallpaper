package dev.grwallpaper.wallpaper

import dev.grwallpaper.packs.PackReaction
import dev.grwallpaper.packs.PackTrigger
import kotlin.random.Random

class ReactionPicker(reactions: List<PackReaction>, private val random: Random = Random.Default) {
    private val byTaps = reactions
        .flatMap { reaction -> reaction.triggers.filter { it.type == PackTrigger.TAP }.map { it to reaction } }
        .groupBy({ it.first.value }, { Choice(it.second, it.first.weight) })
    private val played = mutableSetOf<String>()

    fun pick(taps: Int): PackReaction? {
        val count = byTaps.keys.filter { it <= taps }.maxOrNull() ?: return null
        val choices = byTaps.getValue(count)
        val fresh = choices.filter { it.reaction.id !in played }.ifEmpty {
            choices.forEach { played -= it.reaction.id }
            choices
        }
        val chosen = weighted(fresh)
        played += chosen.id
        return chosen
    }

    private fun weighted(choices: List<Choice>): PackReaction {
        var remaining = random.nextInt(choices.sumOf { it.weight.coerceAtLeast(1) })
        return choices.first { choice ->
            remaining -= choice.weight.coerceAtLeast(1)
            remaining < 0
        }.reaction
    }

    private class Choice(val reaction: PackReaction, val weight: Int)
}
