package com.heylance.app

/**
 * Safe click coordinates and follow-up after ACTION_CLICK. Historical
 * issue: clicking a text node did nothing, or the hit point sat under
 * the status or nav bar. Fall back to a gesture tap at the visible
 * center, clamped to the safe screen area, and verify the chat header.
 */
object ClickPolicy {
    data class Screen(
        val width: Int,
        val height: Int,
        val insetLeft: Int = 0,
        val insetTop: Int = 0,
        val insetRight: Int = 0,
        val insetBottom: Int = 0,
        val pad: Int = 8,
    )

    data class Point(val x: Int, val y: Int)

    enum class FollowUp { SUCCESS, GESTURE_TAP, RETRY_ONCE, GIVE_UP }

    fun safeTapPoint(
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
        screen: Screen,
    ): Point? {
        val safeL = screen.insetLeft + screen.pad
        val safeT = screen.insetTop + screen.pad
        val safeR = screen.width - screen.insetRight - screen.pad
        val safeB = screen.height - screen.insetBottom - screen.pad
        if (safeR <= safeL || safeB <= safeT) return null
        val l = maxOf(left, safeL)
        val t = maxOf(top, safeT)
        val r = minOf(right, safeR)
        val b = minOf(bottom, safeB)
        if (r <= l || b <= t) return null
        return Point((l + r) / 2, (t + b) / 2)
    }

    /**
     * [headerMatches] is true when the chat title/header is the bot we
     * wanted (success). If ACTION_CLICK did not get us there, try a
     * gesture tap, then retry the whole click once.
     */
    fun followUp(
        headerMatches: Boolean,
        alreadyGestured: Boolean,
        alreadyRetried: Boolean,
    ): FollowUp {
        if (headerMatches) return FollowUp.SUCCESS
        if (!alreadyGestured) return FollowUp.GESTURE_TAP
        if (!alreadyRetried) return FollowUp.RETRY_ONCE
        return FollowUp.GIVE_UP
    }

    fun headerMatches(headerText: String, name: String, label: String): Boolean {
        if (headerText.isBlank()) return false
        return AutoTapMatcher.matches(headerText, name, label)
    }
}
