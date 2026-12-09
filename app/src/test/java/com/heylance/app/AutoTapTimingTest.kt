package com.heylance.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoTapTimingTest {
    @Test
    fun pollsAndEventsStayInTheShortBand() {
        for (after in AutoTapTiming.After.entries) {
            if (after == AutoTapTiming.After.EVENT || after == AutoTapTiming.After.KICK ||
                after == AutoTapTiming.After.POLL || after == AutoTapTiming.After.ACTION ||
                after == AutoTapTiming.After.DICTATE_RETRY
            ) {
                assertTrue(after.name, AutoTapTiming.isShortPoll(AutoTapTiming.delayMs(after)))
            }
        }
        assertEquals(80L, AutoTapTiming.POLL_MS)
        assertEquals(50L, AutoTapTiming.EVENT_MS)
        assertEquals(50L, AutoTapTiming.KICK_MS)
    }

    @Test
    fun composeWaitIsATimeoutNotASettle() {
        assertFalse(AutoTapTiming.dictateTimedOut(0))
        assertFalse(AutoTapTiming.dictateTimedOut(2_999))
        assertTrue(AutoTapTiming.dictateTimedOut(3_000))
        assertTrue(AutoTapTiming.shouldDismissIme(200, alreadyTried = false))
        assertFalse(AutoTapTiming.shouldDismissIme(199, alreadyTried = false))
        assertFalse(AutoTapTiming.shouldDismissIme(5_000, alreadyTried = true))
    }

    @Test
    fun wakeClockSummaryUsesDeltasFromWake() {
        WakeClock.markWake(1_000)
        WakeClock.markLaunch(1_200)
        WakeClock.markFront(1_350)
        WakeClock.markChat(1_800)
        WakeClock.markMic(2_100)
        assertEquals("+500ms", WakeClock.prefix(1_500))
        val s = WakeClock.summary()
        assertTrue(s, s.contains("wake->launch=200ms"))
        assertTrue(s, s.contains("launch->front=150ms"))
        assertTrue(s, s.contains("front->chat=450ms"))
        assertTrue(s, s.contains("chat->mic=300ms"))
    }
}
