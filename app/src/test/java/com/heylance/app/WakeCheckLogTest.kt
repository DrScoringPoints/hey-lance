package com.heylance.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WakeCheckLogTest {
    @Test
    fun acceptedLineShowsHeardWordsAndThreshold() {
        val h = HeardResult.parse("""{"result":[{"conf":0.99,"word":"hey"},{"conf":0.95,"word":"lance"}],"text":"hey lance"}""")
        val line = WakeCheckLog.line(h, ended = true, wakeSensitivity = 0, phraseMatched = true)
        assertEquals(
            "wake heard accepted final heard=\"hey lance\" words=[hey:0.99 lance:0.95] minConf=0.95 threshold=0.65 sens=Low reason=ok",
            line,
        )
        assertFalse(AutoTapLogRetention.isRejectedWakeLine(line))
    }

    @Test
    fun rejectedLineShowsWhy() {
        val h = HeardResult("hey dr eggbot")
        val line = WakeCheckLog.line(h, ended = true, wakeSensitivity = 1, phraseMatched = true)
        assertEquals(
            "wake heard rejected final heard=\"hey dr eggbot\" words=[none] minConf=none threshold=0.50 sens=Normal reason=no-confidence",
            line,
        )
        assertTrue(AutoTapLogRetention.isRejectedWakeLine(line))
        assertFalse(AutoTapLogRetention.isWakeStart(line))
        assertFalse(AutoTapLogRetention.isAutoTapStart(line))
    }
}
