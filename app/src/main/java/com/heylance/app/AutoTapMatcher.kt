package com.heylance.app

object AutoTapMatcher {
    fun matches(raw: String, name: String, label: String): Boolean {
        val t = PhraseMatcher.normalize(raw)
        if (t.isEmpty()) return false
        val nameN = PhraseMatcher.normalize(name)
        val labelN = PhraseMatcher.normalize(label)
        if (labelN.isNotEmpty() && (t == labelN || t.startsWith("$labelN ") || t.contains("chat with $labelN"))) {
            return true
        }
        if (nameN.isNotEmpty() && (t == nameN || t.startsWith("$nameN ") || t.contains("chat with $nameN"))) {
            return true
        }
        return false
    }
}
