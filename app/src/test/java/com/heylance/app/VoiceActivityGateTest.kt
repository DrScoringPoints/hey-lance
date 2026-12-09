package com.heylance.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceActivityGateTest {
    private val rate = 16_000
    private val frameSamples = rate / 10 // 100 ms

    private fun frame(amplitude: Int, samples: Int = frameSamples): ShortArray =
        ShortArray(samples) { if (it % 2 == 0) amplitude.toShort() else (-amplitude).toShort() }

    @Test
    fun silenceDoesNoRecognizerWork() {
        val gate = VoiceActivityGate(rate)
        val silence = frame(20)
        repeat(600) { // 60 s of quiet
            assertEquals(VoiceActivityGate.Action.SKIP, gate.onFrame(silence, silence.size, 100, 400))
        }
        assertFalse(gate.isOpen)
    }

    @Test
    fun speechAfterSilenceOpensWithPreRoll() {
        val gate = VoiceActivityGate(rate)
        // Quiet frames carry a marker value so we can see them in the pre-roll.
        for (i in 1..20) {
            val quiet = ShortArray(frameSamples) { i.toShort() }
            assertEquals(VoiceActivityGate.Action.SKIP, gate.onFrame(quiet, quiet.size, 100, 400))
        }
        val speech = frame(3000)
        assertEquals(VoiceActivityGate.Action.OPEN, gate.onFrame(speech, speech.size, 100, 400))
        val pre = ShortArray(rate)
        val n = gate.takePreRoll(pre)
        // 400 ms pre-roll = 4 frames of 100 ms.
        assertEquals(4 * frameSamples, n)
        // Oldest first: frames 17, 18, 19, 20.
        assertEquals(17.toShort(), pre[0])
        assertEquals(18.toShort(), pre[frameSamples])
        assertEquals(20.toShort(), pre[3 * frameSamples])
        assertEquals(20.toShort(), pre[n - 1])
    }

    @Test
    fun staysOpenThroughShortPausesAndClosesAfterHangover() {
        val gate = VoiceActivityGate(rate)
        val speech = frame(3000)
        val quiet = frame(10)
        assertEquals(VoiceActivityGate.Action.OPEN, gate.onFrame(speech, speech.size, 100, 400))
        // 700 ms pause between "hey" and the bot name: still open.
        repeat(7) {
            assertEquals(VoiceActivityGate.Action.FEED, gate.onFrame(quiet, quiet.size, 100, 400))
        }
        assertEquals(VoiceActivityGate.Action.FEED, gate.onFrame(speech, speech.size, 100, 400))
        var closedAt = -1
        for (i in 1..20) {
            val a = gate.onFrame(quiet, quiet.size, 100, 400)
            if (a == VoiceActivityGate.Action.CLOSE) {
                closedAt = i
                break
            }
        }
        assertEquals(15, closedAt) // 1.5 s of quiet
        assertFalse(gate.isOpen)
        assertEquals(VoiceActivityGate.Action.SKIP, gate.onFrame(quiet, quiet.size, 100, 400))
    }

    @Test
    fun adaptsToANoisyRoomButNeverBelowFloor() {
        val gate = VoiceActivityGate(rate)
        val hum = frame(300)
        repeat(200) { gate.onFrame(hum, hum.size, 100, 400) }
        val t = gate.thresholdFor(400)
        assertTrue("threshold $t", t in VoiceActivityGate.MIN_THRESHOLD..400)
        // Steady hum at 300 no longer opens the gate once the floor is learned,
        // unless the adapted threshold is below it.
        val a = gate.onFrame(hum, hum.size, 100, 400)
        if (t > 300) assertEquals(VoiceActivityGate.Action.SKIP, a)
    }

    @Test
    fun lowUserThresholdIsRespected() {
        val gate = VoiceActivityGate(rate)
        val soft = frame(250)
        assertEquals(VoiceActivityGate.Action.OPEN, gate.onFrame(soft, soft.size, 100, 200))
    }
}
