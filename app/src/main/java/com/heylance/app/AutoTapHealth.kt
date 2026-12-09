package com.heylance.app

/**
 * Whether the Accessibility auto-tap service is actually alive.
 *
 * 2026-12-08 log: after one auto-tap session, ~40 later wakes ran GrokLauncher
 * but never started a new session (beginSession clears the log, and the old
 * session stayed at the top). Most said alreadyFront=true while Devin was not
 * in Grok Bot. With the service gone, nothing updates the observed foreground
 * package, so it stays "ai.x.grok.bot", the launch is skipped as "already in
 * front", and the kick goes nowhere: the wake does nothing at all.
 */
object AutoTapHealth {
    /** A posted kick that the worker has not picked up by now is stalled. */
    const val KICK_ACK_MS = 1_500L

    @Volatile var connected: Boolean = false
        private set
    @Volatile var connectedAtMs: Long = 0L
        private set
    @Volatile var kickPostedAtMs: Long = 0L
        private set
    @Volatile var kickAckAtMs: Long = 0L
        private set

    fun onConnected(nowMs: Long) {
        connected = true
        connectedAtMs = nowMs
    }

    fun onDisconnected() {
        connected = false
    }

    fun onKickPosted(nowMs: Long) {
        kickPostedAtMs = nowMs
    }

    fun onKickAck(nowMs: Long) {
        kickAckAtMs = nowMs
    }

    /**
     * Skip the launch intent only when Grok Bot is observed in front AND the
     * service that observes it is connected. Without the service the observed
     * package is stale, so always send the launch.
     */
    fun shouldSkipLaunch(observedTargetInFront: Boolean, serviceConnected: Boolean): Boolean =
        observedTargetInFront && serviceConnected

    fun kickStalled(postedAtMs: Long, ackAtMs: Long, nowMs: Long): Boolean =
        postedAtMs > 0L && ackAtMs < postedAtMs && nowMs - postedAtMs >= KICK_ACK_MS
}
