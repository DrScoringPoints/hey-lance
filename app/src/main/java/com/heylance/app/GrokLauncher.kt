package com.heylance.app

import android.content.Context
import android.content.Intent
import android.widget.Toast

object GrokLauncher {
    const val GROK_PACKAGE = "ai.x.grok"

    fun open(context: Context, bot: BotEntry?) {
        val app = context.applicationContext
        val prefs = Prefs(app)
        if (bot != null && bot.type == BotEntry.Type.GROK_BOT) {
            prefs.setAutoTapTarget(bot.name, bot.matchLabel.ifBlank { bot.name })
        } else {
            prefs.clearAutoTapTarget()
        }
        val launch = app.packageManager.getLaunchIntentForPackage(GROK_PACKAGE)
        if (launch == null) {
            Toast.makeText(app, R.string.grok_missing, Toast.LENGTH_LONG).show()
            prefs.writeAutoTapLog("Grok app not installed; skipped launch.")
            return
        }
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        app.startActivity(launch)
    }

    fun openPicker(context: Context) {
        val intent = Intent(context, PickerActivity::class.java)
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        context.startActivity(intent)
    }
}
