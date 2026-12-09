package com.heylance.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2.0.11: keep the last 10 heard wakes in the shared auto-tap log. */
class AutoTapLogRetentionTest {

    /** A heard wake that auto-tap handled: trampoline, launch lines, session with dictation dump. */
    private fun wakeWithSession(n: Int, bot: String = "Panther"): String = buildString {
        append("+3ms wake start trampoline uiInFront=false kind=OPEN_BOT botId=${bot.lowercase()} postFsi=true\n")
        append("+18ms wake activity=WakeLaunchActivity action=com.heylance.app.ACTION_WAKE_LAUNCH picker=false botId=${bot.lowercase()} resume=false uiInFront=false\n")
        append("+34ms GrokLauncher pkg=ai.x.grok.bot alreadyFront=false observedFront=true a11y=on uiInFront=false from=WakeLaunchActivity bot=$bot\n")
        append("+162ms start v2.0.10 target=$bot label=$bot dictate=true lastChat=Panther\n")
        append("+$n ms tick phase=FIND_ROW elapsed=55 attempts=0 pkg=ai.x.grok.bot targetPkg=ai.x.grok.bot root=active window=android.widget.FrameLayout decision=PROCEED screen=CHAT roster=false composer=true header=true\n".replace("+$n ms", "+${200 + n}ms"))
        append("dictate candidates near composer:\n")
        append("  kind=OTHER text=[] desc=[Ask Lance · Gaming expert, ] hint=[] id=composer-input-frame click=true edit=true bounds=256,2828-1029,3012\n")
        append("+3149ms dictation started\n")
        append("+3149ms summary wake->launch=159ms launch->front=169ms front->chat=2370ms chat->mic=264ms\n")
    }

    /** A heard wake where auto-tap never started (Accessibility off). */
    private fun wakeNotRunning(bot: String = "Julio"): String = buildString {
        append("+3ms wake start trampoline uiInFront=false kind=OPEN_BOT botId=${bot.lowercase()} postFsi=true\n")
        append("+27ms wake activity=WakeLaunchActivity action=com.heylance.app.ACTION_WAKE_LAUNCH picker=false botId=${bot.lowercase()} resume=false uiInFront=false\n")
        append("+27ms wake starting GrokLauncher for bot=$bot type=GROK_BOT\n")
        append("+44ms GrokLauncher pkg=ai.x.grok.bot alreadyFront=false observedFront=true a11y=OFF uiInFront=false from=WakeLaunchActivity bot=$bot\n")
        append("+51ms auto-tap NOT RUNNING: Accessibility service for Hey Lance is off or disconnected; cannot pick the chat or start dictation\n")
    }

    /** Older build session with no trampoline line ("start target=" before 2.0.10). */
    private fun legacySession(bot: String = "Lance"): String = buildString {
        append("+50ms start target=$bot label=$bot · Gaming expert dictate=true\n")
        append("+434ms tick phase=FIND_ROW elapsed=288 attempts=1 pkg=ai.x.grok.bot targetPkg=ai.x.grok.bot root=active window=android.widget.FrameLayout decision=PROCEED screen=CHAT roster=false composer=true header=false\n")
    }

    @Test
    fun trampolinePlusItsAutoTapStartIsOneAttempt() {
        assertEquals(1, AutoTapLogRetention.attemptCount(wakeWithSession(1)))
        assertEquals(1, AutoTapLogRetention.attemptCount(wakeNotRunning()))
        assertEquals(1, AutoTapLogRetention.attemptCount(legacySession()))
    }

    @Test
    fun fewerThanTenAttemptsAreKeptWhole() {
        val log = "a11y connected v2.0.10\n" + (1..9).joinToString("") { if (it % 2 == 0) wakeNotRunning() else wakeWithSession(it) }
        assertEquals(9, AutoTapLogRetention.attemptCount(log))
        assertEquals(log, AutoTapLogRetention.trim(log))
    }

