package com.heylance.app

import android.content.Context
import java.io.InputStream

object Vocab {
    @Volatile
    private var words: Set<String>? = null

    fun ensureLoaded(context: Context) {
        if (words != null) return
        synchronized(this) {
            if (words != null) return
            words = load(context.assets.open("vosk-words.txt"))
        }
    }

    fun load(stream: InputStream): Set<String> {
        return stream.bufferedReader().use { reader ->
            reader.lineSequence()
                .map { it.trim().lowercase() }
                .filter { it.isNotEmpty() }
                .toSet()
        }
    }

    fun useForTests(set: Set<String>) {
        words = set
    }

    fun isLoaded(): Boolean = words != null

    fun contains(word: String): Boolean {
        val set = words ?: return true // if not loaded, do not warn
        return set.contains(PhraseMatcher.normalize(word).split(" ").firstOrNull() ?: "")
    }

    fun unknownWords(phrase: String): List<String> {
        val set = words ?: return emptyList()
        return PhraseMatcher.normalize(phrase)
            .split(" ")
            .filter { it.isNotEmpty() && it !in set }
            .distinct()
    }
}
