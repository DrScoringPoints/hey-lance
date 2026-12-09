package com.heylance.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoTapPolicyTest {
    @Test
    fun waitsWhenWindowIsNotGrokYet() {
        val s = AutoTapPolicy.Session(0)
        val a = AutoTapPolicy.decide(s, 10, "com.android.settings")
        assertEquals(AutoTapPolicy.Action.WAIT, a)
        assertEquals(0, s.attempts)
    }

    @Test
    fun waitsWhenPackageIsNull() {
        val s = AutoTapPolicy.Session(0)
        assertEquals(AutoTapPolicy.Action.WAIT, AutoTapPolicy.decide(s, 10, null))
        assertEquals(0, s.attempts)
    }

    @Test
    fun pollsDoNotHitTheActionCap() {
        val s = AutoTapPolicy.Session(0)
        repeat(60) { i ->
            val a = AutoTapPolicy.decide(s, i * 80L, AutoTapPolicy.GROK_PACKAGE)
            assertEquals("poll ${i + 1}", AutoTapPolicy.Action.PROCEED, a)
        }
        assertEquals(60, s.attempts)
        assertEquals(0, s.actions)
    }

    @Test
    fun stopsAfterMaxDurationEvenIfAttemptsRemain() {
        val s = AutoTapPolicy.Session(0)
        AutoTapPolicy.decide(s, 0, AutoTapPolicy.GROK_PACKAGE)
        val a = AutoTapPolicy.decide(s, AutoTapPolicy.MAX_DURATION_MS, AutoTapPolicy.GROK_PACKAGE)
        assertEquals(AutoTapPolicy.Action.STOP_CAP, a)
    }

    @Test
    fun otherPackageEventuallyCapsInsteadOfTapping() {
        val s = AutoTapPolicy.Session(0)
        assertEquals(AutoTapPolicy.Action.WAIT, AutoTapPolicy.decide(s, 10, "com.heylance.app"))
        val capped = AutoTapPolicy.decide(s, AutoTapPolicy.MAX_DURATION_MS, "com.heylance.app")
        assertEquals(AutoTapPolicy.Action.STOP_CAP, capped)
        assertEquals(0, s.attempts)
    }

    @Test
    fun actionCapStopsTheSession() {
        val s = AutoTapPolicy.Session(0)
        repeat(AutoTapPolicy.MAX_ACTIONS) { AutoTapPolicy.recordAction(s) }
        val a = AutoTapPolicy.decide(s, 10, AutoTapPolicy.GROK_PACKAGE)
        assertEquals(AutoTapPolicy.Action.STOP_CAP, a)
        assertTrue(AutoTapPolicy.capReason(s, 10).contains("actions="))
    }

    @Test
    fun durationCapWithNoAttemptsExplainsAStarvedSession() {
        val s = AutoTapPolicy.Session(0)
        val a = AutoTapPolicy.decide(s, AutoTapPolicy.MAX_DURATION_MS, null)
        assertEquals(AutoTapPolicy.Action.STOP_CAP, a)
        assertEquals(0, s.attempts)
        assertTrue(AutoTapPolicy.capReason(s, AutoTapPolicy.MAX_DURATION_MS).contains("duration="))
    }
}
