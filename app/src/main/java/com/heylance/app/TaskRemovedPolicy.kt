package com.heylance.app

/**
 * What the microphone foreground service should do when the user swipes
 * the app out of Recents (or Android delivers onTaskRemoved for another
 * reason). Listening must keep going; a swipe must not silence the mic.
 */
object TaskRemovedPolicy {
    enum class Action { KEEP_AND_RESTART, STOP }

    fun decide(listeningEnabled: Boolean, hasMicPermission: Boolean): Action {
        if (listeningEnabled && hasMicPermission) return Action.KEEP_AND_RESTART
        return Action.STOP
    }
}
