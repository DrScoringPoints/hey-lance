package com.heylance.app

import org.junit.Assert.assertEquals
import org.junit.Test

class TaskRemovedPolicyTest {
    @Test
    fun swipeDoesNotStopListening() {
        assertEquals(
            TaskRemovedPolicy.Action.KEEP_AND_RESTART,
            TaskRemovedPolicy.decide(listeningEnabled = true, hasMicPermission = true),
        )
    }

    @Test
    fun stopsWhenListeningIsOff() {
        assertEquals(
            TaskRemovedPolicy.Action.STOP,
            TaskRemovedPolicy.decide(listeningEnabled = false, hasMicPermission = true),
        )
    }

    @Test
    fun stopsWithoutMicPermission() {
        assertEquals(
            TaskRemovedPolicy.Action.STOP,
            TaskRemovedPolicy.decide(listeningEnabled = true, hasMicPermission = false),
        )
    }
}
