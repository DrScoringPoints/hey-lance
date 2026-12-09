package com.heylance.app

import android.app.ActivityOptions
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.core.app.NotificationCompat

/**
 * Start the trampoline activity from the microphone service. Android 14–16
 * blocks ordinary background activity starts, so this uses three routes:
 * a direct start when the app is already visible or can draw overlays,
 * a full-screen-intent heads-up as the reliable fallback, and
 * ActivityOptions.setPendingIntentBackgroundActivityStartMode on the
 * PendingIntent for Android 14+.
 */
object BackgroundLaunch {
    const val CHANNEL_ID = "hey_lance_launch"
    const val NOTIF_ID = 19
    const val EXTRA_OPEN_PICKER = "open_picker"
    const val EXTRA_BOT_ID = "bot_id"

    fun launch(context: Context, match: PhraseMatch) {
        val app = context.applicationContext
        val uiInFront = HeyLanceApp.isForeground
        val intent = trampolineIntent(app, match)
        logLaunch(app, "wake start trampoline uiInFront=$uiInFront kind=${match.kind} botId=${match.botId} postFsi=${LaunchPolicy.shouldPostFullScreen(uiInFront)}")
        // Try a direct start first: works in the foreground, with
        // SYSTEM_ALERT_WINDOW, and on some devices from a microphone FGS.
        runCatching { app.startActivity(intent) }
        // Snapshot uiInFront before the trampoline starts. Never post a
        // heads-up/FSI that could later surface Settings or Main.
        if (LaunchPolicy.shouldPostFullScreen(uiInFront)) {
            postFullScreen(app, intent, match)
        }
    }

    fun trampolineIntent(app: Context, match: PhraseMatch): Intent {
        return Intent(app, WakeLaunchActivity::class.java).apply {
            action = LaunchPolicy.ACTION_WAKE_LAUNCH
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_NO_ANIMATION
            )
            putExtra(EXTRA_OPEN_PICKER, match.kind == PhraseActionKind.OPEN_PICKER)
            putExtra(EXTRA_BOT_ID, match.botId)
        }
    }

    fun resumeIntent(app: Context): Intent {
        return Intent(app, WakeLaunchActivity::class.java).apply {
            action = LaunchPolicy.ACTION_RESUME_LISTENING
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
        }
    }

    private fun logLaunch(app: Context, msg: String) {
        val prefs = Prefs(app)
        val prev = prefs.readAutoTapLog().let { if (it == "No auto-tap log yet.") "" else it }
        prefs.writeAutoTapLog(prev + WakeClock.prefix() + " " + msg + "\n")
    }

    fun canDrawOverlays(context: Context): Boolean = Settings.canDrawOverlays(context)

    fun launchOptionsBundle(): Bundle? {
        if (Build.VERSION.SDK_INT < 34) return null
        val options = ActivityOptions.makeBasic()
        // ALLOWED is deprecated in API 35+; ALLOW_ALWAYS is the Android 15/16
        // replacement and is inlined as a constant at compile time.
        options.setPendingIntentBackgroundActivityStartMode(
            ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS
        )
        return options.toBundle()
    }

    fun pendingIntent(app: Context, intent: Intent): PendingIntent {
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val opts = launchOptionsBundle()
        val code = LaunchPolicy.requestCode(LaunchPolicy.NotifKind.WAKE_FULL_SCREEN)
        return if (opts != null) {
            PendingIntent.getActivity(app, code, intent, flags, opts)
        } else {
            PendingIntent.getActivity(app, code, intent, flags)
        }
    }

    fun cancel(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancel(NOTIF_ID)
    }

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val ch = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.notif_launch_channel),
            NotificationManager.IMPORTANCE_HIGH
        )
        ch.description = context.getString(R.string.notif_launch_channel_desc)
        ch.enableVibration(false)
        ch.setSound(null, null)
        ch.lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        nm.createNotificationChannel(ch)
    }

    private fun postFullScreen(app: Context, intent: Intent, match: PhraseMatch) {
        ensureChannel(app)
        val pi = pendingIntent(app, intent)
        val text = if (match.kind == PhraseActionKind.OPEN_PICKER) {
            app.getString(R.string.notif_launch_picker)
        } else {
            app.getString(R.string.notif_launch_bot)
        }
        val notif = NotificationCompat.Builder(app, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_mic)
            .setContentTitle(app.getString(R.string.app_name))
            .setContentText(text)
            .setContentIntent(pi)
            .setFullScreenIntent(pi, true)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_NAVIGATION)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()
        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIF_ID, notif)
    }
}
