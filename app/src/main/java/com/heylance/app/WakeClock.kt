package com.heylance.app

import android.os.SystemClock

/** Timestamps (elapsedRealtime) from the wake word through the mic tap. */
object WakeClock {
    @Volatile var wakeAtMs: Long = 0L
        private set
    @Volatile var launchAtMs: Long = 0L
        private set
    @Volatile var frontAtMs: Long = 0L
        private set
    @Volatile var chatAtMs: Long = 0L
        private set
    @Volatile var micAtMs: Long = 0L
        private set

    fun markWake(nowMs: Long = SystemClock.elapsedRealtime()) {
        wakeAtMs = nowMs
        launchAtMs = 0L
        frontAtMs = 0L
        chatAtMs = 0L
        micAtMs = 0L
    }

    fun markLaunch(nowMs: Long = SystemClock.elapsedRealtime()) {
        if (launchAtMs == 0L) launchAtMs = nowMs
    }

    fun markFront(nowMs: Long = SystemClock.elapsedRealtime()) {
        if (frontAtMs == 0L) frontAtMs = nowMs
    }

    fun markChat(nowMs: Long = SystemClock.elapsedRealtime()) {
        if (chatAtMs == 0L) chatAtMs = nowMs
    }

    fun markMic(nowMs: Long = SystemClock.elapsedRealtime()) {
        if (micAtMs == 0L) micAtMs = nowMs
    }

    fun sinceWake(nowMs: Long = SystemClock.elapsedRealtime()): Long {
        if (wakeAtMs <= 0L) return nowMs
        return (nowMs - wakeAtMs).coerceAtLeast(0L)
    }

    fun prefix(nowMs: Long = SystemClock.elapsedRealtime()): String = "+${sinceWake(nowMs)}ms"

    fun delta(from: Long, to: Long): String {
        if (from <= 0L || to <= 0L) return "n/a"
        return "${to - from}ms"
    }

    fun summary(): String {
        val wakeToLaunch = delta(wakeAtMs, launchAtMs)
        val launchToFront = delta(launchAtMs, frontAtMs)
        val frontToChat = delta(frontAtMs, chatAtMs)
        val chatToMic = delta(chatAtMs, micAtMs)
        return "summary wake->launch=$wakeToLaunch launch->front=$launchToFront front->chat=$frontToChat chat->mic=$chatToMic"
    }
}
