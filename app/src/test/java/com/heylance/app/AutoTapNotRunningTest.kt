package com.heylance.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2026-12-08 12:55 log: later wakes launched nothing and auto-tap never started. */
class AutoTapNotRunningTest {
    private val roster = listOf(
        BotEntry("lance", "Lance", matchLabel = "Lance · Gaming expert", phrases = "hey lance", isDefault = true),
        BotEntry("panther", "Panther", phrases = "hey panther"),
        BotEntry("grok", "Grok", type = BotEntry.Type.GROK_APP, phrases = "hey croak, open app"),
    )

    @Test
    fun staleAlreadyFrontDoesNotSkipTheLaunchWhenTheServiceIsGone() {
        // observed says Grok Bot is in front, but nothing is updating it.
        assertFalse(AutoTapHealth.shouldSkipLaunch(observedTargetInFront = true, serviceConnected = false))
        assertTrue(AutoTapHealth.shouldSkipLaunch(observedTargetInFront = true, serviceConnected = true))
        assertFalse(AutoTapHealth.shouldSkipLaunch(observedTargetInFront = false, serviceConnected = true))
    }

    @Test
    fun unansweredKickIsReportedAsStalled() {
        assertFalse(AutoTapHealth.kickStalled(postedAtMs = 1_000, ackAtMs = 1_100, nowMs = 9_000))
        assertFalse(AutoTapHealth.kickStalled(postedAtMs = 1_000, ackAtMs = 0, nowMs = 1_200))
        assertTrue(AutoTapHealth.kickStalled(postedAtMs = 1_000, ackAtMs = 0, nowMs = 2_600))
        assertTrue(AutoTapHealth.kickStalled(postedAtMs = 5_000, ackAtMs = 1_100, nowMs = 7_000))
        assertFalse(AutoTapHealth.kickStalled(postedAtMs = 0, ackAtMs = 0, nowMs = 7_000))
    }

    @Test
    fun wakeNeverOpensTheRegularGrokApp() {
        for (heard in listOf("hey croak", "open app", "hey grok")) {
            assertNull(heard, PhraseMatcher.match(heard, "hey lance", "open picker", roster, false, false, true))
        }
        val g = PhraseMatcher.grammarPhrases("hey lance", "open picker", roster, includeBareNames = true)
        assertFalse("hey croak" in g)
        assertFalse("open app" in g)
        assertFalse("grok" in g)
    }

    @Test
    fun botPhrasesWithoutHeyDoNotWake() {
        val bots = listOf(BotEntry("x", "Xeno", phrases = "xeno time, hey xeno"))
        assertNull(PhraseMatcher.match("xeno time", "hey lance", "open picker", bots, false, false, true))
        assertEquals("x", PhraseMatcher.match("hey xeno", "hey lance", "open picker", bots, false, false, true)!!.botId)
        assertEquals(listOf("hey xeno"), PhraseMatcher.voicePhrases(bots[0]))
    }

    @Test
    fun skipPickerDefaultIsNeverTheGrokApp() {
        val bots = listOf(
            BotEntry("grok", "Grok", type = BotEntry.Type.GROK_APP, phrases = "hey croak", isDefault = true),
            BotEntry("panther", "Panther", phrases = "hey panther"),
        )
        val m = PhraseMatcher.match("hey lance", "hey lance", "open picker", bots, skipPicker = true, pickerOpen = false)
        assertEquals("panther", m!!.botId)
    }

    @Test
    fun untitledChatThatWasTheLastTargetStartsDictationInsteadOfBack() {
        val chat = ScreenClassifier.Kind.CHAT
        assertEquals(
            AutoTapFlow.Action.START_DICTATION,
            AutoTapFlow.decide(chat, false, false, true, 0, headerShowsOtherBot = false, lastChatWasTarget = true),
        )
        assertEquals(
            AutoTapFlow.Action.DONE,
            AutoTapFlow.decide(chat, false, false, false, 0, headerShowsOtherBot = false, lastChatWasTarget = true),
        )
        // Another bot's title is visible: still go to the sidebar.
        assertEquals(
            AutoTapFlow.Action.OPEN_SIDEBAR,
            AutoTapFlow.decide(chat, false, false, true, 0, headerShowsOtherBot = true, lastChatWasTarget = true),
        )
        // No title and we do not know which chat this is: sidebar, not dictation.
        assertEquals(
            AutoTapFlow.Action.OPEN_SIDEBAR,
            AutoTapFlow.decide(chat, false, false, true, 0, headerShowsOtherBot = false, lastChatWasTarget = false),
        )
    }

    @Test
    fun headerBandFindsAnotherBotsTitleButNotLowerMessages() {
        val screen = ScreenClassifier.Screen(1080, 2340, 80)
        val nodes = listOf(
            ScreenClassifier.Node(text = "Panther", top = 120, bottom = 180),
            ScreenClassifier.Node(text = "ask Lance later", top = 1500, bottom = 1560),
            ScreenClassifier.Node(text = "Message", editable = true, className = "android.widget.EditText", top = 2100, bottom = 2200),
        )
        val others = listOf("Panther" to "Panther", "Beat" to "Beat")
        assertEquals("Panther", ScreenClassifier.headerBot(nodes, others, screen))
        assertFalse(ScreenClassifier.headerMatches(nodes, "Lance", "Lance · Gaming expert", screen))
        val untitled = nodes.drop(1)
        assertNull(ScreenClassifier.headerBot(untitled, others, screen))
        assertEquals(listOf("Panther"), ScreenClassifier.topBandLabels(nodes, screen))
    }
}
