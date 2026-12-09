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

    /**
     * Phrases that may wake a bot by voice. Devin's rules: a wake needs a clear
     * "hey" plus a name, and must open Grok Bot, never the regular Grok app, so
     * GROK_APP entries and phrases without a leading "hey" are not voice phrases.
     */
    fun voicePhrases(bot: BotEntry): List<String> {
        if (bot.type != BotEntry.Type.GROK_BOT) return emptyList()
        return (bot.phraseList() + "hey ${bot.name}")
            .map { normalize(it) }
            .filter { it.startsWith("hey ") && it.length > 4 }
            .distinct()
    }

    fun configuredPhrases(wakePhrase: String, pickerPhrase: String, bots: List<BotEntry>): List<String> {
        val out = mutableListOf(wakePhrase, pickerPhrase)
        for (bot in bots) {
            out += voicePhrases(bot)
            if (bot.type == BotEntry.Type.GROK_BOT) out += bot.name
        }
        return out
    }

    /**
     * Phrases for the Vosk grammar. Bare bot names are only added while the
     * picker is open (the only time a bare name can open a bot). Callers add
     * "[unk]" so noise has somewhere to go besides a bot name.
     */
    fun grammarPhrases(
        wakePhrase: String,
        pickerPhrase: String,
        bots: List<BotEntry>,
        includeBareNames: Boolean,
    ): List<String> {
        val out = linkedSetOf<String>()
        out += wakePhrase
        out += pickerPhrase
        for (bot in bots) {
            out += voicePhrases(bot)
            if (includeBareNames && bot.type == BotEntry.Type.GROK_BOT) out += bot.name
        }
        return out.map { normalize(it) }.filter { it.isNotEmpty() }.distinct()
    }

    /**
     * True when [heard] is only a prefix of a longer configured phrase (for
     * example "hey" while "hey lance" is a wake or bot phrase) and does not
     * itself contain a complete phrase. Partial results must wait.
     */
    fun isIncompletePrefix(heard: String, phrases: Iterable<String>): Boolean {
        val t = normalize(heard)
        if (t.isEmpty()) return true
        var completes = false
        var prefixOfLonger = false
        for (raw in phrases) {
            val p = normalize(raw)
            if (p.isEmpty()) continue
            if (t == p || containsPhrase(t, p)) completes = true
            if (p.startsWith("$t ") || (p.startsWith(t) && p.length > t.length)) {
                prefixOfLonger = true
            }
        }
        return !completes && prefixOfLonger
    }

    fun match(
        heard: String,
        wakePhrase: String,
        pickerPhrase: String,
        bots: List<BotEntry>,
        skipPicker: Boolean,
        pickerOpen: Boolean,
        finalResult: Boolean = true,
    ): PhraseMatch? {
        val text = normalize(heard)
        if (text.isEmpty()) return null

        val phrases = configuredPhrases(wakePhrase, pickerPhrase, bots)
        if (!finalResult && isIncompletePrefix(text, phrases)) return null

        if (containsPhrase(text, pickerPhrase)) {
            return PhraseMatch(PhraseActionKind.OPEN_PICKER)
        }

        val botHits = mutableListOf<Pair<Int, BotEntry>>()
        for (bot in bots) {
            for (phrase in voicePhrases(bot)) {
                if (containsPhrase(text, phrase)) {
                    botHits += phrase.length to bot
                }
            }
            if (pickerOpen && bot.type == BotEntry.Type.GROK_BOT && containsPhrase(text, bot.name)) {
                botHits += normalize(bot.name).length to bot
            }
        }
        val bestBot = botHits.maxByOrNull { it.first }?.second

        val wakeHit = containsPhrase(text, wakePhrase)
        if (wakeHit) {
            // A bot that shares the wake phrase (Lance / "hey lance"), or a
            // longer "hey <name>" after the wake, wins over the generic picker.
            if (bestBot != null && botPhraseHit(bestBot, text)) {
                return PhraseMatch(PhraseActionKind.OPEN_BOT, bestBot.id)
            }
            return if (skipPicker) {
                val grokBots = bots.filter { it.type == BotEntry.Type.GROK_BOT }
                val target = grokBots.firstOrNull { it.isDefault } ?: grokBots.firstOrNull()
                if (target != null) PhraseMatch(PhraseActionKind.OPEN_BOT, target.id)
                else PhraseMatch(PhraseActionKind.OPEN_PICKER)
            } else {
                PhraseMatch(PhraseActionKind.OPEN_PICKER)
            }
        }

        if (bestBot != null) {
            return PhraseMatch(PhraseActionKind.OPEN_BOT, bestBot.id)
        }

        // A bare "hey" or any other incomplete prefix never opens the picker.
        // Only "open picker" or a complete "hey <name>" (handled above) does.
        return null
    }

    private fun botPhraseHit(bot: BotEntry, text: String): Boolean =
        voicePhrases(bot).any { containsPhrase(text, it) }
}
