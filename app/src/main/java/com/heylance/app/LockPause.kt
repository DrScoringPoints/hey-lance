package com.heylance.app

import android.app.KeyguardManager
import android.content.Context
import android.os.PowerManager

/**
 * "Pause while locked" must follow the real keyguard and screen state.
 * A missed ACTION_USER_PRESENT must never leave listening paused on an
 * unlocked phone.
 */
object LockPause {
    fun shouldPause(
        pauseWhileLocked: Boolean,
        screenInteractive: Boolean,
        keyguardLocked: Boolean,
    ): Boolean {
        if (!pauseWhileLocked) return false
        // Pause only when the screen is off or the keyguard is actually showing.
        return !screenInteractive || keyguardLocked
    }

    data class DeviceState(val interactive: Boolean, val keyguardLocked: Boolean)

    fun read(context: Context): DeviceState {
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        val km = context.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        return DeviceState(
            interactive = pm.isInteractive,
            keyguardLocked = km.isKeyguardLocked,
        )
    }

    fun shouldPause(context: Context, pauseWhileLocked: Boolean): Boolean {
        val state = read(context)
        return shouldPause(pauseWhileLocked, state.interactive, state.keyguardLocked)
    }
}
