package com.heylance.app

/**
 * Pure policy for when the recognition loop should hold, release, or
 * recreate the microphone. Callers apply the action; this object has
 * no Android types so it can be unit-tested.
 */
object ListenRestartPolicy {
    const val NO_FRAME_RESTART_MS = 8_000L
    const val ASSUME_TARGET_FRONT_MS = 15_000L
    const val MIN_BACKOFF_MS = 1_000L
    const val MAX_BACKOFF_MS = 15_000L
    const val IDLE_SLEEP_MS = 400L

    enum class Action { RECORD, RELEASE_MIC, RESTART_MIC }

    /**
     * After a launch, treat the target as in front until we observe a
     * different package, or until [ASSUME_TARGET_FRONT_MS] if we never
     * get a window event (Accessibility off).
     */
    fun isTargetInFront(
        targetPackage: String,
        observedPackage: String?,
        launchedTargetAtMs: Long?,
        nowMs: Long,
        assumeFrontMs: Long = ASSUME_TARGET_FRONT_MS,
    ): Boolean {
        if (targetPackage.isBlank()) return false
        if (observedPackage == targetPackage) return true
        if (observedPackage != null && observedPackage != targetPackage) return false
        if (launchedTargetAtMs != null && nowMs - launchedTargetAtMs < assumeFrontMs) return true
        return false
    }

    fun decide(
        listeningEnabled: Boolean,
        lockPaused: Boolean,
        batterySaverPaused: Boolean = false,
        dictationActive: Boolean,
        targetAppInFront: Boolean,
        recordHealthy: Boolean,
        lastGoodFrameAtMs: Long,
        lastRestartAtMs: Long,
        nowMs: Long,
        backoffMs: Long,
    ): Action {
        if (!listeningEnabled) return Action.RELEASE_MIC
        // Only yield the mic while Grok Bot dictation/voice input is actually
        // running, so "hey <bot>" still works when the app is merely open.
        if (dictationActive) return Action.RELEASE_MIC
        // Locked (pause while locked) or battery saver: release the mic completely.
        // 2.0.7 kept the recorder running here (HOLD_SKIP) and only dropped the audio.
        if (lockPaused || batterySaverPaused) return Action.RELEASE_MIC
        if (!recordHealthy) {
            return if (nowMs - lastRestartAtMs >= backoffMs) Action.RESTART_MIC else Action.RELEASE_MIC
        }
        // Idle Grok Bot in front can silence or zero our AudioRecord. That is
        // not a dead mic; keep the recorder and do not enter a restart loop.
        if (targetAppInFront) return Action.RECORD
        if (lastGoodFrameAtMs > 0L &&
            nowMs - lastGoodFrameAtMs >= NO_FRAME_RESTART_MS &&
            nowMs - lastRestartAtMs >= backoffMs
        ) {
            return Action.RESTART_MIC
        }
        return Action.RECORD
    }

    fun nextBackoff(currentMs: Long): Long =
        (currentMs.coerceAtLeast(MIN_BACKOFF_MS) * 2).coerceAtMost(MAX_BACKOFF_MS)

    fun resetBackoff(): Long = MIN_BACKOFF_MS
}
