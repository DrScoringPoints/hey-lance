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

    /**
     * False if this utterance must be ignored. Missing confidence is allowed
     * for a complete phrase (grammar results sometimes omit word conf), but
     * a bare "hey" is always rejected.
     */
    fun accept(result: HeardResult, wakeSensitivity: Int, finalResult: Boolean = true): Boolean {
        val text = PhraseMatcher.normalize(result.text)
        if (text.isEmpty()) return false
        if (isBareHey(text)) return false
        // A partial with no word confidence cannot be checked, so it must wait
        // for the final result instead of firing on whatever the grammar guessed.
        val min = result.minConf ?: return finalResult
        return min >= minConfidence(wakeSensitivity)
    }

    fun inFalseCooldown(lastFalseAtMs: Long, nowMs: Long, wakeSensitivity: Int): Boolean {
        if (lastFalseAtMs <= 0L) return false
        return nowMs - lastFalseAtMs < falseCooldownMs(wakeSensitivity)
    }
}
