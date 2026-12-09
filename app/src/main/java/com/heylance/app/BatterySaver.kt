package com.heylance.app

/** Optional "Battery saver": stop listening under 15% unless the phone is charging. Default off. */
object BatterySaver {
    const val LOW_BATTERY_PERCENT = 15

    fun shouldPause(enabled: Boolean, batteryPercent: Int, charging: Boolean): Boolean {
        if (!enabled) return false
        if (charging) return false
        if (batteryPercent < 0) return false
        return batteryPercent < LOW_BATTERY_PERCENT
    }
}
