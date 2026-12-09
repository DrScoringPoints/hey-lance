package com.heylance.app

data class BotEntry(
    val id: String,
    val name: String,
    val description: String = "",
    val matchLabel: String = "",
    val type: Type = Type.GROK_BOT,
    val phrases: String = "",
    val isDefault: Boolean = false,
    /** null means follow the app-wide "Start dictation after opening" setting. */
    val startDictation: Boolean? = null,
) {
    enum class Type { GROK_BOT, GROK_APP }

    fun phraseList(): List<String> =
        phrases.split(',', '\n').map { it.trim() }.filter { it.isNotEmpty() }

    fun typeLabel(): String = when (type) {
        Type.GROK_BOT -> "Grok Bot chat"
        Type.GROK_APP -> "Open the Grok app"
    }

    fun shouldStartDictation(globalDefault: Boolean): Boolean = startDictation ?: globalDefault
}
