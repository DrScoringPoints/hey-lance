package com.heylance.app

object AutoTapMatcher {
    fun matches(raw: String, name: String, label: String): Boolean {
        val t = PhraseMatcher.normalize(raw)
        if (t.isEmpty()) return false
        val nameN = PhraseMatcher.normalize(name)
        val labelN = PhraseMatcher.normalize(label)
        if (labelN.isNotEmpty() && (
            PhraseMatcher.containsPhrase(t, labelN) ||
                t.contains("chat with $labelN")
        )) {
            return true
        }
        if (nameN.isNotEmpty() && (
            PhraseMatcher.containsPhrase(t, nameN) ||
                t.contains("chat with $nameN")
        )) {
            return true
        }
        return false
    }
}
