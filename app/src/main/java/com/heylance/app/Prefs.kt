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

    var soundGate: Boolean
        get() = sp.getBoolean("sound_gate", false)
        set(v) { sp.edit().putBoolean("sound_gate", v).apply() }

    /** 0=low, 1=normal, 2=high */
    var sensitivity: Int
        get() = sp.getInt("sensitivity", 2)
        set(v) { sp.edit().putInt("sensitivity", v).apply() }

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
        set(v) { sp.edit().putBoolean("picker_open", v).apply() }

    var screenOn: Boolean
        get() = sp.getBoolean("screen_on", true)
        set(v) { sp.edit().putBoolean("screen_on", v).apply() }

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

    fun writeAutoTapLog(text: String) {
        app.getFileStreamPath("autotap.log").writeText(text)
    }

    fun readAutoTapLog(): String {
        val f = app.getFileStreamPath("autotap.log")
        return if (f.exists()) f.readText() else "No auto-tap log yet."
    }


    fun exportJson(): String {
        val root = JSONObject()
        root.put("version", 1)
        root.put("wakePhrase", wakePhrase)
        root.put("pickerPhrase", pickerPhrase)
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
            })
        }
        root.put("bots", arr)
        return root.toString(2)
    }

    fun importJson(raw: String) {
        val root = JSONObject(raw)
        if (root.has("wakePhrase")) wakePhrase = root.getString("wakePhrase")
        if (root.has("pickerPhrase")) pickerPhrase = root.getString("pickerPhrase")
        val arr = root.optJSONArray("bots") ?: JSONArray(raw)
        val list = parseBots(arr.toString())
        if (list.isEmpty()) throw IllegalArgumentException("No bots in file")
        saveBots(list)
    }

    companion object {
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
                )
            }
            return out
        }
    }
}
