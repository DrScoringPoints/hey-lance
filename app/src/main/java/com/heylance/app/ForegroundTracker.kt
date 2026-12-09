package com.heylance.app

import android.os.SystemClock

/**
 * Last-seen foreground package and whether Grok Bot dictation/voice
 * input is actually running. Listening stays on while Grok Bot is idle
 * so "hey <bot>" can switch chats; the mic is released only while
 * dictation is active (or for a short window after we tap the mic).
 */
object ForegroundTracker {
    const val MIN_YIELD_AFTER_TAP_MS = 400L
    const val MAX_YIELD_AFTER_TAP_MS = 30_000L

    /**
     * The dictation UI flag must be re-confirmed by a Grok Bot tree scan. A
     * missed final scan once left it true forever, which kept the mic released
     * (deaf to "hey <bot>") while Grok Bot sat open.
     */
    const val MAX_UI_ACTIVE_MS = 20_000L

    @Volatile
    var observedPackage: String? = null
        private set

    @Volatile
    var launchedPackage: String? = null
        private set

    @Volatile
    var launchedAtMs: Long = 0L
        private set

    @Volatile
    var dictationUiActive: Boolean = false
        private set

    @Volatile
    private var dictationUiConfirmedAtMs: Long = 0L

    @Volatile
    var dictationTappedAtMs: Long = 0L
        private set

    fun onWindowPackage(packageName: String?) {
        val pkg = packageName?.trim().orEmpty()
        if (pkg.isEmpty()) return
        observedPackage = pkg
    }

    fun markLaunched(packageName: String) {
        val pkg = packageName.trim()
        if (pkg.isEmpty()) return
        launchedPackage = pkg
        launchedAtMs = SystemClock.elapsedRealtime()
        observedPackage = pkg
    }

    fun markDictationTapped(nowMs: Long = SystemClock.elapsedRealtime()) {
        dictationTappedAtMs = nowMs
    }

    fun setDictationUiActive(active: Boolean, nowMs: Long = SystemClock.elapsedRealtime()) {
        dictationUiActive = active
        if (active) dictationUiConfirmedAtMs = nowMs
        if (!active && dictationTappedAtMs > 0L) {
            val now = SystemClock.elapsedRealtime()
            if (now - dictationTappedAtMs >= MIN_YIELD_AFTER_TAP_MS) {
                dictationTappedAtMs = 0L
            }
        }
    }

    fun clearDictation() {
        dictationUiActive = false
        dictationTappedAtMs = 0L
    }

    fun isTargetInFront(targetPackage: String, nowMs: Long = SystemClock.elapsedRealtime()): Boolean {
        val launchedAt = if (launchedPackage == targetPackage && launchedAtMs > 0L) launchedAtMs else null
        return ListenRestartPolicy.isTargetInFront(
            targetPackage = targetPackage,
            observedPackage = observedPackage,
            launchedTargetAtMs = launchedAt,
            nowMs = nowMs,
        )
    }

    fun isDictationActive(nowMs: Long = SystemClock.elapsedRealtime()): Boolean {
        if (dictationUiActive) {
            if (nowMs - dictationUiConfirmedAtMs < MAX_UI_ACTIVE_MS) return true
            // Stale: no scan has confirmed it recently.
            dictationUiActive = false
        }
        val tapped = dictationTappedAtMs
        if (tapped <= 0L) return false
        val age = nowMs - tapped
        if (age < MIN_YIELD_AFTER_TAP_MS) return true
        if (age >= MAX_YIELD_AFTER_TAP_MS) return false
        return dictationUiActive
    }
}
