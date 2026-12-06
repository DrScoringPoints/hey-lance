package com.heylance.app

import org.junit.Assert.assertEquals
import org.junit.Test

class AutoTapPolicyTest {
    @Test
    fun stopsWhenWindowIsNotGrok() {
        val s = AutoTapPolicy.Session(0)
        val a = AutoTapPolicy.decide(s, 10, "com.android.settings")
        assertEquals(AutoTapPolicy.Action.STOP_NOT_GROK, a)
        assertEquals(0, s.attempts)
    }

    @Test
    fun stopsWhenPackageIsNull() {
        val s = AutoTapPolicy.Session(0)
        assertEquals(AutoTapPolicy.Action.STOP_NOT_GROK, AutoTapPolicy.decide(s, 10, null))
    }

    @Test
    fun allowsUpToSixAttempts() {
        val s = AutoTapPolicy.Session(0)
        repeat(AutoTapPolicy.MAX_ATTEMPTS) { i ->
            val a = AutoTapPolicy.decide(s, i * 100L, AutoTapPolicy.GROK_PACKAGE)
            assertEquals("attempt ${i + 1}", AutoTapPolicy.Action.PROCEED, a)
        }
        val capped = AutoTapPolicy.decide(s, 700, AutoTapPolicy.GROK_PACKAGE)
        assertEquals(AutoTapPolicy.Action.STOP_CAP, capped)
        assertEquals(AutoTapPolicy.MAX_ATTEMPTS, s.attempts)
    }

    @Test
    fun stopsAfterEightSecondsEvenIfAttemptsRemain() {
        val s = AutoTapPolicy.Session(0)
        AutoTapPolicy.decide(s, 0, AutoTapPolicy.GROK_PACKAGE)
        val a = AutoTapPolicy.decide(s, AutoTapPolicy.MAX_DURATION_MS, AutoTapPolicy.GROK_PACKAGE)
        assertEquals(AutoTapPolicy.Action.STOP_CAP, a)
    }
}
