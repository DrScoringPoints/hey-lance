package com.heylance.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BatterySaverTest {
    @Test
    fun offByDefaultNeverPauses() {
        assertFalse(BatterySaver.shouldPause(enabled = false, batteryPercent = 5, charging = false))
    }

    @Test
    fun pausesUnder15PercentWhenNotCharging() {
        assertTrue(BatterySaver.shouldPause(enabled = true, batteryPercent = 14, charging = false))
        assertFalse(BatterySaver.shouldPause(enabled = true, batteryPercent = 15, charging = false))
    }

    @Test
    fun chargingKeepsListening() {
        assertFalse(BatterySaver.shouldPause(enabled = true, batteryPercent = 5, charging = true))
    }

    @Test
    fun unknownLevelDoesNotPause() {
        assertFalse(BatterySaver.shouldPause(enabled = true, batteryPercent = -1, charging = false))
    }
}
