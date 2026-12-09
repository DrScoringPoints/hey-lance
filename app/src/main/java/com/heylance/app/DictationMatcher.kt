package com.heylance.app

/**
 * Finds Grok Bot's in-composer speech-to-text (gray mic) button and
 * avoids the orange voice/call button and Send. October 2026: Devin
 * asked to tap the gray mic just before the orange voice button once,
 * never Send. Official Grok Bot copy: "tap the mic" for dictation in
 * the composer.
 */
object DictationMatcher {
    enum class Kind { DICTATION, VOICE_MODE, SEND, SIDEBAR, OTHER }

    data class Node(
        val text: String = "",
        val contentDescription: String = "",
        val hint: String = "",
        val viewId: String = "",
        val clickable: Boolean = true,
        val editable: Boolean = false,
        val left: Int = 0,
        val top: Int = 0,
        val right: Int = 0,
        val bottom: Int = 0,
    ) {
        val cx: Int get() = (left + right) / 2
        val cy: Int get() = (top + bottom) / 2
        val width: Int get() = (right - left).coerceAtLeast(0)
        val height: Int get() = (bottom - top).coerceAtLeast(0)
        fun hasArea(): Boolean = width > 0 && height > 0
        fun blob(): String = PhraseMatcher.normalize(
            listOf(text, contentDescription, hint, viewId.substringAfterLast('/')).joinToString(" ")
        )
        fun label(): String = PhraseMatcher.normalize(contentDescription.ifBlank { text }.ifBlank { hint })
    }

    private val dictationPhrases = listOf(
        "start dictation", "dictate", "dictation", "voice input", "start voice input",
        "hold to talk", "hold to dictate", "speech to text", "voice typing",
        "transcribe", "start speaking", "microphone", "mic",
    )
    private val voiceModePhrases = listOf(
        "voice mode", "live voice", "voice call", "start voice", "start voice chat",
        "voice chat", "talk to", "conversation mode", "call bot", "orange voice",
    )
    private val sendPhrases = listOf("send", "submit", "post message", "deliver")
    private val sidebarPhrases = listOf(
        "open navigation", "open drawer", "open menu", "open sidebar",
        "navigation drawer", "show chats", "chats", "conversations",
        "chat list", "history", "menu", "sidebar",
    )
    /** Only stop/cancel chrome. "Start dictation" and a lone "listening" are not active. */
    private val activeUiPhrases = listOf(
        "stop dictation", "cancel dictation", "stop recording", "stop listening",
        "release to send", "swipe to cancel",
    )

    fun classify(node: Node): Kind {
        val t = node.blob()
        if (!node.hasArea()) return Kind.OTHER
        if (t.isEmpty()) return Kind.OTHER
        if (sendPhrases.any { PhraseMatcher.containsPhrase(t, it) || t == it }) return Kind.SEND
        if (voiceModePhrases.any { PhraseMatcher.containsPhrase(t, it) || t == it }) return Kind.VOICE_MODE
        // Bare "voice" is the orange voice button; leave it alone.
        if (t == "voice" || t.endsWith(" voice") && !t.contains("input") && !t.contains("typing")) {
            return Kind.VOICE_MODE
        }
        if (dictationPhrases.any { PhraseMatcher.containsPhrase(t, it) || t == it }) return Kind.DICTATION
        val id = PhraseMatcher.normalize(node.viewId.substringAfterLast('/'))
        if (id.contains("send") || id.contains("submit")) return Kind.SEND
        if (id.contains("voice_mode") || id.contains("voicemode") || id.contains("live_voice")) return Kind.VOICE_MODE
        if (id.contains("dictate") || id.contains("dictation") || id.contains("stt") ||
            id.contains("voice_input") || id.contains("composer_mic") ||
            (id.contains("mic") && !id.contains("voice_mode"))
        ) {
            return Kind.DICTATION
        }
        if (sidebarPhrases.any { PhraseMatcher.containsPhrase(t, it) || t == it }) return Kind.SIDEBAR
        return Kind.OTHER
    }