    @Test
    fun eleventhAttemptDropsOnlyTheOldest() {
        val attempts = (1..11).map { i -> if (i % 3 == 0) wakeNotRunning("Julio$i") else wakeWithSession(i, "Bot$i") }
        val log = attempts.joinToString("")
        assertEquals(11, AutoTapLogRetention.attemptCount(log))
        val trimmed = AutoTapLogRetention.trim(log)
        assertEquals(10, AutoTapLogRetention.attemptCount(trimmed))
        assertEquals(attempts.drop(1).joinToString(""), trimmed)
        assertFalse(trimmed.contains("botId=bot1 "))
        assertTrue(trimmed.contains("botId=bot2 "))
        assertTrue(trimmed.endsWith(attempts.last()))
    }

    @Test
    fun oldLongLogOfWakesThatNeverStartedAutoTapIsTrimmedToLastTen() {
        // 2026-12-08: ~40 wakes appended while the Accessibility service was off.
        val attempts = (1..40).map { wakeNotRunning("B$it") }
        val trimmed = AutoTapLogRetention.trim(attempts.joinToString(""))
        assertEquals(10, AutoTapLogRetention.attemptCount(trimmed))
        assertEquals(attempts.takeLast(10).joinToString(""), trimmed)
    }

    @Test
    fun usefulLinesInsideAKeptAttemptStay() {
        val attempts = (1..12).map { wakeWithSession(it) }
        val trimmed = AutoTapLogRetention.trim(attempts.joinToString(""))
        val kept = AutoTapLogRetention.splitAttempts(trimmed)
        assertEquals(10, kept.size)
        for (a in kept) {
            assertTrue(a.contains("wake start trampoline"))
            assertTrue(a.contains("start v2.0.10"))
            assertTrue(a.contains("Ask Lance · Gaming expert"))
            assertTrue(a.contains("summary wake->launch="))
        }
    }

    @Test
    fun currentSessionRewriteKeepsEarlierRetainedAttempts() {
        val earlier = (1..5).joinToString("") { wakeNotRunning("Old$it") } +
            "+3ms wake start trampoline uiInFront=false kind=OPEN_BOT botId=panther postFsi=true\n" +
            "+34ms GrokLauncher pkg=ai.x.grok.bot alreadyFront=false observedFront=true a11y=on uiInFront=false from=WakeLaunchActivity bot=Panther\n"
        val w = AutoTapLogRetention.SessionWriter()
        w.onBeginSession(7)
        val s1 = "+162ms start v2.0.11 target=Panther label=Panther dictate=true lastChat=Panther\n"
        var file = w.write(earlier, s1)
        assertTrue(file.startsWith(earlier))
        assertTrue(file.endsWith(s1))

        val s2 = s1 + "+242ms tick phase=FIND_ROW elapsed=55 attempts=0\n" +
            "  kind=OTHER text=[] desc=[Ask Lance · Gaming expert, ] hint=[] id= click=true edit=true\n"
        file = w.write(file, s2)
        assertEquals(earlier + s2, file)

        val s3 = s2 + "+3149ms dictation started\n+3149ms summary wake->launch=159ms\n"
        file = w.write(file, s3)
        assertEquals(earlier + s3, file)
        // 5 old wakes + this one
        assertEquals(6, AutoTapLogRetention.attemptCount(file))
    }

    @Test
    fun sessionRewriteDoesNotOverwriteANewerWakeLoggedAfterIt() {
        val w = AutoTapLogRetention.SessionWriter()
        w.onBeginSession(1)
        val s1 = "+10ms start v2.0.11 target=Lance label=Lance dictate=true lastChat=null\n"
        var file = w.write("+3ms wake start trampoline botId=lance\n", s1)
        val newerWake = wakeNotRunning("Panther")
        file += newerWake
        val s2 = s1 + "+99ms tick phase=FIND_ROW\n"
        file = w.write(file, s2)
        assertEquals("+3ms wake start trampoline botId=lance\n" + s2 + newerWake, file)
    }

