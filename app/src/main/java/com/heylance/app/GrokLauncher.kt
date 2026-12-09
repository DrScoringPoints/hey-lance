package com.heylance.app

import android.app.Activity
import android.app.NotificationManager
import android.app.PendingIntent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import androidx.core.app.NotificationCompat
import android.content.Context
import android.content.Intent
import android.widget.Toast

object GrokLauncher {
    const val GROK_PACKAGE = TargetApps.GROK_APP_PACKAGE

    fun open(context: Context, bot: BotEntry?) {
        // Before the auto-tap target is set: a window event can begin the session early.
        AutoTapLogRetention.noteLaunch()
        val app = context.applicationContext
        val prefs = Prefs(app)
        val pkg = if (bot == null) {
            prefs.resolvedGrokBotPackage()
        } else {
            TargetApps.packageForEntry(bot.type, prefs.resolvedGrokBotPackage())
        }
        if (bot != null && bot.type == BotEntry.Type.GROK_BOT) {
            prefs.setAutoTapTarget(bot.name, bot.matchLabel.ifBlank { bot.name })
        } else {
            prefs.clearAutoTapTarget()
        }
        val launch = app.packageManager.getLaunchIntentForPackage(pkg)
        if (launch == null) {
            val missing = if (pkg == TargetApps.GROK_APP_PACKAGE) {
                app.getString(R.string.grok_missing)
            } else {
                app.getString(R.string.grok_bot_missing, pkg)
            }
            Toast.makeText(app, missing, Toast.LENGTH_LONG).show()
            prefs.appendAutoTapLog("Target $pkg not installed; skipped launch.")
            return
        }
        val observedFront = ForegroundTracker.isTargetInFront(pkg)
        val a11y = AutoTapService.isConnected()
        // Without the Accessibility service the observed package is stale, so
        // "already in front" cannot be trusted and the launch must be sent.
        val alreadyFront = AutoTapHealth.shouldSkipLaunch(observedFront, a11y)
        val uiInFront = HeyLanceApp.isForeground
        WakeClock.markLaunch()
        logLaunch(app, "GrokLauncher pkg=$pkg alreadyFront=$alreadyFront observedFront=$observedFront a11y=${if (a11y) "on" else "OFF"} uiInFront=$uiInFront from=${context.javaClass.simpleName} bot=${bot?.name}")
        if (alreadyFront) {
            if (LaunchPolicy.shouldMoveTaskToBack(uiInFront) && context is Activity) {
                context.moveTaskToBack(true)
            }
            if (bot != null && bot.type == BotEntry.Type.GROK_BOT) kickAutoTap(app)
            return
        }
        ForegroundTracker.markLaunched(pkg)
        launch.addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
        )
        app.startActivity(launch)
        if (LaunchPolicy.shouldMoveTaskToBack(uiInFront) && context is Activity) {
            context.moveTaskToBack(true)
        }
        // Already in Grok Bot: the activity may not emit a new window event,
        // so kick auto-tap directly to switch chats.
        if (bot != null && bot.type == BotEntry.Type.GROK_BOT) kickAutoTap(app)
    }

    private val main = Handler(Looper.getMainLooper())

    /** Kick auto-tap and say so in the log if it is not there to take it. */
    private fun kickAutoTap(app: Context) {
        if (!AutoTapService.kick()) {
            logLaunch(app, "auto-tap NOT RUNNING: Accessibility service for Hey Lance is off or disconnected; cannot pick the chat or start dictation")
            postAccessibilityOffNotification(app)
            return
        }
        main.postDelayed({
            val now = SystemClock.elapsedRealtime()
            if (AutoTapHealth.kickStalled(AutoTapHealth.kickPostedAtMs, AutoTapHealth.kickAckAtMs, now)) {
                logLaunch(app, "auto-tap worker did not answer the kick within ${AutoTapHealth.KICK_ACK_MS}ms")
            }
        }, AutoTapHealth.KICK_ACK_MS + 50L)
    }

    private const val A11Y_NOTIF_ID = 19
    private const val A11Y_REQUEST = 103

    private fun postAccessibilityOffNotification(app: Context) {
        runCatching {
            ListeningController.ensureChannels(app)
            val pi = PendingIntent.getActivity(
                app,
                A11Y_REQUEST,
                Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val notif = NotificationCompat.Builder(app, ListeningController.RESUME_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_mic)
                .setContentTitle(app.getString(R.string.app_name))
                .setContentText(app.getString(R.string.notif_a11y_off))
                .setStyle(NotificationCompat.BigTextStyle().bigText(app.getString(R.string.notif_a11y_off)))
                .setContentIntent(pi)
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .build()
            (app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(A11Y_NOTIF_ID, notif)
        }
    }

    private fun logLaunch(app: Context, msg: String) {
        Prefs(app).appendAutoTapLogText(WakeClock.prefix() + " " + msg + "\n")
    }

    fun openPicker(context: Context) {
        val intent = Intent(context, PickerActivity::class.java)
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        context.startActivity(intent)
    }
}
