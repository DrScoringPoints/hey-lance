package com.heylance.app

/**
 * What auto-tap should do after classifying the current Grok Bot screen.
 * Keeps "already in the target chat" and "do not click the header" in
 * pure logic so it can be unit-tested with node trees.
 */
object AutoTapFlow {
    enum class Action {
        /** Already in the target chat; tap the gray composer mic. */
        START_DICTATION,
        /** Already in the target chat and dictation is off; do nothing. */
        DONE,
        /** Visible roster row is the target; click that row only. */
        CLICK_ROW,
        /** Roster is open but the row is off-screen; walk the list. */
        WALK_LIST,
        /** In a different chat; open the sidebar or go back to home. */
        OPEN_SIDEBAR,
        /** Profile or other non-chat page; press Back and re-evaluate. */
        BACK,
        STOP,
    }

    fun decide(
        screen: ScreenClassifier.Kind,
        targetHeaderMatches: Boolean,
        rowVisibleInRoster: Boolean,
        wantDictation: Boolean,
        backTries: Int,
        maxBackTries: Int = ScreenClassifier.MAX_BACK_TRIES,
        /** The top band names a different roster bot (so this is surely another chat). */
        headerShowsOtherBot: Boolean = true,
        /** The last chat auto-tap reached was this same target bot. */
        lastChatWasTarget: Boolean = false,
    ): Action {
        if (screen == ScreenClassifier.Kind.PROFILE || screen == ScreenClassifier.Kind.OTHER) {
            return if (backTries < maxBackTries) Action.BACK else Action.STOP
        }
        if (screen == ScreenClassifier.Kind.CHAT) {
            if (targetHeaderMatches) {
                return if (wantDictation) Action.START_DICTATION else Action.DONE
            }
            // No title exposed at all, and the last chat we opened was this bot:
            // Grok Bot reopens the last chat, so this is the target. Start
            // dictation instead of backing out (2.0.8 pressed Back here).
            if (!headerShowsOtherBot && lastChatWasTarget) {
                return if (wantDictation) Action.START_DICTATION else Action.DONE
            }
            // A different bot's chat: never click the (wrong) header.
            // OPEN_SIDEBAR can fall back to Back, so it shares the Back budget.
            return if (backTries < maxBackTries) Action.OPEN_SIDEBAR else Action.STOP
        }
        // HOME / sidebar — only click a row inside the roster.
        if (rowVisibleInRoster) return Action.CLICK_ROW
        return Action.WALK_LIST
    }
}
