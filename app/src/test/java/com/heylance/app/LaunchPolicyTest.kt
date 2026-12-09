package com.heylance.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LaunchPolicyTest {
    @Test
    fun onlyListeningNotificationOpensSettings() {
        assertEquals(LaunchPolicy.Target.SETTINGS, LaunchPolicy.target(LaunchPolicy.NotifKind.LISTENING))
        assertEquals(LaunchPolicy.Target.TRAMPOLINE, LaunchPolicy.target(LaunchPolicy.NotifKind.RESUME))
        assertEquals(LaunchPolicy.Target.TRAMPOLINE, LaunchPolicy.target(LaunchPolicy.NotifKind.WAKE_FULL_SCREEN))
    }

    @Test
    fun requestCodesDoNotCollide() {
        assertTrue(LaunchPolicy.requestCodesAreDistinct())
        assertEquals(LaunchPolicy.REQUEST_LISTENING, LaunchPolicy.requestCode(LaunchPolicy.NotifKind.LISTENING))
        assertEquals(LaunchPolicy.REQUEST_RESUME, LaunchPolicy.requestCode(LaunchPolicy.NotifKind.RESUME))
        assertEquals(LaunchPolicy.REQUEST_WAKE_FSI, LaunchPolicy.requestCode(LaunchPolicy.NotifKind.WAKE_FULL_SCREEN))
    }

    @Test
    fun noFullScreenIntentWhenHeyLanceUiIsInFront() {
        assertFalse(LaunchPolicy.shouldPostFullScreen(heyLanceUiInFront = true))
        assertTrue(LaunchPolicy.shouldPostFullScreen(heyLanceUiInFront = false))
    }

    @Test
    fun movesHeyLanceTaskToBackWhenUiIsInFront() {
        assertTrue(LaunchPolicy.shouldMoveTaskToBack(heyLanceUiInFront = true))
        assertFalse(LaunchPolicy.shouldMoveTaskToBack(heyLanceUiInFront = false))
    }
}
