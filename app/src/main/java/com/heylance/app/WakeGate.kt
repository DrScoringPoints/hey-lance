package com.heylance.app

/**
 * Rejects bare "hey" and low-confidence recognitions so background noise
 * cannot open the picker. [wakeSensitivity] 0=Low (strict, default),
 * 1=Normal, 2=High (more willing to match).
 */
object WakeGate {
    fun minConfidence(wakeSensitivity: Int): Double = when (wakeSensitivity.coerceIn(0, 2)) {
        2 -> 0.30
        1 -> 0.50
        else -> 0.65
    }

    fun falseCooldownMs(wakeSensitivity: Int): Long = when (wakeSensitivity.coerceIn(0, 2)) {
        2 -> 1_200L
        1 -> 1_800L
        else -> 2_500L
    }

    fun isBareHey(text: String): Boolean {
        val t = PhraseMatcher.normalize(text)
        return t == "hey" || t == "hay" || t == "he" || t == "hey hey"
    }

    const val UNKNOWN_TOKEN = "unk"

    /**
     * False if this utterance must be ignored. A bare "hey" is always rejected.
     *
     * 2.0.12 (false wake "how are they? Boy" -> dr eggbot): a result with no word
     * confidence is rejected, partial or final. Before, a final with no confidence
     * was let through unchecked. A result that mixes in "[unk]" (speech Vosk could not
     * fit to a wake phrase) is rejected, and so is one whose word list does not spell
     * the heard text.
     */
    @Suppress("UNUSED_PARAMETER")
    fun accept(result: HeardResult, wakeSensitivity: Int, finalResult: Boolean = true): Boolean {
        return rejectReason(result, wakeSensitivity) == null
    }

    /** Why [accept] said no, for the wake log. Null when it said yes. */
    fun rejectReason(result: HeardResult, wakeSensitivity: Int): String? {
        val text = PhraseMatcher.normalize(result.text)
        if (text.isEmpty()) return "empty"
        if (isBareHey(text)) return "bare-hey"
        if (result.hasUnknownToken()) return "unk-token"
        if (!result.wordsSpellText()) return "words-differ-from-text"
        if (!result.everyWordHasConfidence()) return "no-confidence"
        val min = result.minConf ?: return "no-confidence"
        if (min < minConfidence(wakeSensitivity)) return "low-confidence"
        return null
    }

    fun inFalseCooldown(lastFalseAtMs: Long, nowMs: Long, wakeSensitivity: Int): Boolean {
        if (lastFalseAtMs <= 0L) return false
        return nowMs - lastFalseAtMs < falseCooldownMs(wakeSensitivity)
    }
}
