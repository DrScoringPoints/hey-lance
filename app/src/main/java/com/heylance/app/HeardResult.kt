package com.heylance.app

/** Parsed Vosk recognition JSON, including per-word confidence when present. */
data class HeardResult(
    val text: String,
    val words: List<Word> = emptyList(),
) {
    data class Word(val word: String, val conf: Double?)

    val minConf: Double?
        get() = words.mapNotNull { it.conf }.minOrNull()

    val avgConf: Double?
        get() {
            val vals = words.mapNotNull { it.conf }
            if (vals.isEmpty()) return null
            return vals.average()
        }

    /** True when the text or any word is "[unk]": speech Vosk could not fit to a wake phrase. */
    fun hasUnknownToken(): Boolean {
        val inText = PhraseMatcher.normalize(text).split(' ').any { it == WakeGate.UNKNOWN_TOKEN }
        val inWords = words.any { PhraseMatcher.normalize(it.word) == WakeGate.UNKNOWN_TOKEN }
        return inText || inWords
    }

    /** True when there is at least one word and every word carries a confidence. */
    fun everyWordHasConfidence(): Boolean = words.isNotEmpty() && words.all { it.conf != null }

    /**
     * True when the per-word list spells the heard text. With no word list at all this is
     * true (the no-confidence check rejects that case).
     */
    fun wordsSpellText(): Boolean {
        if (words.isEmpty()) return true
        val spelled = words.map { PhraseMatcher.normalize(it.word) }.filter { it.isNotEmpty() }.joinToString(" ")
        return spelled == PhraseMatcher.normalize(text)
    }

    /** e.g. "[hey:0.98 dr:0.91 eggbot:0.95]", "?" for a word without confidence, "[none]" with no word list. */
    fun wordsForLog(): String {
        if (words.isEmpty()) return "[none]"
        return words.joinToString(separator = " ", prefix = "[", postfix = "]") { w ->
            w.word + ":" + (w.conf?.let { String.format(java.util.Locale.US, "%.2f", it) } ?: "?")
        }
    }

    companion object {
        fun parse(json: String?): HeardResult {
            if (json.isNullOrBlank()) return HeardResult("")
            val text = extractString(json, "text")
                ?.ifBlank { null }
                ?: extractString(json, "partial").orEmpty()
            // Final results use "result"; partials use "partial_result". 2.0.8 only
            // looked for "result", so partial words (and their confidence) were
            // dropped and a partial skipped the confidence gate.
            val sectionIdx = listOf("\"result\"", "\"partial_result\"")
                .map { json.indexOf(it) }.filter { it >= 0 }.minOrNull() ?: -1
            if (sectionIdx < 0) return HeardResult(text)
            val section = json.substring(sectionIdx)
            val words = mutableListOf<Word>()
            val objRe = Regex("\\{[^}]*\\}")
            for (m in objRe.findAll(section)) {
                val o = m.value
                val w = extractString(o, "word") ?: continue
                words += Word(w, extractNumber(o, "conf"))
            }
            return HeardResult(text, words)
        }

        private fun extractString(json: String, key: String): String? {
            val token = "\"$key\""
            val idx = json.indexOf(token)
            if (idx < 0) return null
            val colon = json.indexOf(':', idx + token.length)
            if (colon < 0) return null
            val start = json.indexOf('"', colon + 1)
            if (start < 0) return null
            val end = json.indexOf('"', start + 1)
            if (end < 0) return null
            return json.substring(start + 1, end)
        }

        private fun extractNumber(json: String, key: String): Double? {
            val token = "\"$key\""
            val idx = json.indexOf(token)
            if (idx < 0) return null
            val colon = json.indexOf(':', idx + token.length)
            if (colon < 0) return null
            var i = colon + 1
            while (i < json.length && json[i].isWhitespace()) i++
            val start = i
            while (i < json.length && (json[i].isDigit() || json[i] == '.' || json[i] == '-')) i++
            if (i == start) return null
            return json.substring(start, i).toDoubleOrNull()
        }
    }
}
