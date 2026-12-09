package com.heylance.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

class Prefs(context: Context) {
    private val app = context.applicationContext
    private val sp = app.getSharedPreferences("hey_lance", Context.MODE_PRIVATE)

    var listeningEnabled: Boolean
        get() = sp.getBoolean("listening", false)
        set(v) { sp.edit().putBoolean("listening", v).apply() }

    var pauseWhileLocked: Boolean
        get() = sp.getBoolean("pause_locked", true)
        set(v) { sp.edit().putBoolean("pause_locked", v).apply() }

    /**
     * Voice-activity gate in front of Vosk. 2.0.8 defaults it on: the new gate
     * keeps a 400 ms pre-roll, so it no longer clips a short "hey" the way the
     * old gate did. A choice Devin saved before 2.0.8 is kept as is.
     */
    var soundGate: Boolean
        get() = sp.getBoolean("sound_gate", true)
        set(v) { sp.edit().putBoolean("sound_gate", v).apply() }

    /** Battery saver: stop listening while the battery is under 15% and not charging. Default off. */
    var batterySaver: Boolean
        get() = sp.getBoolean("battery_saver", false)
        set(v) { sp.edit().putBoolean("battery_saver", v).apply() }

    /** 0=low, 1=normal, 2=high. Sound-gate RMS threshold only. */
    var sensitivity: Int
        get() = sp.getInt("sensitivity", 2)
        set(v) { sp.edit().putInt("sensitivity", v).apply() }

    /**
     * How strict a spoken wake must be. 0=Low (strict, default), 1=Normal, 2=High.
     * Separate from [sensitivity], which is the sound-gate volume threshold.
     */
    var wakeSensitivity: Int
        get() = sp.getInt("wake_sensitivity", 0)
        set(v) { sp.edit().putInt("wake_sensitivity", v.coerceIn(0, 2)).apply() }

    /** After auto-tapping a Grok Bot chat, also tap the composer dictation mic. */
    var startDictation: Boolean
        get() = sp.getBoolean("start_dictation", true)
        set(v) { sp.edit().putBoolean("start_dictation", v).apply() }

    var skipPicker: Boolean
        get() = sp.getBoolean("skip_picker", false)
        set(v) { sp.edit().putBoolean("skip_picker", v).apply() }

    var wakePhrase: String
        get() = sp.getString("wake_phrase", "hey lance") ?: "hey lance"
        set(v) { sp.edit().putString("wake_phrase", v.trim()).apply(); ListeningService.requestReload() }

    var pickerPhrase: String
        get() = sp.getString("picker_phrase", "open picker") ?: "open picker"
        set(v) { sp.edit().putString("picker_phrase", v.trim()).apply(); ListeningService.requestReload() }

    var pickerOpen: Boolean
        get() = sp.getBoolean("picker_open", false)
        set(v) { sp.edit().putBoolean("picker_open", v).apply(); ListeningService.requestReload() }

    var screenOn: Boolean
        get() = sp.getBoolean("screen_on", true)
        set(v) { sp.edit().putBoolean("screen_on", v).apply() }

    var grokBotPackage: String
        get() = sp.getString("grok_bot_package", "") ?: ""
        set(v) { sp.edit().putString("grok_bot_package", v.trim()).apply() }

    @Volatile private var cachedTargetPkg: String? = null
    @Volatile private var cachedTargetSaved: String? = null
    @Volatile private var cachedTargetAtMs: Long = 0L

    /**
     * Resolving the Grok Bot package lists every launcher app (twice). The
     * listen loop and the accessibility handler used to do that on every
     * audio frame / event, so cache it for a minute.
     */
    fun resolvedGrokBotPackage(): String {
        val saved = grokBotPackage
        val now = android.os.SystemClock.elapsedRealtime()
        val cached = cachedTargetPkg
        if (cached != null && cachedTargetSaved == saved && now - cachedTargetAtMs < TARGET_PKG_CACHE_MS) {
            return cached
        }
        val resolved = TargetApps.resolveFromDevice(app.packageManager, saved)
        cachedTargetPkg = resolved
        cachedTargetSaved = saved
        cachedTargetAtMs = now
        return resolved
    }

    /** Listening was on, but the mic service cannot start until the app is in the foreground. */
    var pendingResume: Boolean
        get() = sp.getBoolean("pending_resume", false)
        set(v) { sp.edit().putBoolean("pending_resume", v).apply() }

    fun soundThreshold(): Int = when (sensitivity) {
        0 -> 1400
        2 -> 400
        else -> 800
    }

    fun bots(): List<BotEntry> {
        val raw = sp.getString("bots", null)
        if (raw.isNullOrBlank()) return defaultBots().also { saveBots(it) }
        return parseBots(raw)
    }

    fun bot(id: String): BotEntry? = bots().find { it.id == id }

    fun saveBots(list: List<BotEntry>) {
        val arr = JSONArray()
        for (b in list) {
            arr.put(JSONObject().apply {
                put("id", b.id)
                put("name", b.name)
                put("description", b.description)
                put("matchLabel", b.matchLabel)
                put("type", b.type.name)
                put("phrases", b.phrases)
                put("isDefault", b.isDefault)
                if (b.startDictation != null) put("startDictation", b.startDictation)
            })
        }
        sp.edit().putString("bots", arr.toString()).apply()
        ListeningService.requestReload()
    }

    fun upsert(bot: BotEntry) {
        val list = bots().toMutableList()
        if (bot.isDefault) {
            for (i in list.indices) list[i] = list[i].copy(isDefault = false)
        }
        val idx = list.indexOfFirst { it.id == bot.id }
        if (idx >= 0) list[idx] = bot else list.add(bot)
        saveBots(list)
    }

    fun delete(id: String) {
        saveBots(bots().filter { it.id != id })
    }

