package com.heylance.app

object AutoTapPolicy {
    const val MAX_ACTIONS = 24
    const val MAX_DURATION_MS = 16_000L
    const val GROK_PACKAGE = "ai.x.grok"

    enum class Action { PROCEED, WAIT, STOP_CAP }

    data class Session(
        val startedAtMs: Long,
        var attempts: Int = 0,
        var actions: Int = 0,
    )

    fun decide(
        session: Session,
        nowMs: Long,
        windowPackage: String?,
        grokPackage: String = GROK_PACKAGE,
    ): Action {
        if (session.actions >= MAX_ACTIONS || nowMs - session.startedAtMs >= MAX_DURATION_MS) {
            return Action.STOP_CAP
        }
        // Grok may not be the active window yet right after launch. Wait and
        // retry instead of aborting the session on a null or other package.
        if (windowPackage != grokPackage) return Action.WAIT
        session.attempts += 1
        return Action.PROCEED
    }

    fun recordAction(session: Session) {
        session.actions += 1
    }

    fun capReason(session: Session, nowMs: Long): String {
        val elapsed = nowMs - session.startedAtMs
        val reasons = mutableListOf<String>()
        if (session.actions >= MAX_ACTIONS) reasons += "actions=${session.actions}"
        if (elapsed >= MAX_DURATION_MS) reasons += "duration=${elapsed}ms"
        if (reasons.isEmpty()) reasons += "attempts=${session.attempts} actions=${session.actions} duration=${elapsed}ms"
        return reasons.joinToString(",")
    }
}
