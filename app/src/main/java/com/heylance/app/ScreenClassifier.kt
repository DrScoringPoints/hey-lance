package com.heylance.app

/**
 * Classifies the Grok Bot foreground screen so auto-tap does not mistake a
 * chat title or a bot profile page for a sidebar roster row.
 *
 * Observed 2.0.4 failure (2026-12-06): inside Lance's chat, the header
 * "Lance · Gaming expert" was treated as a roster row and clicked, which
 * opened the bot profile (Edit, Library, Computer, Add to Slack, Routines,
 * Skills, Notifications).
 */
object ScreenClassifier {
    enum class Kind { HOME, CHAT, PROFILE, OTHER }

    const val MAX_BACK_TRIES = 3

    data class Node(
        val text: String = "",
        val contentDescription: String = "",
        val hint: String = "",
        val viewId: String = "",
        val className: String = "",
        val clickable: Boolean = false,
        val editable: Boolean = false,
        val scrollable: Boolean = false,
        val left: Int = 0,
        val top: Int = 0,
        val right: Int = 0,
        val bottom: Int = 0,
        /** viewId of a roster ancestor, if this node is inside the sidebar list. */
        val containerId: String = "",
    ) {
        fun blob(): String = PhraseMatcher.normalize(
            listOf(text, contentDescription, hint, viewId.substringAfterLast('/')).joinToString(" ")
        )

        fun label(): String = PhraseMatcher.normalize(text.ifBlank { contentDescription })

        fun inRoster(): Boolean = isRosterId(viewId) || isRosterId(containerId)
    }

    data class Screen(
        val width: Int = 1080,
        val height: Int = 2340,
        val insetTop: Int = 80,
    )

    private val profileMarkers = listOf(
        "library", "computer", "add to slack", "routines", "skills", "notifications",
    )

    fun isRosterId(id: String): Boolean {
        val n = PhraseMatcher.normalize(id.substringAfterLast('/').replace('-', ' ').replace('_', ' '))
        val raw = id.lowercase()
        return raw.contains("home-roster") || n.contains("home roster")
    }

    fun classify(nodes: List<Node>): Kind {
        if (nodes.any { it.inRoster() || isRosterId(it.viewId) }) return Kind.HOME
        if (isProfile(nodes)) return Kind.PROFILE
        if (hasComposer(nodes)) return Kind.CHAT
        return Kind.OTHER
    }

    fun hasComposer(nodes: List<Node>): Boolean =
        nodes.any { node ->
            node.editable ||
                node.className.contains("EditText") ||
                node.className.contains("textfield", ignoreCase = true)
        }

    fun isProfile(nodes: List<Node>): Boolean {
        // Match short chrome labels from the profile/info page, not long
        // chat message bodies that happen to mention a word like "skills".
        val shortLabels = nodes.map { it.label() }.filter { it.isNotEmpty() && it.length <= 40 && it.split(' ').size <= 4 }
        val hasEdit = shortLabels.any { it == "edit" }
        val markers = profileMarkers.count { marker -> shortLabels.any { it == marker } }
        return hasEdit && markers >= 2
    }

    /**
     * True when a top-of-screen title/header names the target bot.
     * Only looks at the header band — never "the row isn't on screen, so
     * this must already be the chat."
     */
    fun headerMatches(
        nodes: List<Node>,
        name: String,
        label: String,
        screen: Screen = Screen(),
    ): Boolean {
        val cutoff = screen.insetTop + (screen.height * 0.28).toInt()
        return nodes.any { node ->
            node.top <= cutoff &&
                listOf(node.text, node.contentDescription).any { ClickPolicy.headerMatches(it, name, label) }
        }
    }

    /** First other bot whose name or label is in the header band, or null if none is. */
    fun headerBot(
        nodes: List<Node>,
        bots: List<Pair<String, String>>,
        screen: Screen = Screen(),
    ): String? = bots.firstOrNull { (name, label) -> headerMatches(nodes, name, label, screen) }?.first

    /** Short visible labels in the header band, for the auto-tap log. */
    fun topBandLabels(nodes: List<Node>, screen: Screen = Screen(), max: Int = 8): List<String> {
        val cutoff = screen.insetTop + (screen.height * 0.28).toInt()
        return nodes.asSequence()
            .filter { it.top <= cutoff && it.bottom > it.top }
            .map { (it.text.ifBlank { it.contentDescription }).trim().replace('\n', ' ') }
            .filter { it.isNotEmpty() }
            .map { if (it.length > 40) it.take(40) + "…" else it }
            .distinct()
            .take(max)
            .toList()
    }

    /** Roster rows only. The chat title and profile heading are never returned. */
    fun findRosterRow(nodes: List<Node>, name: String, label: String): Node? {
        return nodes.firstOrNull { node ->
            node.inRoster() &&
                listOf(node.text, node.contentDescription, node.hint).any { AutoTapMatcher.matches(it, name, label) }
        }
    }
}
