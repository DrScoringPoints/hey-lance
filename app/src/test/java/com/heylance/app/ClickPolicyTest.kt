package com.heylance.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClickPolicyTest {
    private val screen = ClickPolicy.Screen(width = 1080, height = 2340, insetTop = 80, insetBottom = 120)

    @Test
    fun centersInsideVisibleBounds() {
        val p = ClickPolicy.safeTapPoint(100, 400, 300, 500, screen)!!
        assertEquals(200, p.x)
        assertEquals(450, p.y)
    }

    @Test
    fun clampsOffTheStatusBar() {
        // Unclamped center would sit under the status bar (y=60).
        val p = ClickPolicy.safeTapPoint(0, 0, 200, 120, screen)!!
        assertTrue(p.y >= screen.insetTop + screen.pad)
        assertTrue(p.y <= 120)
        assertTrue(p.x >= screen.pad)
    }

    @Test
    fun clampsOffTheNavBar() {
        // Unclamped center would sit in the nav bar (y=2220).
        val p = ClickPolicy.safeTapPoint(0, 2100, 200, 2340, screen)!!
        assertTrue(p.y <= screen.height - screen.insetBottom - screen.pad)
        assertTrue(p.y >= 2100)
    }

    @Test
    fun returnsNullWhenBoundsDoNotIntersectSafeArea() {
        assertNull(ClickPolicy.safeTapPoint(0, -80, 50, 10, screen))
    }

    @Test
    fun followUpGesturesThenRetriesThenGivesUp() {
        assertEquals(ClickPolicy.FollowUp.SUCCESS, ClickPolicy.followUp(true, alreadyGestured = false, alreadyRetried = false))
        assertEquals(ClickPolicy.FollowUp.GESTURE_TAP, ClickPolicy.followUp(false, alreadyGestured = false, alreadyRetried = false))
        assertEquals(ClickPolicy.FollowUp.RETRY_ONCE, ClickPolicy.followUp(false, alreadyGestured = true, alreadyRetried = false))
        assertEquals(ClickPolicy.FollowUp.GIVE_UP, ClickPolicy.followUp(false, alreadyGestured = true, alreadyRetried = true))
    }

    @Test
    fun headerMatchesUsesFullSidebarLabel() {
        assertTrue(ClickPolicy.headerMatches("Lance · Gaming expert", "Lance", "Lance · Gaming expert"))
        assertTrue(ClickPolicy.headerMatches("Chat with Panther", "Panther", "Panther"))
    }
}
