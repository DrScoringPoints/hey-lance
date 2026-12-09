package com.heylance.app

import java.util.Locale

/**
 * 2.0.12: one wake-log line per wake check that named a wake phrase, accepted or rejected,
 * so the shared log shows what was heard and why it did or did not fire.
 *
 * Rejected lines carry [REJECTED_MARK] and never start an attempt in AutoTapLogRetention,
 * and only the newest [AutoTapLogRetention.KEEP_REJECTED_WAKE_LINES] of them are kept.
 */
object WakeCheckLog {
    const val ACCEPTED_MARK = "wake heard accepted"
    const val REJECTED_MARK = "wake heard rejected"

    fun sensitivityName(wakeSensitivity: Int): String = when (wakeSensitivity.coerceIn(0, 2)) {
        2 -> "High"
        1 -> "Normal"
        else -> "Low"
    }

    private fun num(v: Double?): String =
        if (v == null) "none" else String.format(Locale.US, "%.2f", v)

    fun line(heard: HeardResult, ended: Boolean, wakeSensitivity: Int, phraseMatched: Boolean): String {
        val gateReason = WakeGate.rejectReason(heard, wakeSensitivity)
        val accepted = gateReason == null && phraseMatched
        val reason = gateReason ?: if (phraseMatched) "ok" else "no-phrase-match"
        val verdict = if (accepted) ACCEPTED_MARK else REJECTED_MARK
        val kind = if (ended) "final" else "partial"
        val text = heard.text.replace('"', '\'').trim()
        return "$verdict $kind heard=\"$text\" words=${heard.wordsForLog()}" +
            " minConf=${num(heard.minConf)} threshold=${num(WakeGate.minConfidence(wakeSensitivity))}" +
            " sens=${sensitivityName(wakeSensitivity)} reason=$reason"
    }
}
