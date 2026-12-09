package com.heylance.app

import android.Manifest
import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

/**
 * Single gate for starting the microphone foreground service.
 * The mic FGS is only started from a visible activity after RECORD_AUDIO is granted.
 */
object ListeningController {
    const val ACTION_RESUME = "com.heylance.app.ACTION_RESUME_LISTENING"
    const val RESUME_CHANNEL_ID = "hey_lance_resume"
    const val RESUME_NOTIF_ID = 18

    enum class UiState { OFF, NEEDS_PERMISSION, PENDING_RESUME, LISTENING, PAUSED_LOCKED, PAUSED_TARGET }

    fun hasMic(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    fun hasNotifications(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < 33) return true
        return ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
    }

    fun missingPermissions(context: Context): Array<String> {
        val needed = mutableListOf<String>()
        if (!hasMic(context)) needed += Manifest.permission.RECORD_AUDIO
        if (Build.VERSION.SDK_INT >= 33 && !hasNotifications(context)) {
            needed += Manifest.permission.POST_NOTIFICATIONS
        }
        return needed.toTypedArray()
    }

    fun canStart(context: Context): Boolean = hasMic(context)

    fun uiState(context: Context): UiState {
        val prefs = Prefs(context)
        if (!prefs.listeningEnabled) return UiState.OFF
        if (!hasMic(context)) return UiState.NEEDS_PERMISSION
        if (prefs.pendingResume && !ListeningService.isRunning) return UiState.PENDING_RESUME
        if (ListeningService.isRunning && LockPause.shouldPause(context, prefs.pauseWhileLocked)) {
            return UiState.PAUSED_LOCKED
        }
        if (ListeningService.isRunning && ForegroundTracker.isDictationActive()) {
            return UiState.PAUSED_TARGET
        }
        // Enabled, permission granted, and not waiting on a foreground resume.
        return UiState.LISTENING
    }

    /** Call only from a visible activity. */
    fun startFromApp(activity: Activity): Boolean {
        val prefs = Prefs(activity)
        if (!hasMic(activity)) {
            prefs.listeningEnabled = false
            prefs.pendingResume = false
            return false
        }
        prefs.listeningEnabled = true
        prefs.pendingResume = false
        cancelResumeNotification(activity)
        return ListeningService.startFromApp(activity)
    }

    fun stop(context: Context) {
        val prefs = Prefs(context)
        prefs.listeningEnabled = false
        prefs.pendingResume = false
        cancelResumeNotification(context)
        ListeningService.stop(context)
    }

    /**
     * After boot or an app update, do not start the mic FGS. Ask the user to resume
     * from a visible context (notification tap or opening the app).
     */
    fun requestResumeAfterBackground(context: Context) {
        val prefs = Prefs(context)
        if (!prefs.listeningEnabled) return
        prefs.pendingResume = true
        postResumeNotification(context)
    }

    /** When a visible activity comes to the foreground. */
    fun onAppForeground(activity: Activity) {
        val prefs = Prefs(activity)
        if (!prefs.listeningEnabled) return
        if (!hasMic(activity)) {
            prefs.listeningEnabled = false
            prefs.pendingResume = false
            cancelResumeNotification(activity)
            return
        }
        if (ListeningService.isRunning) return
        startFromApp(activity)
    }

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val resume = NotificationChannel(
            RESUME_CHANNEL_ID,
            context.getString(R.string.notif_resume_channel),
            NotificationManager.IMPORTANCE_DEFAULT
        )
        resume.setSound(null, null)
        resume.enableVibration(false)
        nm.createNotificationChannel(resume)
        val listen = NotificationChannel(
            ListeningService.CHANNEL_ID,
            context.getString(R.string.notif_channel),
            NotificationManager.IMPORTANCE_LOW
        )
        listen.setSound(null, null)
        listen.enableVibration(false)
        listen.setShowBadge(false)
        nm.createNotificationChannel(listen)
        BackgroundLaunch.ensureChannel(context)
    }

    fun postResumeNotification(context: Context) {
        ensureChannels(context)
        val app = context.applicationContext
        val open = BackgroundLaunch.resumeIntent(app)
        val pi = PendingIntent.getActivity(
            app,
            LaunchPolicy.requestCode(LaunchPolicy.NotifKind.RESUME),
            open,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notif = NotificationCompat.Builder(app, RESUME_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_mic)
            .setContentTitle(app.getString(R.string.app_name))
            .setContentText(app.getString(R.string.notif_tap_to_resume))
            .setContentIntent(pi)
            .setAutoCancel(true)
            .setOngoing(false)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(RESUME_NOTIF_ID, notif)
    }

    fun cancelResumeNotification(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancel(RESUME_NOTIF_ID)
    }
}
