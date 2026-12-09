package com.heylance.app

/**
 * Keeps the shared auto-tap log (autotap.log) to the last [KEEP_ATTEMPTS] heard wakes.
 *
 * One "attempt" is one heard wake:
 *  - it starts at a "wake start trampoline" line, or
 *  - at an auto-tap "start v..." line (older builds: "start target=") when that wake
 *    logged no trampoline line.
 * A "start v..." that follows the trampoline of the same wake belongs to that attempt.
 * Lines before the first attempt (for example "a11y connected") stay with the oldest attempt.
 *
 * AutoTapService rewrites its own session text on every tick. [SessionWriter] remembers the
 * exact text this session last wrote and swaps only that span, so earlier attempts in the
 * file survive and a newer wake logged after the session is not overwritten.
 */
object AutoTapLogRetention {
    const val KEEP_ATTEMPTS = 10

    /**
     * 2.0.12: rejected wake-check lines ("wake heard rejected ...") are not attempts, so
     * they never push out a real attempt. They are capped separately to this many lines.
     */
    const val KEEP_REJECTED_WAKE_LINES = 20
    const val EMPTY = "No auto-tap log yet."

    /**
     * Count of launches that can begin an auto-tap session: every wake trampoline and every
     * GrokLauncher call (voice wake or manual bot tap). Lets a SessionWriter tell "the same
     * wake began its session twice" from "a new wake/tap started".
     */
    private val launchSerial = java.util.concurrent.atomic.AtomicLong(0)

    fun noteLaunch() {
        launchSerial.incrementAndGet()
    }

    fun launchSerial(): Long = launchSerial.get()

    private val timePrefix = Regex("""^\+\d+ms\s+""")

    fun isWakeStart(line: String): Boolean = line.contains("wake start trampoline")

    fun isAutoTapStart(line: String): Boolean {
        val body = line.trim().replace(timePrefix, "")
        return body.startsWith("start v") || body.startsWith("start target=")
    }

    /** Split into attempts, oldest first. Each attempt keeps its line endings. */
    fun splitAttempts(text: String): List<String> {
        if (text.isEmpty() || text == EMPTY) return emptyList()
        val attempts = ArrayList<StringBuilder>()
        val preamble = StringBuilder()
        var cur: StringBuilder? = null
        var hasTrampoline = false
        var hasAutoTapStart = false
        fun startNew() {
            val sb = StringBuilder()
            if (attempts.isEmpty() && preamble.isNotEmpty()) {
                sb.append(preamble)
                preamble.setLength(0)
            }
            attempts.add(sb)
            cur = sb
            hasTrampoline = false
            hasAutoTapStart = false
        }
        for (line in linesWithEndings(text)) {
            when {
                isWakeStart(line) -> {
                    startNew()
                    hasTrampoline = true
                    cur!!.append(line)
                }
                isAutoTapStart(line) -> {
                    if (cur == null) {
                        startNew()
                    } else if (!hasTrampoline && hasAutoTapStart) {
                        // A second auto-tap session with no wake line in between: its own attempt.
                        startNew()
                    }
                    hasAutoTapStart = true
                    cur!!.append(line)
                }
                else -> if (cur == null) preamble.append(line) else cur!!.append(line)
            }
        }
        if (attempts.isEmpty()) return listOf(preamble.toString())
        return attempts.map { it.toString() }
    }

    fun attemptCount(text: String): Int = splitAttempts(text).size

    /** Keep only the newest [keep] attempts. */
    fun trim(text: String, keep: Int = KEEP_ATTEMPTS): String {
        if (text == EMPTY) return text
        val attempts = splitAttempts(text)
        val kept = if (attempts.size <= keep) text else attempts.takeLast(keep).joinToString("")
        return capRejectedWakeLines(kept)
    }

    fun isRejectedWakeLine(line: String): Boolean = line.contains(WakeCheckLog.REJECTED_MARK)

    /** Drop the oldest rejected wake-check lines beyond [keepRejected]. Other lines stay. */
    fun capRejectedWakeLines(text: String, keepRejected: Int = KEEP_REJECTED_WAKE_LINES): String {
        val lines = linesWithEndings(text)
        val rejected = lines.indices.filter { isRejectedWakeLine(lines[it]) }
        if (rejected.size <= keepRejected) return text
        val drop = rejected.dropLast(keepRejected).toHashSet()
        return lines.filterIndexed { i, _ -> i !in drop }.joinToString("")
    }

    private fun linesWithEndings(text: String): List<String> {
        val out = ArrayList<String>()
        var start = 0
        while (start < text.length) {
            val nl = text.indexOf('\n', start)
            if (nl < 0) {
                out.add(text.substring(start))
                break
            }
            out.add(text.substring(start, nl + 1))
            start = nl + 1
        }
        return out
    }

    /**
     * Writes one auto-tap session into the shared log without touching other attempts.
     * One instance per AutoTapService.
     */
    class SessionWriter {
        /** Exact text this session last wrote into the file, or null before its first write / after a restart. */
        private var owned: String? = null
        private var launchesAtBegin: Long = -1L

        /** Call at the start of beginSession, before the new "start v..." line is written. */
        @Synchronized
        fun onBeginSession(launchSerial: Long) {
            // Same launch as the previous beginSession (kick + window event both begin a
            // session for one wake): the new session text replaces the old one.
            // A new wake or manual launch happened since: keep the old session, append.
            if (launchSerial != launchesAtBegin) owned = null
            launchesAtBegin = launchSerial
        }

        /**
         * Put [session] into [fileText]. Returns the new file text (already trimmed to the
         * last [keep] attempts).
         */
        @Synchronized
        fun write(fileText: String, session: String, keep: Int = KEEP_ATTEMPTS): String {
            val file = if (fileText == EMPTY) "" else fileText
            val prev = owned
            val merged = if (prev != null && prev.isNotEmpty() && file.contains(prev)) {
                val at = file.lastIndexOf(prev)
                file.substring(0, at) + session + file.substring(at + prev.length)
            } else {
                appendLines(file, session)
            }
            owned = session
            return trim(merged, keep)
        }
    }

    fun appendLines(fileText: String, addition: String): String {
        val file = if (fileText == EMPTY) "" else fileText
        if (addition.isEmpty()) return file
        val sep = if (file.isEmpty() || file.endsWith("\n")) "" else "\n"
        return file + sep + addition
    }
}