    fun pickDictationButton(nodes: List<Node>): Node? {
        val dictation = nodes.filter { it.clickable && it.hasArea() && classify(it) == Kind.DICTATION }
        val start = dictation.filter { it.label() == "start dictation" || it.blob().contains("start dictation") }
        if (start.isNotEmpty()) return start.minByOrNull { it.left }
        val voice = nodes.filter { it.hasArea() && classify(it) == Kind.VOICE_MODE }
        if (dictation.isNotEmpty() && voice.isNotEmpty()) {
            // Gray mic sits just before (left of) the orange voice button on the same row.
            val voiceLeft = voice.minOf { it.left }
            val leftOfVoice = dictation.filter {
                it.right <= voiceLeft + 24 && kotlin.math.abs(it.cy - voice.minOf { v -> v.cy }) < 80
            }
            if (leftOfVoice.isNotEmpty()) {
                return leftOfVoice.maxByOrNull { it.left }
            }
        }
        if (dictation.isNotEmpty()) return dictation.minByOrNull { it.left }
        return pickUnlabeledComposerMic(nodes)
    }

    /** Clickable nodes in the same horizontal band as the composer text field. */
    fun composerRow(nodes: List<Node>): List<Node> {
        val composer = nodes.filter { it.editable }.maxByOrNull { it.bottom } ?: return emptyList()
        val top = composer.top - 48
        val bottom = composer.bottom + 48
        return nodes.filter { it.bottom > top && it.top < bottom }
    }

    /**
     * The gray mic is often an unlabeled icon in the composer row, immediately
     * left of the orange voice button or of Send.
     */
    fun pickUnlabeledComposerMic(nodes: List<Node>): Node? {
        val row = composerRow(nodes)
        if (row.isEmpty()) return null
        val voice = row.filter { classify(it) == Kind.VOICE_MODE }
        val send = row.filter { classify(it) == Kind.SEND }
        val skip = (voice + send).toSet()
        val icons = row.filter { node ->
            node.clickable &&
                node !in skip &&
                !node.editable &&
                classify(node) != Kind.SIDEBAR &&
                (node.right - node.left) in 1..220 &&
                (node.bottom - node.top) in 1..220
        }
        if (voice.isNotEmpty()) {
            val voiceLeft = voice.minOf { it.left }
            val voiceCy = voice.minOf { it.cy }
            val leftOfVoice = icons.filter {
                it.right <= voiceLeft + 24 && kotlin.math.abs(it.cy - voiceCy) < 80
            }
            if (leftOfVoice.isNotEmpty()) return leftOfVoice.maxByOrNull { it.left }
        }
        if (send.isNotEmpty()) {
            val sendLeft = send.minOf { it.left }
            val sendCy = send.minOf { it.cy }
            val leftOfSend = icons.filter {
                it.right <= sendLeft + 24 && kotlin.math.abs(it.cy - sendCy) < 80
            }
            if (leftOfSend.isNotEmpty()) return leftOfSend.maxByOrNull { it.left }
        }
        return null
    }

    fun describe(node: Node): String {
        val id = node.viewId.substringAfterLast('/')
        return buildString {
            append("kind=").append(classify(node))
            append(" text=[").append(node.text).append(']')
            append(" desc=[").append(node.contentDescription).append(']')
            append(" hint=[").append(node.hint).append(']')
            append(" id=").append(id)
            append(" click=").append(node.clickable)
            append(" edit=").append(node.editable)
            append(" bounds=").append(node.left).append(',').append(node.top)
            append('-').append(node.right).append(',').append(node.bottom)
        }
    }

    fun pickSidebarControl(nodes: List<Node>): Node? =
        nodes.firstOrNull { it.clickable && it.hasArea() && classify(it) == Kind.SIDEBAR }

    /**
     * True only when stop/cancel chrome is on screen. "Start dictation" means
     * the mic is idle and must be tapped. Loose words like "listening" in a
     * transcript or our own mic-yield state must not count.
     */
    fun isDictationUiActive(nodes: List<Node>): Boolean {
        return nodes.any { node ->
            if (!node.hasArea()) return@any false
            val label = node.label()
            val blob = node.blob()
            if (label == "start dictation" || blob.contains("start dictation")) return@any false
            if (label.length > 40 && blob.length > 40) return@any false
            activeUiPhrases.any { PhraseMatcher.containsPhrase(label, it) || label == it ||
                PhraseMatcher.containsPhrase(blob, it) || blob == it }
        }
    }
}
