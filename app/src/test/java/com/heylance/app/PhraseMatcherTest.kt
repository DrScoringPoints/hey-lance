package com.heylance.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhraseMatcherTest {
    private val bots = listOf(
        BotEntry("alpha", "Alpha", phrases = "hey alpha", isDefault = true),
        BotEntry("beta", "Beta", phrases = "hey beta, hey bay"),
        BotEntry("grok", "Grok", type = BotEntry.Type.GROK_APP, phrases = "hey croak, open app"),
    )

    @Test
    fun openPickerPhraseWins() {
        val m = PhraseMatcher.match("please open picker now", "hey lance", "open picker", bots, skipPicker = false, pickerOpen = false)
        assertEquals(PhraseActionKind.OPEN_PICKER, m!!.kind)
    }

    @Test
    fun wakeOpensPickerWhenSkipIsOff() {
        val m = PhraseMatcher.match("hey lance", "hey lance", "open picker", bots, skipPicker = false, pickerOpen = false)
        assertEquals(PhraseActionKind.OPEN_PICKER, m!!.kind)
    }

    @Test
    fun wakeOpensDefaultBotWhenSkipIsOn() {
        val m = PhraseMatcher.match("hey lance", "hey lance", "open picker", bots, skipPicker = true, pickerOpen = false)
        assertEquals(PhraseActionKind.OPEN_BOT, m!!.kind)
        assertEquals("alpha", m.botId)
    }

    @Test
    fun moreSpecificBotPhraseBeatsWake() {
        val bot = BotEntry("long", "Long", phrases = "hey lance alpha")
        val m = PhraseMatcher.match(
            "hey lance alpha", "hey lance", "open picker",
            bots + bot, skipPicker = false, pickerOpen = false
        )
        assertEquals(PhraseActionKind.OPEN_BOT, m!!.kind)
        assertEquals("long", m.botId)
    }

    @Test
    fun botAliasMatches() {
        val m = PhraseMatcher.match("hey croak", "hey lance", "open picker", bots, skipPicker = false, pickerOpen = false)
        assertEquals("grok", m!!.botId)
    }

    @Test
    fun pickerOpenAllowsBareName() {
        val m = PhraseMatcher.match("beta", "hey lance", "open picker", bots, skipPicker = false, pickerOpen = true)
        assertEquals("beta", m!!.botId)
    }

    @Test
    fun normalizeStripsPunctuation() {
        assertEquals("hey alpha", PhraseMatcher.normalize("Hey, Alpha!"))
        assertTrue(PhraseMatcher.containsPhrase("I said hey alpha today", "hey alpha"))
    }

    @Test
    fun unknownSpeechReturnsNull() {
        assertNull(PhraseMatcher.match("good morning", "hey lance", "open picker", bots, false, false))
    }
}
