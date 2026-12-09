package com.heylance.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenClassifierTest {
    private val screen = ScreenClassifier.Screen(width = 1440, height = 3120, insetTop = 100)

    private fun n(
        text: String = "",
        desc: String = "",
        hint: String = "",
        viewId: String = "",
        className: String = "",
        clickable: Boolean = false,
        editable: Boolean = false,
        scrollable: Boolean = false,
        left: Int = 0,
        top: Int = 0,
        right: Int = 200,
        bottom: Int = 80,
        containerId: String = "",
    ) = ScreenClassifier.Node(
        text = text,
        contentDescription = desc,
        hint = hint,
        viewId = viewId,
        className = className,
        clickable = clickable,
        editable = editable,
        scrollable = scrollable,
        left = left,
        top = top,
        right = right,
        bottom = bottom,
        containerId = containerId,
    )

    /** Modeled on the 2026-12-06 screenshot of Lance's bot profile/info page. */
    private fun profileLance(): List<ScreenClassifier.Node> = listOf(
        n(desc = "Back", clickable = true, top = 100, bottom = 200, left = 0, right = 140),
        n(desc = "Share", clickable = true, top = 100, bottom = 200, left = 1100, right = 1240),
        n(desc = "More options", clickable = true, top = 100, bottom = 200, left = 1240, right = 1380),
        n(text = "Lance · Gaming expert", clickable = true, top = 520, bottom = 640, left = 200, right = 1240),
        n(text = "Edit", clickable = true, top = 780, bottom = 900, left = 80, right = 400),
        n(text = "Library", clickable = true, top = 1100, bottom = 1240),
        n(text = "Computer", clickable = true, top = 1260, bottom = 1400),
        n(text = "Add to Slack", clickable = true, top = 1420, bottom = 1560),
        n(text = "Routines", clickable = true, top = 1580, bottom = 1720),
        n(text = "Skills", clickable = true, top = 1740, bottom = 1880),
        n(text = "Notifications", clickable = true, top = 1900, bottom = 2040),
    )

    private fun chatLance(): List<ScreenClassifier.Node> = listOf(
        n(desc = "Open navigation", clickable = true, top = 100, bottom = 200, left = 0, right = 140),
        // Clickable chat title — 2.0.4 wrongly treated this as a roster row.
        n(text = "Lance · Gaming expert", clickable = true, top = 100, bottom = 200, left = 200, right = 1100),
        n(
            viewId = "ai.x.grok.bot:id/message_list",
            scrollable = true,
            top = 220,
            bottom = 2700,
            left = 0,
            right = 1440,
        ),
        n(text = "Hello from a previous turn", top = 400, bottom = 520, containerId = "ai.x.grok.bot:id/message_list"),
        n(
            editable = true,
            className = "android.widget.EditText",
            hint = "Message",
            top = 2720,
            bottom = 2880,
            left = 40,
            right = 900,
        ),
        n(desc = "Dictate", clickable = true, top = 2720, bottom = 2880, left = 920, right = 1040),
        n(desc = "Voice mode", clickable = true, top = 2720, bottom = 2880, left = 1060, right = 1180),
        n(desc = "Send", clickable = true, top = 2720, bottom = 2880, left = 1200, right = 1320),
    )

    private fun homeRoster(vararg labels: String): List<ScreenClassifier.Node> {
        val rosterId = "ai.x.grok.bot:id/home-roster-scroll"
        val out = mutableListOf(
            n(editable = true, className = "android.widget.EditText", hint = "Search", top = 100, bottom = 200),
            n(viewId = rosterId, scrollable = true, top = 220, bottom = 3000, left = 0, right = 1440),
        )
        var y = 240
        for (label in labels) {
            out += n(
                text = label,
                clickable = true,
                top = y,
                bottom = y + 160,
                left = 40,
                right = 1400,
                containerId = rosterId,
            )
            y += 180
        }
        return out
    }

    @Test
    fun classifiesProfileFromScreenshotTree() {
        assertEquals(ScreenClassifier.Kind.PROFILE, ScreenClassifier.classify(profileLance()))
    }

    @Test
    fun classifiesChatWithComposerAndNoRoster() {
        assertEquals(ScreenClassifier.Kind.CHAT, ScreenClassifier.classify(chatLance()))
    }

    @Test
    fun classifiesHomeEvenWhenSearchBoxIsEditable() {
        val nodes = homeRoster("Lance · Gaming expert", "Panther", "Julio · Financial Planner")
        assertEquals(ScreenClassifier.Kind.HOME, ScreenClassifier.classify(nodes))
    }

    @Test
    fun chatMessageListIsNotTreatedAsRoster() {
        assertEquals(ScreenClassifier.Kind.CHAT, ScreenClassifier.classify(chatLance()))
        assertNull(ScreenClassifier.findRosterRow(chatLance(), "Lance", "Lance · Gaming expert"))
    }

    @Test
    fun neverSelectsChatHeaderAsARosterRow() {
        val row = ScreenClassifier.findRosterRow(chatLance(), "Lance", "Lance · Gaming expert")
        assertNull(row)
    }

    @Test
    fun neverSelectsProfileTitleAsARosterRow() {
        assertNull(ScreenClassifier.findRosterRow(profileLance(), "Lance", "Lance · Gaming expert"))
    }

    @Test
    fun findsTargetOnlyInsideRoster() {
        val nodes = homeRoster("Julio · Financial Planner", "Lance · Gaming expert", "Panther")
        val lance = ScreenClassifier.findRosterRow(nodes, "Lance", "Lance · Gaming expert")
        assertNotNull(lance)
        assertEquals("Lance · Gaming expert", lance!!.text)
        val panther = ScreenClassifier.findRosterRow(nodes, "Panther", "Panther")
        assertNotNull(panther)
        assertEquals("Panther", panther!!.text)
        assertNull(ScreenClassifier.findRosterRow(nodes, "Pegasus", "Pegasus"))
    }

    @Test
    fun headerMatchesUsesTopBandOnChat() {
        assertTrue(ScreenClassifier.headerMatches(chatLance(), "Lance", "Lance · Gaming expert", screen))
        assertFalse(ScreenClassifier.headerMatches(chatLance(), "Panther", "Panther", screen))
    }

    @Test
    fun alreadyInTargetChatStartsDictationAndDoesNotClick() {
        val kind = ScreenClassifier.classify(chatLance())
        val headerOk = ScreenClassifier.headerMatches(chatLance(), "Lance", "Lance · Gaming expert", screen)
        val row = ScreenClassifier.findRosterRow(chatLance(), "Lance", "Lance · Gaming expert") != null
        assertEquals(ScreenClassifier.Kind.CHAT, kind)
        assertTrue(headerOk)
        assertFalse(row)
        val action = AutoTapFlow.decide(
            screen = kind,
            targetHeaderMatches = headerOk,
            rowVisibleInRoster = row,
            wantDictation = true,
            backTries = 0,
        )
        assertEquals(AutoTapFlow.Action.START_DICTATION, action)
    }

    @Test
    fun alreadyInTargetChatWithoutDictationStops() {
        val action = AutoTapFlow.decide(
            screen = ScreenClassifier.Kind.CHAT,
            targetHeaderMatches = true,
            rowVisibleInRoster = false,
            wantDictation = false,
            backTries = 0,
        )
        assertEquals(AutoTapFlow.Action.DONE, action)
    }

    @Test
    fun differentBotChatOpensSidebarInsteadOfClickingHeader() {
        val kind = ScreenClassifier.classify(chatLance())
        val headerOk = ScreenClassifier.headerMatches(chatLance(), "Panther", "Panther", screen)
        val row = ScreenClassifier.findRosterRow(chatLance(), "Panther", "Panther") != null
        assertEquals(ScreenClassifier.Kind.CHAT, kind)
        assertFalse(headerOk)
        assertFalse(row)
        val action = AutoTapFlow.decide(
            screen = kind,
            targetHeaderMatches = headerOk,
            rowVisibleInRoster = row,
            wantDictation = true,
            backTries = 0,
        )
        assertEquals(AutoTapFlow.Action.OPEN_SIDEBAR, action)
    }

    @Test
    fun profilePagePressesBack() {
        val kind = ScreenClassifier.classify(profileLance())
        val action = AutoTapFlow.decide(
            screen = kind,
            targetHeaderMatches = ScreenClassifier.headerMatches(
                profileLance(), "Lance", "Lance · Gaming expert", screen
            ),
            rowVisibleInRoster = false,
            wantDictation = true,
            backTries = 0,
        )
        assertEquals(AutoTapFlow.Action.BACK, action)
    }

    @Test
    fun profilePageStopsAfterBoundedBackTries() {
        val action = AutoTapFlow.decide(
            screen = ScreenClassifier.Kind.PROFILE,
            targetHeaderMatches = true,
            rowVisibleInRoster = false,
            wantDictation = true,
            backTries = ScreenClassifier.MAX_BACK_TRIES,
        )
        assertEquals(AutoTapFlow.Action.STOP, action)
    }

    @Test
    fun otherNonChatPageAlsoGoesBack() {
        val action = AutoTapFlow.decide(
            screen = ScreenClassifier.Kind.OTHER,
            targetHeaderMatches = false,
            rowVisibleInRoster = false,
            wantDictation = false,
            backTries = 1,
        )
        assertEquals(AutoTapFlow.Action.BACK, action)
    }

    @Test
    fun homeClicksVisibleRosterRow() {
        val nodes = homeRoster("Lance · Gaming expert", "Panther")
        val action = AutoTapFlow.decide(
            screen = ScreenClassifier.classify(nodes),
            targetHeaderMatches = false,
            rowVisibleInRoster = ScreenClassifier.findRosterRow(nodes, "Panther", "Panther") != null,
            wantDictation = true,
            backTries = 0,
        )
        assertEquals(AutoTapFlow.Action.CLICK_ROW, action)
    }

    @Test
    fun homeWalksListWhenTargetIsOffScreen() {
        val nodes = homeRoster("Lance · Gaming expert", "Julio · Financial Planner")
        val action = AutoTapFlow.decide(
            screen = ScreenClassifier.classify(nodes),
            targetHeaderMatches = false,
            rowVisibleInRoster = ScreenClassifier.findRosterRow(nodes, "Panther", "Panther") != null,
            wantDictation = true,
            backTries = 0,
        )
        assertEquals(AutoTapFlow.Action.WALK_LIST, action)
    }

    @Test
    fun aChatMessageMentioningSkillsIsNotAProfile() {
        val nodes = chatLance() + n(
            text = "I added new skills to the routine yesterday and told the library",
            top = 600,
            bottom = 800,
            containerId = "ai.x.grok.bot:id/message_list",
        )
        assertEquals(ScreenClassifier.Kind.CHAT, ScreenClassifier.classify(nodes))
    }
}