    @Test
    fun sameWakeBeginningTwiceReplacesItsOwnSession() {
        val w = AutoTapLogRetention.SessionWriter()
        val launch = "+3ms wake start trampoline botId=lance\n+30ms GrokLauncher pkg=ai.x.grok.bot bot=Lance\n"
        w.onBeginSession(4)
        var file = w.write(launch, "+40ms start v2.0.11 target=Lance label=Lance dictate=true lastChat=null\n+60ms tick a\n")
        // kick and window event both call beginSession for the same launch
        w.onBeginSession(4)
        file = w.write(file, "+70ms start v2.0.11 target=Lance label=Lance dictate=true lastChat=null\n")
        assertEquals(launch + "+70ms start v2.0.11 target=Lance label=Lance dictate=true lastChat=null\n", file)
        assertEquals(1, AutoTapLogRetention.attemptCount(file))
    }

    @Test
    fun newWakeBeginningASessionKeepsThePreviousSession() {
        val w = AutoTapLogRetention.SessionWriter()
        w.onBeginSession(1)
        val first = "+10ms start v2.0.11 target=Lance label=Lance dictate=true lastChat=null\n+50ms summary\n"
        var file = w.write("+3ms wake start trampoline botId=lance\n", first)
        val secondWake = wakeNotRunning("Panther").replace("a11y=OFF", "a11y=on")
        file += secondWake
        w.onBeginSession(3)
        val second = "+12ms start v2.0.11 target=Panther label=Panther dictate=true lastChat=Lance\n"
        file = w.write(file, second)
        assertEquals("+3ms wake start trampoline botId=lance\n" + first + secondWake + second, file)
        assertEquals(2, AutoTapLogRetention.attemptCount(file))
    }

    @Test
    fun sessionWritesTrimToLastTenAttempts() {
        val w = AutoTapLogRetention.SessionWriter()
        var file = (1..10).joinToString("") { wakeNotRunning("B$it") }
        file += "+3ms wake start trampoline botId=lance\n"
        w.onBeginSession(1)
        file = w.write(file, "+10ms start v2.0.11 target=Lance label=Lance dictate=true lastChat=null\n")
        assertEquals(10, AutoTapLogRetention.attemptCount(file))
        assertFalse(file.contains("botId=b1 "))
        assertTrue(file.contains("botId=b2 "))
    }

    @Test
    fun emptyLogStaysThePlaceholderUntilSomethingIsWritten() {
        assertEquals(AutoTapLogRetention.EMPTY, AutoTapLogRetention.trim(AutoTapLogRetention.EMPTY))
        val w = AutoTapLogRetention.SessionWriter()
        w.onBeginSession(1)
        assertEquals("+1ms start v2.0.11 target=Lance\n", w.write(AutoTapLogRetention.EMPTY, "+1ms start v2.0.11 target=Lance\n"))
    }

    private fun rejected(i: Int) =
        "+${i}ms wake heard rejected final heard=\"hey dr eggbot\" words=[[unk]:0.70 hey:0.90] minConf=0.70 threshold=0.65 sens=Low reason=unk-token\n"

    @Test
    fun rejectedWakeLinesAreNotAttempts() {
        val log = wakeWithSession(1) + rejected(1) + rejected(2) + wakeWithSession(2)
        assertEquals(2, AutoTapLogRetention.attemptCount(log))
    }

    @Test
    fun manyRejectedWakesDoNotPushOutRealAttempts() {
        val attempts = (1..10).map { wakeWithSession(it, "Bot$it") }
        val log = attempts.joinToString("") { it + (1..5).joinToString("") { i -> rejected(i) } }
        val trimmed = AutoTapLogRetention.trim(log)
        assertEquals(10, AutoTapLogRetention.attemptCount(trimmed))
        for (a in attempts) assertTrue(trimmed.contains(a))
        val rejectedKept = trimmed.lines().count { AutoTapLogRetention.isRejectedWakeLine(it) }
        assertEquals(AutoTapLogRetention.KEEP_REJECTED_WAKE_LINES, rejectedKept)
    }

    @Test
    fun acceptedWakeLineStaysWithItsAttempt() {
        val accepted = "+5ms wake heard accepted final heard=\"hey lance\" words=[hey:0.99 lance:0.95] minConf=0.95 threshold=0.65 sens=Low reason=ok\n"
        val log = wakeWithSession(1) + wakeWithSession(2).replaceFirst("\n", "\n" + accepted)
        assertEquals(2, AutoTapLogRetention.attemptCount(log))
        assertEquals(log, AutoTapLogRetention.trim(log))
    }
}
