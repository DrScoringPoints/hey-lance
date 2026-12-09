package com.heylance.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Replays the 2026-12-08 log: Back at +434, +679, +976 walked out of Grok Bot. */
class BackPolicyTest {
    private val chat = ScreenClassifier.Kind.CHAT
    private val other = ScreenClassifier.Kind.OTHER

    @Test
    fun secondBackOnTheSameChatIsHeldWhileTheFirstAnimates() {
        // try=1 at +434; the next tick at +679 still shows CHAT.
        assertTrue(BackPolicy.mayPressBack(chat, 434, lastBackAtMs = 0, otherSinceMs = 0))
        assertFalse(BackPolicy.mayPressBack(chat, 679, lastBackAtMs = 434, otherSinceMs = 0))
    }

    @Test
    fun transitionFrameIsNotBackedOutOf() {
        // screen=OTHER at +976, just after the first Back and first seen as OTHER.
        assertFalse(BackPolicy.mayPressBack(other, 976, lastBackAtMs = 434, otherSinceMs = 976))
        // Even if the Back is old enough, a fresh OTHER frame is given time to settle.
        assertFalse(BackPolicy.mayPressBack(other, 1500, lastBackAtMs = 434, otherSinceMs = 1400))
    }

    @Test
    fun backIsAllowedAgainOnceTheScreenHasSettled() {
        assertTrue(BackPolicy.mayPressBack(chat, 434 + BackPolicy.SETTLE_AFTER_BACK_MS, 434, 0))
        assertTrue(BackPolicy.mayPressBack(other, 5000, lastBackAtMs = 434, otherSinceMs = 5000 - BackPolicy.OTHER_SETTLE_MS))
    }

    @Test
    fun backNeverRepeatsFasterThanTheSettleTimeOverAWholeSession() {
        var last = 0L
        var presses = 0
        var t = 400L
        while (t < 3_000L) { // 80 ms ticks, screen never changes
            if (BackPolicy.mayPressBack(chat, t, last, 0)) { last = t; presses++ }
            t += 80
        }
        assertTrue("presses=$presses", presses <= 3)
        assertEquals(3, presses) // 400, 1280, 2160 (900 ms apart or more)
    }

    @Test
    fun relaunchesOnlyAfterOurOwnBackLeftGrokBot() {
        val target = "ai.x.grok.bot"
        // Launching: Facebook in front, no Back yet. Wait, never relaunch.
        assertFalse(BackPolicy.shouldRelaunch(0, false, "com.facebook.katana", target, false, 5000, 100))
        // After a Back, Facebook is in front long enough.
        assertTrue(BackPolicy.shouldRelaunch(3, false, "com.facebook.katana", target, false, 2500, 1870))
        // Not yet long enough.
        assertFalse(BackPolicy.shouldRelaunch(3, false, "com.facebook.katana", target, false, 1900, 1870))
        // Home screen and Hey Lance itself count as "left" too.
        assertTrue(BackPolicy.shouldRelaunch(3, false, "com.sec.android.app.launcher", target, false, 3000, 1870))
        assertTrue(BackPolicy.shouldRelaunch(3, false, "com.heylance.app", target, false, 3000, 1870))
        // Only once, never for the keyboard, never when back in Grok Bot.
        assertFalse(BackPolicy.shouldRelaunch(3, true, "com.facebook.katana", target, false, 9000, 1870))
        assertFalse(BackPolicy.shouldRelaunch(3, false, "com.google.android.inputmethod.latin", target, true, 9000, 1870))
        assertFalse(BackPolicy.shouldRelaunch(3, false, target, target, false, 9000, 1870))
        assertFalse(BackPolicy.shouldRelaunch(3, false, null, target, false, 9000, 1870))
    }

    @Test
    fun differentChatStopsInsteadOfBackingForever() {
        val a = AutoTapFlow.decide(chat, false, false, true, backTries = 0)
        assertEquals(AutoTapFlow.Action.OPEN_SIDEBAR, a)
        val b = AutoTapFlow.decide(chat, false, false, true, backTries = ScreenClassifier.MAX_BACK_TRIES)
        assertEquals(AutoTapFlow.Action.STOP, b)
    }
}