    /** Bot name of the last chat auto-tap reached (title matched or row click). */
    var lastChatBot: String?
        get() = sp.getString("last_chat_bot", null)
        set(v) { sp.edit().apply { if (v == null) remove("last_chat_bot") else putString("last_chat_bot", v) }.apply() }

    /** Append one already-formatted log line (no timestamp added) and keep the last 10 attempts. */
    fun appendAutoTapLogText(text: String) {
        synchronized(autoTapLogLock) {
            val prev = readRawAutoTapLog().let { if (it == AutoTapLogRetention.EMPTY) "" else it }
            writeRawAutoTapLog(AutoTapLogRetention.trim(AutoTapLogRetention.appendLines(prev, text)))
        }
    }

    fun appendAutoTapLog(line: String) {
        appendAutoTapLogText(WakeClock.prefix() + " " + line.trimEnd() + "\n")
    }

    /**
     * Write this auto-tap session's text. Only the span this session wrote before is replaced,
     * so earlier attempts stay in the file.
     */
    fun writeAutoTapSession(writer: AutoTapLogRetention.SessionWriter, sessionText: String) {
        synchronized(autoTapLogLock) {
            writeRawAutoTapLog(writer.write(readRawAutoTapLog(), sessionText))
        }
    }

    fun autoTapTarget(): Pair<String, String>? {
        val raw = sp.getString("autotap_target", null) ?: return null
        val parts = raw.split("\u0001", limit = 2)
        return (parts.getOrNull(0) ?: return null) to (parts.getOrNull(1) ?: "")
    }

    fun setAutoTapTarget(name: String, matchLabel: String) {
        sp.edit().putString("autotap_target", "$name\u0001$matchLabel").apply()
    }

    fun clearAutoTapTarget() {
        sp.edit().remove("autotap_target").apply()
    }

    private fun writeRawAutoTapLog(text: String) {
        app.getFileStreamPath("autotap.log").writeText(text)
    }

    private fun readRawAutoTapLog(): String {
        val f = app.getFileStreamPath("autotap.log")
        return if (f.exists()) f.readText() else AutoTapLogRetention.EMPTY
    }

    /**
     * The log as shared from Settings. An old long log is trimmed to the last 10 attempts
     * here, and the trimmed version is saved back so the file shrinks too.
     */
    fun readAutoTapLog(): String = synchronized(autoTapLogLock) {
        val raw = readRawAutoTapLog()
        val trimmed = AutoTapLogRetention.trim(raw)
        if (trimmed != raw) writeRawAutoTapLog(trimmed)
        trimmed
    }



    fun exportJson(): String {
        val root = JSONObject()
        root.put("version", 2)
        root.put("wakePhrase", wakePhrase)
        root.put("pickerPhrase", pickerPhrase)
        root.put("grokBotPackage", grokBotPackage.ifBlank { resolvedGrokBotPackage() })
        root.put("wakeSensitivity", wakeSensitivity)
        root.put("startDictation", startDictation)
        val arr = JSONArray()
        for (b in bots()) {
            arr.put(JSONObject().apply {
                put("id", b.id)
                put("name", b.name)
                put("description", b.description)
                put("matchLabel", b.matchLabel)
                put("type", b.type.name)
                put("phrases", b.phrases)
                put("isDefault", b.isDefault)
                if (b.startDictation != null) put("startDictation", b.startDictation)
            })
        }
        root.put("bots", arr)
        return root.toString(2)
    }

    fun importJson(raw: String) {
        val root = JSONObject(raw.trim().removePrefix("﻿"))
        if (root.has("wakePhrase")) wakePhrase = root.getString("wakePhrase")
        if (root.has("pickerPhrase")) pickerPhrase = root.getString("pickerPhrase")
        if (root.has("grokBotPackage")) grokBotPackage = root.optString("grokBotPackage")
        if (root.has("wakeSensitivity")) wakeSensitivity = root.optInt("wakeSensitivity", 0)
        if (root.has("startDictation")) startDictation = root.optBoolean("startDictation", true)
        val arr = root.optJSONArray("bots") ?: JSONArray(raw)
        val list = parseBots(arr.toString())
        if (list.isEmpty()) throw IllegalArgumentException("No bots in file")
        saveBots(list)
    }

    companion object {
        /** Shared by every Prefs instance: wake, trampoline and auto-tap threads all write the log. */
        private val autoTapLogLock = Any()

        private const val TARGET_PKG_CACHE_MS = 60_000L

        fun defaultBots(): List<BotEntry> = listOf(
            BotEntry("alpha", "Alpha", "Example bot", "Alpha", BotEntry.Type.GROK_BOT, "hey alpha", isDefault = true),
            BotEntry("beta", "Beta", "Another example bot", "Beta", BotEntry.Type.GROK_BOT, "hey beta"),
            BotEntry("grok", "Grok", "Open the Grok app", "", BotEntry.Type.GROK_APP, "hey croak, open app"),
        )

        fun newId(): String = UUID.randomUUID().toString()

        fun parseBots(raw: String): List<BotEntry> {
            val arr = JSONArray(raw)
            val out = ArrayList<BotEntry>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                out += BotEntry(
                    id = o.getString("id"),
                    name = o.getString("name"),
                    description = o.optString("description"),
                    matchLabel = o.optString("matchLabel"),
                    type = runCatching { BotEntry.Type.valueOf(o.optString("type", "GROK_BOT")) }
                        .getOrDefault(BotEntry.Type.GROK_BOT),
                    phrases = o.optString("phrases"),
                    isDefault = o.optBoolean("isDefault"),
                    startDictation = if (o.has("startDictation") && !o.isNull("startDictation"))
                        o.getBoolean("startDictation") else null,
                )
            }
            return out
        }
    }
}
