package com.heylance.app

import java.util.Locale

enum class PhraseActionKind { OPEN_PICKER, OPEN_BOT }

data class PhraseMatch(val kind: PhraseActionKind, val botId: String? = null)

object PhraseMatcher {
    fun normalize(raw: String): String {
        return raw.lowercase(Locale.US)
            .replace(Regex("[^a-z0-9]+"), " ")
            .trim()
            .replace(Regex("\\s+"), " ")
    }

    fun containsPhrase(haystack: String, phrase: String): Boolean {
        val h = " ${normalize(haystack)} "
        val p = normalize(phrase)
        if (p.isEmpty()) return false
        return h.contains(" $p ")
    }

    fun match(
        heard: String,
        wakePhrase: String,
        pickerPhrase: String,
        bots: List<BotEntry>,
        skipPicker: Boolean,
        pickerOpen: Boolean,
    ): PhraseMatch? {
        val text = normalize(heard)
        if (text.isEmpty()) return null

        if (containsPhrase(text, pickerPhrase)) {
            return PhraseMatch(PhraseActionKind.OPEN_PICKER)
        }

        val botHits = mutableListOf<Pair<Int, BotEntry>>()
        for (bot in bots) {
            for (phrase in bot.phraseList()) {
                if (containsPhrase(text, phrase)) {
                    botHits += normalize(phrase).length to bot
                }
            }
            if (pickerOpen && containsPhrase(text, bot.name)) {
                botHits += normalize(bot.name).length to bot
            }
        }
        val bestBot = botHits.maxByOrNull { it.first }?.second

        val wakeHit = containsPhrase(text, wakePhrase)
        if (wakeHit) {
            // If a *different* bot's phrase is longer/more specific than the wake, prefer it.
            if (bestBot != null && bestBot.phraseList().any {
                    containsPhrase(text, it) && normalize(it).length > normalize(wakePhrase).length
                }) {
                return PhraseMatch(PhraseActionKind.OPEN_BOT, bestBot.id)
            }
            return if (skipPicker) {
                val target = bots.firstOrNull { it.isDefault } ?: bots.firstOrNull()
                if (target != null) PhraseMatch(PhraseActionKind.OPEN_BOT, target.id)
                else PhraseMatch(PhraseActionKind.OPEN_PICKER)
            } else {
                PhraseMatch(PhraseActionKind.OPEN_PICKER)
            }
        }

        if (bestBot != null) {
            return PhraseMatch(PhraseActionKind.OPEN_BOT, bestBot.id)
        }
        return null
    }
}
