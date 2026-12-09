package com.heylance.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Test

class WakeGateTest {
    private val roster = listOf(
        BotEntry("lance", "Lance", phrases = "hey lance", isDefault = true),
        BotEntry("panther", "Panther", phrases = "hey panther"),
    )

    @Test
    fun bareHeyIsRejected() {
        assertTrue(WakeGate.isBareHey("hey"))
        assertTrue(WakeGate.isBareHey("Hey!"))
        assertTrue(WakeGate.isBareHey("hey hey"))
        assertFalse(WakeGate.isBareHey("hey lance"))
        assertFalse(WakeGate.accept(HeardResult("hey"), wakeSensitivity = 0))
        assertFalse(WakeGate.accept(HeardResult("hey"), wakeSensitivity = 2))
    }

    @Test
    fun bareHeyDoesNotOpenPicker() {
        assertNull(
            PhraseMatcher.match(
                "hey", "hey lance", "open picker", roster,
                skipPicker = false, pickerOpen = false, finalResult = true,
            )
        )
    }

    @Test
    fun lowConfidenceHeyLanceIsRejected() {
        val heard = HeardResult(
            "hey lance",
            listOf(HeardResult.Word("hey", 0.9), HeardResult.Word("lance", 0.20)),
        )
        assertFalse(WakeGate.accept(heard, wakeSensitivity = 0))
        assertFalse(WakeGate.accept(heard, wakeSensitivity = 1))
    }

    @Test
    fun realHeyLanceWithConfidenceIsAccepted() {
        val heard = HeardResult(
            "hey lance",
            listOf(HeardResult.Word("hey", 0.95), HeardResult.Word("lance", 0.88)),
        )
        assertTrue(WakeGate.accept(heard, wakeSensitivity = 0))
        val m = PhraseMatcher.match(
            heard.text, "hey lance", "open picker", roster,
            skipPicker = false, pickerOpen = false, finalResult = true,
        )
        assertEquals(PhraseActionKind.OPEN_BOT, m!!.kind)
        assertEquals("lance", m.botId)
    }

    @Test
    fun missingConfidenceStillAllowsCompletePhrase() {
        assertTrue(WakeGate.accept(HeardResult("hey panther"), wakeSensitivity = 0))
    }

    @Test
    fun falseCooldownAppliesAfterAReject() {
        assertTrue(WakeGate.inFalseCooldown(1_000, 2_000, wakeSensitivity = 0))
        assertFalse(WakeGate.inFalseCooldown(1_000, 1_000 + WakeGate.falseCooldownMs(0), wakeSensitivity = 0))
    }

    @Test
    fun parseWordConfidenceFromVoskJson() {
        val j = """{"text":"hey lance","result":[{"word":"hey","start":0.1,"end":0.3,"conf":0.91},{"word":"lance","conf":0.77,"start":0.35,"end":0.7}]}"""
        val r = HeardResult.parse(j)
        assertEquals("hey lance", r.text)
        assertEquals(2, r.words.size)
        assertEquals(0.77, r.minConf!!, 0.0001)
    }
}
