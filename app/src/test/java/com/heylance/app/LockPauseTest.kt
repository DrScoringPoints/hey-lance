package com.heylance.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LockPauseTest {
    @Test
    fun neverPausesWhenSettingIsOff() {
        assertFalse(LockPause.shouldPause(false, screenInteractive = false, keyguardLocked = true))
        assertFalse(LockPause.shouldPause(false, screenInteractive = true, keyguardLocked = false))
    }

    @Test
    fun pausesWhenScreenIsOff() {
        assertTrue(LockPause.shouldPause(true, screenInteractive = false, keyguardLocked = true))
        assertTrue(LockPause.shouldPause(true, screenInteractive = false, keyguardLocked = false))
    }

    @Test
    fun pausesOnLockScreenEvenIfInteractive() {
        assertTrue(LockPause.shouldPause(true, screenInteractive = true, keyguardLocked = true))
    }

    @Test
    fun neverStaysPausedWhenUnlockedAndInteractive() {
        assertFalse(LockPause.shouldPause(true, screenInteractive = true, keyguardLocked = false))
    }
}
