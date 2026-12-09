package com.heylance.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DictationMatcherTest {
    private fun n(
        desc: String = "",
        text: String = "",
        id: String = "",
        clickable: Boolean = true,
        editable: Boolean = false,
        left: Int = 0,
        top: Int = 1800,
        right: Int = 80,
        bottom: Int = 1880,
    ) = DictationMatcher.Node(
        text = text, contentDescription = desc, viewId = id,
        clickable = clickable, editable = editable,
        left = left, top = top, right = right, bottom = bottom,
    )

    @Test
    fun matchesDictationLabels() {
        assertEquals(DictationMatcher.Kind.DICTATION, DictationMatcher.classify(n(desc = "Dictate")))
        assertEquals(DictationMatcher.Kind.DICTATION, DictationMatcher.classify(n(desc = "Start dictation")))
        assertEquals(DictationMatcher.Kind.DICTATION, DictationMatcher.classify(n(desc = "Microphone")))
        assertEquals(DictationMatcher.Kind.DICTATION, DictationMatcher.classify(n(desc = "Hold to talk")))
        assertEquals(DictationMatcher.Kind.DICTATION, DictationMatcher.classify(n(desc = "Voice input")))
        assertEquals(DictationMatcher.Kind.DICTATION, DictationMatcher.classify(n(id = "ai.x.grok.bot:id/composer_mic")))
    }

    @Test
    fun neverClassifiesSendAsDictation() {
        assertEquals(DictationMatcher.Kind.SEND, DictationMatcher.classify(n(desc = "Send")))
        assertEquals(DictationMatcher.Kind.SEND, DictationMatcher.classify(n(id = "ai.x.grok.bot:id/send_button")))
        assertNull(DictationMatcher.pickDictationButton(listOf(n(desc = "Send", left = 900, right = 1080))))
    }

    @Test
    fun leavesTheOrangeVoiceButtonAlone() {
        assertEquals(DictationMatcher.Kind.VOICE_MODE, DictationMatcher.classify(n(desc = "Voice")))
        assertEquals(DictationMatcher.Kind.VOICE_MODE, DictationMatcher.classify(n(desc = "Voice mode")))
        val mic = n(desc = "Microphone", left = 800, right = 880)
        val voice = n(desc = "Voice", left = 900, right = 980)
        val send = n(desc = "Send", left = 1000, right = 1080)
        val picked = DictationMatcher.pickDictationButton(listOf(send, voice, mic))
        assertNotNull(picked)
        assertEquals("Microphone", picked!!.contentDescription)
    }

    @Test
    fun detectsActiveDictationUi() {
        assertTrue(DictationMatcher.isDictationUiActive(listOf(n(desc = "Stop dictation"))))
        assertTrue(DictationMatcher.isDictationUiActive(listOf(n(desc = "Cancel dictation"))))
        assertFalse(DictationMatcher.isDictationUiActive(listOf(n(desc = "Listening"))))
        assertFalse(DictationMatcher.isDictationUiActive(listOf(n(desc = "Start dictation"))))
        assertFalse(DictationMatcher.isDictationUiActive(listOf(n(desc = "Microphone"), n(desc = "Send"))))
    }

    @Test
    fun picksUnlabeledMicLeftOfVoiceInComposerRow() {
        val composer = n(text = "", desc = "", editable = true, clickable = false, left = 40, right = 700, top = 1800, bottom = 1880)
        val attach = n(desc = "", left = 8, right = 80, top = 1800, bottom = 1880)
        val mic = n(desc = "", left = 720, right = 800, top = 1800, bottom = 1880)
        val voice = n(desc = "Voice", left = 820, right = 900, top = 1800, bottom = 1880)
        val send = n(desc = "Send", left = 920, right = 1000, top = 1800, bottom = 1880)
        val picked = DictationMatcher.pickDictationButton(listOf(composer, attach, mic, voice, send))
        assertNotNull(picked)
        assertEquals(720, picked!!.left)
        assertEquals(800, picked.right)
    }

    @Test
    fun describeIncludesKindAndBounds() {
        val d = DictationMatcher.describe(n(desc = "Microphone", left = 10, right = 90))
        assertTrue(d.contains("kind=DICTATION"))
        assertTrue(d.contains("Microphone"))
        assertTrue(d.contains("10,1800-90,1880"))
    }


    @Test
    fun startDictationIsPreferredAndVoiceChatIsNeverPicked() {
        val start = n(desc = "Start dictation", left = 1061, right = 1181, top = 2860, bottom = 2980)
        val voice = n(desc = "Start voice chat", left = 1213, right = 1333, top = 2860, bottom = 2980)
        val picked = DictationMatcher.pickDictationButton(listOf(voice, start))
        assertNotNull(picked)
        assertEquals("Start dictation", picked!!.contentDescription)
        assertEquals(DictationMatcher.Kind.VOICE_MODE, DictationMatcher.classify(voice))
        assertFalse(DictationMatcher.isDictationUiActive(listOf(start, voice)))
    }

    @Test
    fun zeroAreaOverlayIsNotSidebar() {
        val overlay = n(desc = "", id = "ai.x.grok.bot:id/composer-menu-overlay", left = 72, right = 1368, top = 2828, bottom = 2828)
        assertEquals(DictationMatcher.Kind.OTHER, DictationMatcher.classify(overlay))
        assertNull(DictationMatcher.pickSidebarControl(listOf(overlay)))
    }

    @Test
    fun transcriptListeningDoesNotCountAsActiveDictation() {
        val msg = n(desc = "", text = "I was listening to the recording yesterday", left = 40, right = 800, top = 400, bottom = 520)
        val start = n(desc = "Start dictation", left = 1061, right = 1181, top = 2860, bottom = 2980)
        assertFalse(DictationMatcher.isDictationUiActive(listOf(msg, start)))
        assertEquals(start, DictationMatcher.pickDictationButton(listOf(msg, start)))
    }

}
