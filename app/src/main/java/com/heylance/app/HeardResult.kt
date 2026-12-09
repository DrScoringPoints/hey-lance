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
