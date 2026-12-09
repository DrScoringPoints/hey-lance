package com.heylance.app

/**
 * How to walk Grok Bot's bot list (id contains home-roster-scroll) without
 * looping. Historical issue: a bot off-screen needed a scroll, and a
 * repeating forward-only scroll could cycle forever.
 */
object ScrollSearch {
    const val MAX_STEPS = 14
    const val MAX_SIDEBAR_TRIES = 3

    enum class Step { FOUND, OPEN_SIDEBAR, SCROLL_FORWARD, SCROLL_BACKWARD, SWIPE_FORWARD, SWIPE_BACKWARD, STOP }

    data class State(
        var steps: Int = 0,
        var sidebarTries: Int = 0,
        var goingForward: Boolean = true,
        var forwardDone: Boolean = false,
        var backwardDone: Boolean = false,
        var usedSwipeForward: Boolean = false,
        var usedSwipeBackward: Boolean = false,
        val seen: MutableSet<String> = mutableSetOf(),
    )

    /**
     * [fingerprint] is a stable snapshot of the currently visible row texts.
     * An unchanged fingerprint after a scroll means we hit the end of that
     * direction (or ACTION_SCROLL did nothing and a swipe may be needed).
     */
    fun next(
        rowVisible: Boolean,
        sidebarOpen: Boolean,
        fingerprint: String,
        lastStep: Step?,
        state: State,
    ): Step {
        if (rowVisible) return Step.FOUND
        if (state.steps >= MAX_STEPS) return Step.STOP
        if (!sidebarOpen) {
            if (state.sidebarTries >= MAX_SIDEBAR_TRIES) return Step.STOP
            state.sidebarTries += 1
            state.steps += 1
            return Step.OPEN_SIDEBAR
        }
        if (fingerprint.isNotEmpty() && !state.seen.add(fingerprint)) {
            // End of this direction, or a loop.
            return endOfDirection(lastStep, state)
        }
        return continueDirection(state)
    }

    private fun endOfDirection(lastStep: Step?, state: State): Step {
        val lastWasScroll = lastStep == Step.SCROLL_FORWARD || lastStep == Step.SCROLL_BACKWARD
        if (lastWasScroll) {
            if (lastStep == Step.SCROLL_FORWARD && !state.usedSwipeForward) {
                state.usedSwipeForward = true
                state.steps += 1
                return Step.SWIPE_FORWARD
            }
            if (lastStep == Step.SCROLL_BACKWARD && !state.usedSwipeBackward) {
                state.usedSwipeBackward = true
                state.steps += 1
                return Step.SWIPE_BACKWARD
            }
        }
        if (state.goingForward) {
            state.forwardDone = true
            state.goingForward = false
            if (!state.backwardDone) {
                state.steps += 1
                return Step.SCROLL_BACKWARD
            }
        } else {
            state.backwardDone = true
            if (!state.forwardDone) {
                state.goingForward = true
                state.steps += 1
                return Step.SCROLL_FORWARD
            }
        }
        return Step.STOP
    }

    private fun continueDirection(state: State): Step {
        state.steps += 1
        return if (state.goingForward) Step.SCROLL_FORWARD else Step.SCROLL_BACKWARD
    }
}
