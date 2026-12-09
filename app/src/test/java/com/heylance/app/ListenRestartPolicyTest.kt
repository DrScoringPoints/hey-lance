package com.heylance.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ListenRestartPolicyTest {
    private val bot = "ai.x.grok.bot"

    @Test
    fun observedTargetIsInFront() {
        assertTrue(ListenRestartPolicy.isTargetInFront(bot, bot, launchedTargetAtMs = 0, nowMs = 1_000))
    }

    @Test
    fun observedOtherPackageMeansUserLeft() {
        assertFalse(
            ListenRestartPolicy.isTargetInFront(
                bot, "com.heylance.app", launchedTargetAtMs = 0, nowMs = 1_000
            )
        )
    }

    @Test
    fun assumesTargetInFrontForACooldownWhenUnobserved() {
        assertTrue(ListenRestartPolicy.isTargetInFront(bot, null, launchedTargetAtMs = 0, nowMs = 5_000))
        assertFalse(
            ListenRestartPolicy.isTargetInFront(
                bot, null, launchedTargetAtMs = 0, nowMs = ListenRestartPolicy.ASSUME_TARGET_FRONT_MS
            )
        )
    }

    @Test
    fun keepsRecordingWhenTargetIsInFrontButIdle() {
        val a = ListenRestartPolicy.decide(
            listeningEnabled = true,
            lockPaused = false,
            dictationActive = false,
            targetAppInFront = true,
            recordHealthy = true,
            lastGoodFrameAtMs = 1_000,
            lastRestartAtMs = 0,
            nowMs = 20_000,
            backoffMs = 1_000,
        )
        assertEquals(ListenRestartPolicy.Action.RECORD, a)
    }

    @Test
    fun releasesMicWhenDictationIsActive() {
        val a = ListenRestartPolicy.decide(
            listeningEnabled = true,
            lockPaused = false,
            dictationActive = true,
            targetAppInFront = true,
            recordHealthy = true,
            lastGoodFrameAtMs = 1_000,
            lastRestartAtMs = 0,
            nowMs = 2_000,
            backoffMs = 1_000,
        )
        assertEquals(ListenRestartPolicy.Action.RELEASE_MIC, a)
    }

    @Test
    fun doesNotRestartOnStaleFramesWhenTargetIsInFront() {
        val a = ListenRestartPolicy.decide(
            listeningEnabled = true,
            lockPaused = false,
            dictationActive = false,
            targetAppInFront = true,
            recordHealthy = true,
            lastGoodFrameAtMs = 1_000,
            lastRestartAtMs = 0,
            nowMs = 1_000 + ListenRestartPolicy.NO_FRAME_RESTART_MS + 5_000,
            backoffMs = 1_000,
        )
        assertEquals(ListenRestartPolicy.Action.RECORD, a)
    }

    @Test
    fun holdsMicAndSkipsWhenLocked() {
        val a = ListenRestartPolicy.decide(
            listeningEnabled = true,
            lockPaused = true,
            dictationActive = false,
            targetAppInFront = false,
            recordHealthy = true,
            lastGoodFrameAtMs = 1_000,
            lastRestartAtMs = 0,
            nowMs = 20_000,
            backoffMs = 1_000,
        )
        assertEquals(ListenRestartPolicy.Action.RELEASE_MIC, a)
    }

    @Test
    fun restartsWhenNoFramesArrive() {
        val a = ListenRestartPolicy.decide(
            listeningEnabled = true,
            lockPaused = false,
            dictationActive = false,
            targetAppInFront = false,
            recordHealthy = true,
            lastGoodFrameAtMs = 1_000,
            lastRestartAtMs = 1_000,
            nowMs = 1_000 + ListenRestartPolicy.NO_FRAME_RESTART_MS,
            backoffMs = 1_000,
        )
        assertEquals(ListenRestartPolicy.Action.RESTART_MIC, a)
    }

    @Test
    fun restartsUnhealthyRecordAfterBackoff() {
        val wait = ListenRestartPolicy.decide(
            listeningEnabled = true,
            lockPaused = false,
            dictationActive = false,
            targetAppInFront = false,
            recordHealthy = false,
            lastGoodFrameAtMs = 1_000,
            lastRestartAtMs = 5_000,
            nowMs = 5_500,
            backoffMs = 1_000,
        )
        assertEquals(ListenRestartPolicy.Action.RELEASE_MIC, wait)
        val restart = ListenRestartPolicy.decide(
            listeningEnabled = true,
            lockPaused = false,
            dictationActive = false,
            targetAppInFront = false,
            recordHealthy = false,
            lastGoodFrameAtMs = 1_000,
            lastRestartAtMs = 5_000,
            nowMs = 6_000,
            backoffMs = 1_000,
        )
        assertEquals(ListenRestartPolicy.Action.RESTART_MIC, restart)
    }

    @Test
    fun keepsRecordingWhenFramesArrive() {
        val a = ListenRestartPolicy.decide(
            listeningEnabled = true,
            lockPaused = false,
            dictationActive = false,
            targetAppInFront = false,
            recordHealthy = true,
            lastGoodFrameAtMs = 9_000,
            lastRestartAtMs = 0,
            nowMs = 10_000,
            backoffMs = 1_000,
        )
        assertEquals(ListenRestartPolicy.Action.RECORD, a)
    }

    @Test
    fun backoffDoublesAndCaps() {
        assertEquals(2_000L, ListenRestartPolicy.nextBackoff(1_000))
        assertEquals(ListenRestartPolicy.MAX_BACKOFF_MS, ListenRestartPolicy.nextBackoff(30_000))
        assertEquals(ListenRestartPolicy.MIN_BACKOFF_MS, ListenRestartPolicy.resetBackoff())
    }
}
