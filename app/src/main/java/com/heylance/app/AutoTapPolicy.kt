package com.heylance.app

object AutoTapPolicy {
    const val MAX_ATTEMPTS = 6
    const val MAX_DURATION_MS = 8_000L
    const val GROK_PACKAGE = "ai.x.grok"

    enum class Action { PROCEED, STOP_NOT_GROK, STOP_CAP }

    data class Session(val startedAtMs: Long, var attempts: Int = 0)

    fun decide(
        session: Session,
        nowMs: Long,
        windowPackage: String?,
        grokPackage: String = GROK_PACKAGE,
    ): Action {
        if (windowPackage != grokPackage) return Action.STOP_NOT_GROK
        if (session.attempts >= MAX_ATTEMPTS || nowMs - session.startedAtMs >= MAX_DURATION_MS) {
            return Action.STOP_CAP
        }
        session.attempts += 1
        return Action.PROCEED
    }
}
