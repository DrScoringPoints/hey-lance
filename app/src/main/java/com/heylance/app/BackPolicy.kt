package com.heylance.app

/**
 * When auto-tap may press Back, and when it should reopen Grok Bot.
 *
 * 2.0.8 failure (2026-12-08): ticks run every ~80 ms but a Back takes several
 * hundred ms to animate. Back was pressed again on the same, not yet changed,
 * chat screen, then once more on a transition frame (screen=OTHER). Three
 * Backs walked chat -> home -> out of Grok Bot, into Facebook and the launcher,
 * and the session then idled on the wrong app until the 16 s cap.
 */
object BackPolicy {
    /** A Back needs this long to take effect before the screen is trusted again. */
    const val SETTLE_AFTER_BACK_MS = 900L

    /** A screen with no composer and no roster is usually a transition frame. */
    const val OTHER_SETTLE_MS = 1_200L

    /** Out of Grok Bot this long after one of our Backs means we overshot. */
    const val LEFT_APP_MS = 400L

    fun mayPressBack(
        kind: ScreenClassifier.Kind?,
        nowMs: Long,
        lastBackAtMs: Long,
        otherSinceMs: Long,
    ): Boolean {
        if (lastBackAtMs > 0L && nowMs - lastBackAtMs < SETTLE_AFTER_BACK_MS) return false
        if (kind == ScreenClassifier.Kind.OTHER && otherSinceMs > 0L &&
            nowMs - otherSinceMs < OTHER_SETTLE_MS
        ) {
            return false
        }
        return true
    }

    /**
     * Reopen Grok Bot once if one of our own Backs took us out of it. Never
     * before the first Back, so the normal "launching, Facebook still in
     * front" wait is untouched. Hey Lance's own package is never a target.
     */
    fun shouldRelaunch(
        backTries: Int,
        alreadyRelaunched: Boolean,
        windowPackage: String?,
        targetPackage: String,
        windowIsIme: Boolean,
        nowMs: Long,
        leftSinceMs: Long,
    ): Boolean {
        if (alreadyRelaunched || backTries <= 0 || leftSinceMs <= 0L) return false
        if (windowPackage.isNullOrBlank() || windowPackage == targetPackage || windowIsIme) return false
        return nowMs - leftSinceMs >= LEFT_APP_MS
    }
}
