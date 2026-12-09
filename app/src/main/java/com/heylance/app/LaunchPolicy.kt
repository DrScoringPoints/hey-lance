package com.heylance.app

/**
 * Which activity a notification or wake may start. A spoken wake must never
 * surface Main, Settings, or any other Hey Lance UI — only the trampoline,
 * which launches Grok Bot and removes itself.
 */
object LaunchPolicy {
    const val REQUEST_LISTENING = 100
    const val REQUEST_RESUME = 101
    const val REQUEST_WAKE_FSI = 102

    const val ACTION_OPEN_SETTINGS = "com.heylance.app.ACTION_OPEN_SETTINGS"
    const val ACTION_RESUME_LISTENING = "com.heylance.app.ACTION_RESUME_LISTENING"
    const val ACTION_WAKE_LAUNCH = "com.heylance.app.ACTION_WAKE_LAUNCH"

    const val TRAMPOLINE_AFFINITY = "com.heylance.app.wakelaunch"

    enum class Target { TRAMPOLINE, SETTINGS }

    enum class NotifKind { LISTENING, RESUME, WAKE_FULL_SCREEN }

    /** Only the plain listening notification may open Settings. */
    fun target(kind: NotifKind): Target = when (kind) {
        NotifKind.LISTENING -> Target.SETTINGS
        NotifKind.RESUME, NotifKind.WAKE_FULL_SCREEN -> Target.TRAMPOLINE
    }

    fun requestCode(kind: NotifKind): Int = when (kind) {
        NotifKind.LISTENING -> REQUEST_LISTENING
        NotifKind.RESUME -> REQUEST_RESUME
        NotifKind.WAKE_FULL_SCREEN -> REQUEST_WAKE_FSI
    }

    fun action(kind: NotifKind): String = when (kind) {
        NotifKind.LISTENING -> ACTION_OPEN_SETTINGS
        NotifKind.RESUME -> ACTION_RESUME_LISTENING
        NotifKind.WAKE_FULL_SCREEN -> ACTION_WAKE_LAUNCH
    }

    /**
     * If Hey Lance's UI is already in front we can start the trampoline
     * directly. A full-screen/heads-up notification would risk bringing
     * the Hey Lance task (Main or Settings) back on top of Grok Bot.
     */
    fun shouldPostFullScreen(heyLanceUiInFront: Boolean): Boolean = !heyLanceUiInFront

    fun shouldMoveTaskToBack(heyLanceUiInFront: Boolean): Boolean = heyLanceUiInFront

    fun requestCodesAreDistinct(): Boolean {
        val codes = listOf(REQUEST_LISTENING, REQUEST_RESUME, REQUEST_WAKE_FSI)
        return codes.toSet().size == codes.size
    }
}
