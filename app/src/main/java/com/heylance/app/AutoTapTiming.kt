package com.heylance.app

/**
 * Event-driven auto-tap delays. 2.0.5 used 300–600ms settles and ticks
 * landed about a second apart. After an action, wait for the next
 * accessibility event or a short poll; never sit on a long fixed sleep.
 */
object AutoTapTiming {
    const val POLL_MS = 80L
    const val EVENT_MS = 50L
    const val KICK_MS = 50L
    const val DICTATE_WAIT_MS = 3_000L
    const val IME_DISMISS_AFTER_MS = 200L

    enum class After { EVENT, KICK, POLL, ACTION, DICTATE_RETRY }

    fun delayMs(after: After): Long = when (after) {
        After.EVENT -> EVENT_MS
        After.KICK -> KICK_MS
        After.POLL, After.ACTION, After.DICTATE_RETRY -> POLL_MS
    }

    fun shouldDismissIme(waitedMs: Long, alreadyTried: Boolean): Boolean =
        !alreadyTried && waitedMs >= IME_DISMISS_AFTER_MS

    fun dictateTimedOut(waitedMs: Long): Boolean = waitedMs >= DICTATE_WAIT_MS

    /** Settle/poll delays used between steps must stay in the 50–100ms band. */
    fun isShortPoll(delayMs: Long): Boolean = delayMs in 50L..100L
}
