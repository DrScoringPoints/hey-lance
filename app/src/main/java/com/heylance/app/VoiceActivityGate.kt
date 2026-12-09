package com.heylance.app

import kotlin.math.sqrt

/**
 * Cheap energy gate in front of the Vosk recognizer.
 *
 * While the room is quiet, each mic frame is only measured (RMS) and stored in
 * a short pre-roll ring; Vosk gets nothing. When a frame's energy crosses the
 * threshold the gate opens and hands back the pre-roll first, so the start of
 * "hey" is not cut off. The gate stays open through speech and closes after
 * [hangoverMs] of quiet, letting Vosk finish the utterance on that silence.
 *
 * The threshold adapts to the room: it is the lower of the user's fixed
 * threshold and [NOISE_RATIO] times the tracked noise floor (never below
 * [MIN_THRESHOLD]).
 *
 * No Android types, so it is unit-tested on the JVM.
 */
class VoiceActivityGate(
    private val sampleRate: Int = 16_000,
    preRollMs: Int = PRE_ROLL_MS,
    private val hangoverMs: Long = HANGOVER_MS,
) {
    enum class Action {
        /** Quiet and closed: do not run the recognizer. */
        SKIP,
        /** Just opened: feed [takePreRoll] and then this frame. */
        OPEN,
        /** Open: feed this frame. */
        FEED,
        /** This frame is the end of the hangover: feed it, then the gate is closed. */
        CLOSE,
    }

    private val ring = ShortArray((sampleRate.toLong() * preRollMs / 1000L).toInt().coerceAtLeast(1))
    private var ringPos = 0
    private var ringFilled = 0

    var isOpen: Boolean = false
        private set

    private var quietMs = 0L
    private var noiseFloor = -1.0

    val noiseFloorRms: Int
        get() = if (noiseFloor < 0) 0 else noiseFloor.toInt()

    fun reset() {
        isOpen = false
        quietMs = 0L
        ringPos = 0
        ringFilled = 0
    }

    fun thresholdFor(userThreshold: Int): Int {
        if (noiseFloor < 0) return userThreshold
        val adaptive = (noiseFloor * NOISE_RATIO).toInt()
        return minOf(userThreshold, adaptive).coerceAtLeast(MIN_THRESHOLD)
    }

    /**
     * @param frame mic samples (only the first [n] are used)
     * @param frameMs duration of this frame in milliseconds
     */
    fun onFrame(frame: ShortArray, n: Int, frameMs: Long, userThreshold: Int): Action {
        val level = rms(frame, n)
        val loud = level >= thresholdFor(userThreshold)
        if (!isOpen) {
            if (!loud) {
                updateNoiseFloor(level)
                pushRing(frame, n)
                return Action.SKIP
            }
            isOpen = true
            quietMs = 0L
            return Action.OPEN
        }
        if (loud) {
            quietMs = 0L
            return Action.FEED
        }
        quietMs += frameMs
        if (quietMs >= hangoverMs) {
            isOpen = false
            quietMs = 0L
            updateNoiseFloor(level)
            // The hangover already holds ~1.5 s of quiet, so the pre-roll
            // restarts empty for the next utterance.
            ringPos = 0
            ringFilled = 0
            return Action.CLOSE
        }
        return Action.FEED
    }

    /** Copies the stored pre-roll (oldest first) into [dest]; returns the sample count. */
    fun takePreRoll(dest: ShortArray): Int {
        val count = minOf(ringFilled, dest.size)
        val start = (ringPos - ringFilled + ring.size) % ring.size
        for (i in 0 until count) {
            dest[i] = ring[(start + i) % ring.size]
        }
        ringPos = 0
        ringFilled = 0
        return count
    }

    private fun updateNoiseFloor(level: Int) {
        noiseFloor = if (noiseFloor < 0) {
            level.toDouble()
        } else if (level < noiseFloor) {
            // Follow drops quickly, rises slowly, so brief sounds don't lift it.
            noiseFloor * 0.8 + level * 0.2
        } else {
            noiseFloor * 0.98 + level * 0.02
        }
    }

    private fun pushRing(frame: ShortArray, n: Int) {
        val count = minOf(n, frame.size)
        if (count >= ring.size) {
            // Frame longer than the ring: keep its tail.
            System.arraycopy(frame, count - ring.size, ring, 0, ring.size)
            ringPos = 0
            ringFilled = ring.size
            return
        }
        for (i in 0 until count) {
            ring[ringPos] = frame[i]
            ringPos = (ringPos + 1) % ring.size
        }
        ringFilled = minOf(ring.size, ringFilled + count)
    }

    companion object {
        const val PRE_ROLL_MS = 400
        const val HANGOVER_MS = 1_500L
        const val NOISE_RATIO = 3.0
        const val MIN_THRESHOLD = 150

        fun rms(buf: ShortArray, n: Int): Int {
            if (n <= 0) return 0
            var sum = 0.0
            for (i in 0 until n) {
                val v = buf[i].toDouble()
                sum += v * v
            }
            return sqrt(sum / n).toInt()
        }
    }
}
