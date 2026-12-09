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
    fun resultWithoutAnyConfidenceNeverWakes() {
        val h = HeardResult("hey lance")
        assertFalse(WakeGate.accept(h, wakeSensitivity = 0, finalResult = false))
        // 2.0.12: a final with no word confidence is rejected too.
        assertFalse(WakeGate.accept(h, wakeSensitivity = 0, finalResult = true))
        assertFalse(WakeGate.accept(h, wakeSensitivity = 2, finalResult = true))
        assertEquals("no-confidence", WakeGate.rejectReason(h, 0))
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

    private val devinRoster = listOf(
        BotEntry("lance", "Lance", phrases = "hey lance", isDefault = true),
        BotEntry("egg", "dr eggbot", phrases = "hey egg bot, hey dr egg bot"),
        BotEntry("panther", "Panther", phrases = "hey panther"),
    )

    private fun phraseMatch(heard: String) = PhraseMatcher.match(
        heard, "hey lance", "open picker", devinRoster,
        skipPicker = false, pickerOpen = false, finalResult = true,
    )

    /** Same decision ListeningService.checkHeard makes: gate ok AND a phrase matched. */
    private fun wakes(json: String, ended: Boolean = true, sens: Int = 0): Boolean {
        val h = HeardResult.parse(json)
        return WakeGate.accept(h, sens, finalResult = ended) && phraseMatch(h.text) != null
    }

    @Test
    fun confidentHeyDrEggbotStillWakes() {
        val json = """{"result":[{"conf":0.98,"word":"hey"},{"conf":0.93,"word":"dr"},{"conf":0.95,"word":"eggbot"}],"text":"hey dr eggbot"}"""
        assertTrue(wakes(json))
        assertEquals("egg", phraseMatch("hey dr eggbot")!!.botId)
        assertTrue(wakes("""{"partial":"hey dr egg bot","partial_result":[{"conf":0.97,"word":"hey"},{"conf":0.9,"word":"dr"},{"conf":0.92,"word":"egg"},{"conf":0.9,"word":"bot"}]}""", ended = false))
    }

    @Test
    fun confidentHeyLanceStillWakes() {
        val json = """{"result":[{"conf":0.99,"word":"hey"},{"conf":0.96,"word":"lance"}],"text":"hey lance"}"""
        assertTrue(wakes(json))
        assertEquals("lance", phraseMatch("hey lance")!!.botId)
    }

    @Test
    fun unkMixedIntoThePhraseIsRejected() {
        val json = """{"result":[{"conf":0.99,"word":"[unk]"},{"conf":0.95,"word":"hey"},{"conf":0.9,"word":"dr"},{"conf":0.9,"word":"eggbot"}],"text":"[unk] hey dr eggbot"}"""
        assertNotNull(phraseMatch("[unk] hey dr eggbot"))
        assertFalse(wakes(json))
        assertEquals("unk-token", WakeGate.rejectReason(HeardResult.parse(json), 0))
    }

    @Test
    fun wordListThatDoesNotSpellTheTextIsRejected() {
        // Text claims the wake phrase, but the words Vosk scored are other speech.
        val json = """{"result":[{"conf":0.9,"word":"how"},{"conf":0.9,"word":"are"},{"conf":0.9,"word":"they"},{"conf":0.9,"word":"boy"}],"text":"hey dr eggbot"}"""
        assertFalse(wakes(json))
        assertEquals("words-differ-from-text", WakeGate.rejectReason(HeardResult.parse(json), 0))
    }

    @Test
    fun finalPhraseWithWordsButNoConfidenceIsRejected() {
        val json = """{"result":[{"word":"hey"},{"word":"dr"},{"word":"eggbot"}],"text":"hey dr eggbot"}"""
        assertFalse(wakes(json))
        assertEquals("no-confidence", WakeGate.rejectReason(HeardResult.parse(json), 0))
    }

    @Test
    fun ordinarySentenceAboutDesertEdgeDoesNotWakeAnyBot() {
        // Devin: "I couldn't believe Desert Edge and Desert Mountain were staying in 5A ... how are they? Boy"
        for (heard in listOf(
            "i couldn't believe desert edge and desert mountain were staying in 5a",
            "how are they boy",
            "how are they",
            "desert edge",
            "they boy",
            "edge boy",
            "hey boy",
            "hey they",
            "egg",
            "bot",
            "dr",
        )) {
            assertNull(heard, phraseMatch(heard))
            assertNull(heard, PhraseMatcher.match(heard, "hey lance", "open picker", devinRoster, false, false, false))
        }
        // If Vosk's grammar snaps that speech onto "hey dr eggbot" but marks the rest unknown, reject.
        val snapped = """{"result":[{"conf":0.8,"word":"[unk]"},{"conf":0.7,"word":"[unk]"},{"conf":0.9,"word":"hey"},{"conf":0.85,"word":"dr"},{"conf":0.8,"word":"eggbot"},{"conf":0.6,"word":"[unk]"}],"text":"[unk] [unk] hey dr eggbot [unk]"}"""
        assertFalse(wakes(snapped))
    }
}
