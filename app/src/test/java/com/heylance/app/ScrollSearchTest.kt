package com.heylance.app

import org.junit.Assert.assertEquals
import org.junit.Test

class ScrollSearchTest {
    @Test
    fun foundWhenRowIsVisible() {
        val s = ScrollSearch.State()
        assertEquals(
            ScrollSearch.Step.FOUND,
            ScrollSearch.next(rowVisible = true, sidebarOpen = true, fingerprint = "a", lastStep = null, state = s),
        )
        assertEquals(0, s.steps)
    }

    @Test
    fun opensSidebarWhenClosed() {
        val s = ScrollSearch.State()
        assertEquals(
            ScrollSearch.Step.OPEN_SIDEBAR,
            ScrollSearch.next(rowVisible = false, sidebarOpen = false, fingerprint = "", lastStep = null, state = s),
        )
        assertEquals(1, s.sidebarTries)
    }

    @Test
    fun stopsAfterMaxSidebarTries() {
        val s = ScrollSearch.State(sidebarTries = ScrollSearch.MAX_SIDEBAR_TRIES)
        assertEquals(
            ScrollSearch.Step.STOP,
            ScrollSearch.next(rowVisible = false, sidebarOpen = false, fingerprint = "", lastStep = null, state = s),
        )
    }

    @Test
    fun scrollsForwardThenStopsOnRepeatedFingerprintAfterSwipe() {
        val s = ScrollSearch.State()
        val first = ScrollSearch.next(false, true, "page1", null, s)
        assertEquals(ScrollSearch.Step.SCROLL_FORWARD, first)
        val same = ScrollSearch.next(false, true, "page1", ScrollSearch.Step.SCROLL_FORWARD, s)
        assertEquals(ScrollSearch.Step.SWIPE_FORWARD, same)
        val still = ScrollSearch.next(false, true, "page1", ScrollSearch.Step.SWIPE_FORWARD, s)
        assertEquals(ScrollSearch.Step.SCROLL_BACKWARD, still)
    }

    @Test
    fun stopsAtMaxSteps() {
        val s = ScrollSearch.State(steps = ScrollSearch.MAX_STEPS)
        assertEquals(
            ScrollSearch.Step.STOP,
            ScrollSearch.next(false, true, "x", null, s),
        )
    }

    @Test
    fun newFingerprintKeepsScrollingForward() {
        val s = ScrollSearch.State()
        assertEquals(ScrollSearch.Step.SCROLL_FORWARD, ScrollSearch.next(false, true, "p1", null, s))
        assertEquals(ScrollSearch.Step.SCROLL_FORWARD, ScrollSearch.next(false, true, "p2", ScrollSearch.Step.SCROLL_FORWARD, s))
    }
}
