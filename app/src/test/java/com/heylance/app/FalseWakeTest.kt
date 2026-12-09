package com.heylance.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FalseWakeTest {
    private val roster = listOf(
        BotEntry("lance", "Lance", phrases = "hey lance", isDefault = true),
        BotEntry("senpai", "Senpai", phrases = "hey sen pie, hey sensei"),
        BotEntry("panther", "Panther", phrases = "hey panther"),
        BotEntry("grok", "Grok", type = BotEntry.Type.GROK_APP, phrases = "hey croak, open app"),
    )

    @Test
    fun partialJsonWordsAreParsedWithConfidence() {
        val json = """{"partial":"hey panther","partial_result":[{"conf":0.31,"end":0.5,"start":0.2,"word":"hey"},{"conf":0.22,"end":0.9,"start":0.5,"word":"panther"}]}"""
        val h = HeardResult.parse(json)
        assertEquals("hey panther", h.text)
        assertEquals(2, h.words.size)
        assertEquals(0.22, h.minConf!!, 1e-9)
    }

    @Test
    fun finalJsonStillParses() {
        val json = """{"result":[{"conf":0.99,"end":0.5,"start":0.2,"word":"hey"},{"conf":0.9,"end":0.9,"start":0.5,"word":"lance"}],"text":"hey lance"}"""
        val h = HeardResult.parse(json)
        assertEquals("hey lance", h.text)
        assertEquals(0.9, h.minConf!!, 1e-9)
    }

    @Test
    fun lowConfidencePartialNoLongerWakes() {
        val json = """{"partial":"hey panther","partial_result":[{"conf":0.31,"word":"hey"},{"conf":0.22,"word":"panther"}]}"""
        assertFalse(WakeGate.accept(HeardResult.parse(json), wakeSensitivity = 0, finalResult = false))
    }

    @Test
    fun confidentPartialStillWakesEarly() {
        val json = """{"partial":"hey lance","partial_result":[{"conf":0.99,"word":"hey"},{"conf":0.95,"word":"lance"}]}"""
        assertTrue(WakeGate.accept(HeardResult.parse(json), wakeSensitivity = 0, finalResult = false))
    }

    @Test
    fun partialWithoutAnyConfidenceWaitsForTheFinalResult() {
        val h = HeardResult("hey lance")
        assertFalse(WakeGate.accept(h, wakeSensitivity = 0, finalResult = false))
        assertTrue(WakeGate.accept(h, wakeSensitivity = 0, finalResult = true))
    }

    @Test
    fun grammarHasNoBareNamesUnlessPickerIsOpen() {
        val g = PhraseMatcher.grammarPhrases("hey lance", "open picker", roster, includeBareNames = false)
        assertTrue("hey lance" in g)
        assertTrue("hey panther" in g)
        assertTrue("hey sen pie" in g)
        assertTrue("open picker" in g)
        for (bare in listOf("lance", "panther", "senpai", "grok", "hey")) assertFalse(bare, bare in g)
        assertEquals(g.size, g.toSet().size)
        val open = PhraseMatcher.grammarPhrases("hey lance", "open picker", roster, includeBareNames = true)
        assertTrue("panther" in open)
    }

    @Test
    fun bareNamesAndBareHeyNeverOpenABot() {
        for (heard in listOf("panther", "lance", "julio", "hey", "sherry", "unk")) {
            assertNull(heard, PhraseMatcher.match(heard, "hey lance", "open picker", roster, false, false, true))
        }
        assertNotNull(PhraseMatcher.match("hey panther", "hey lance", "open picker", roster, false, false, true))
    }

    @Test
    fun staleDictationFlagExpiresSoTheMicComesBack() {
        ForegroundTracker.clearDictation()
        ForegroundTracker.setDictationUiActive(true, nowMs = 1_000L)
        assertTrue(ForegroundTracker.isDictationActive(nowMs = 5_000L))
        assertFalse(ForegroundTracker.isDictationActive(nowMs = 1_000L + ForegroundTracker.MAX_UI_ACTIVE_MS + 1))
        ForegroundTracker.clearDictation()
    }
}
