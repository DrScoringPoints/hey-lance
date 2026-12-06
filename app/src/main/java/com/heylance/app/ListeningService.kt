package com.heylance.app

import android.Manifest
import android.app.Notification
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import org.vosk.LibVosk
import org.vosk.LogLevel
import org.vosk.Model
import org.vosk.Recognizer
import kotlin.math.sqrt

class ListeningService : Service() {

    private val prefs by lazy { Prefs(this) }
    private var thread: Thread? = null
    @Volatile private var running = false
    @Volatile private var pausedLocked = false
    private var wakeLock: PowerManager.WakeLock? = null
    @Volatile private var reloadRequested = false
    private var receiverRegistered = false

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    prefs.screenOn = false
                    pausedLocked = prefs.pauseWhileLocked
                    updateNotification()
                }
                Intent.ACTION_USER_PRESENT, Intent.ACTION_SCREEN_ON -> {
                    if (intent.action == Intent.ACTION_USER_PRESENT || !prefs.pauseWhileLocked) {
                        prefs.screenOn = true
                        pausedLocked = false
                        updateNotification()
                    }
                }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
        if (!hasMicPermission()) {
            stopSelf()
            return
        }
        startAsForeground()
        isRunning = true
        Prefs(this).pendingResume = false
        ListeningController.cancelResumeNotification(this)
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        ContextCompat.registerReceiver(this, screenReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        receiverRegistered = true
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "heylance:listen").apply {
            setReferenceCounted(false)
        }
        instance = this
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!hasMicPermission() || !prefs.listeningEnabled) {
            isRunning = false
            stopSelf()
            return START_NOT_STICKY
        }
        startAsForeground()
        isRunning = true
        prefs.pendingResume = false
        ListeningController.cancelResumeNotification(this)
        if (intent?.action == ACTION_RELOAD) {
            reloadRequested = true
        }
        startLoop()
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        isRunning = false
        instance = null
        thread = null
        if (receiverRegistered) runCatching { unregisterReceiver(screenReceiver) }
        wakeLock?.let { if (it.isHeld) it.release() }
        super.onDestroy()
    }

    private fun startLoop() {
        if (thread?.isAlive == true) return
        running = true
        pausedLocked = prefs.pauseWhileLocked && !isInteractive()
        thread = Thread({ listenLoop() }, "hey-lance-listen").also { it.start() }
    }

    private fun isInteractive(): Boolean {
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        return pm.isInteractive
    }

    private fun listenLoop() {
        var record: AudioRecord? = null
        var model: Model? = null
        var recognizer: Recognizer? = null
        try {
            val modelDir = ModelInstaller.ensure(this)
            LibVosk.setLogLevel(LogLevel.WARNINGS)
            model = Model(modelDir.absolutePath)
            var rec = buildRecognizer(model)
            recognizer = rec
            val minBuf = AudioRecord.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(SAMPLE_RATE / 5 * 2)
            record = AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuf * 2
            )
            if (record.state != AudioRecord.STATE_INITIALIZED) return
            record.startRecording()
            wakeLock?.acquire(60 * 60 * 1000L)

            val shortBuf = ShortArray(minBuf / 2)
            val byteBuf = ByteArray(shortBuf.size * 2)
            var inUtterance = false
            var lastFire = 0L

            while (running && prefs.listeningEnabled) {
                if (reloadRequested) {
                    reloadRequested = false
                    runCatching { rec.close() }
                    rec = buildRecognizer(model)
                    recognizer = rec
                }
                val n = record.read(shortBuf, 0, shortBuf.size)
                if (n <= 0) continue
                // 1.0.12: keep the mic held while locked; only skip recognition.
                if (pausedLocked) {
                    inUtterance = false
                    continue
                }
                val rms = rms(shortBuf, n)
                val gate = prefs.soundGate
                val threshold = prefs.soundThreshold()
                if (gate && rms < threshold && !inUtterance) {
                    // 1.0.13: do not reset the recognizer on quiet frames mid-utterance.
                    continue
                }
                if (rms >= threshold) inUtterance = true
                shortsToBytes(shortBuf, n, byteBuf)
                val ended = rec.acceptWaveForm(byteBuf, n * 2)
                val text = if (ended) {
                    inUtterance = false
                    extractText(rec.result)
                } else {
                    extractText(rec.partialResult)
                }
                if (text.isBlank()) continue
                val now = SystemClock.elapsedRealtime()
                if (now - lastFire < COOLDOWN_MS) continue
                val match = PhraseMatcher.match(
                    heard = text,
                    wakePhrase = prefs.wakePhrase,
                    pickerPhrase = prefs.pickerPhrase,
                    bots = prefs.bots(),
                    skipPicker = prefs.skipPicker,
                    pickerOpen = prefs.pickerOpen,
                )
                if (match != null) {
                    lastFire = now
                    rec.reset()
                    inUtterance = false
                    handleMatch(match)
                }
            }
        } catch (_: Exception) {
            // Stay quiet; the user can toggle listening off and on.
        } finally {
            runCatching { record?.stop() }
            runCatching { record?.release() }
            runCatching { recognizer?.close() }
            runCatching { model?.close() }
            wakeLock?.let { if (it.isHeld) it.release() }
        }
    }

    private fun buildRecognizer(model: Model): Recognizer {
        val phrases = linkedSetOf<String>()
        phrases += prefs.wakePhrase
        phrases += prefs.pickerPhrase
        for (bot in prefs.bots()) {
            phrases += bot.phraseList()
            phrases += bot.name
        }
        val grammar = phrases.map { PhraseMatcher.normalize(it) }.filter { it.isNotEmpty() }
            .joinToString(prefix = "[", postfix = "]") { "\"$it\"" }
        return try {
            Recognizer(model, SAMPLE_RATE.toFloat(), grammar)
        } catch (_: Exception) {
            Recognizer(model, SAMPLE_RATE.toFloat())
        }
    }

    private fun handleMatch(match: PhraseMatch) {
        when (match.kind) {
            PhraseActionKind.OPEN_PICKER -> GrokLauncher.openPicker(this)
            PhraseActionKind.OPEN_BOT -> {
                val bot = match.botId?.let { prefs.bot(it) }
                if (bot != null) GrokLauncher.open(this, bot)
                else GrokLauncher.openPicker(this)
            }
        }
    }

    private fun extractText(json: String?): String {
        if (json.isNullOrBlank()) return ""
        val key = if (json.contains("\"partial\"")) "partial" else "text"
        val token = "\"$key\""
        val idx = json.indexOf(token)
        if (idx < 0) return ""
        val start = json.indexOf('"', idx + token.length + 1)
        if (start < 0) return ""
        val end = json.indexOf('"', start + 1)
        if (end < 0) return ""
        return json.substring(start + 1, end)
    }

    private fun rms(buf: ShortArray, n: Int): Int {
        var sum = 0.0
        for (i in 0 until n) {
            val v = buf[i].toDouble()
            sum += v * v
        }
        return sqrt(sum / n).toInt()
    }

    private fun shortsToBytes(src: ShortArray, n: Int, dest: ByteArray) {
        var j = 0
        for (i in 0 until n) {
            val s = src[i].toInt()
            dest[j++] = (s and 0xFF).toByte()
            dest[j++] = (s shr 8).toByte()
        }
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        val ch = NotificationChannel(CHANNEL_ID, getString(R.string.notif_channel), NotificationManager.IMPORTANCE_LOW)
        ch.setSound(null, null)
        ch.enableVibration(false)
        ch.setShowBadge(false)
        nm.createNotificationChannel(ch)
    }

    private fun updateNotification() {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIF_ID, buildNotification())
    }

    private fun buildNotification(): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val paused = pausedLocked && prefs.pauseWhileLocked
        val text = if (paused) getString(R.string.notif_paused) else getString(R.string.notif_listening)
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_mic)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .setSilent(true)
            .setSound(null)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    private fun hasMicPermission(): Boolean =
        checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun startAsForeground() {
        val notif = buildNotification()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else {
            startForeground(NOTIF_ID, notif)
        }
    }

    companion object {
        const val CHANNEL_ID = "hey_lance_listen"
        const val ACTION_RELOAD = "com.heylance.app.ACTION_RELOAD_GRAMMAR"
        private const val NOTIF_ID = 17
        private const val SAMPLE_RATE = 16000
        private const val COOLDOWN_MS = 1800L

        @Volatile var isRunning: Boolean = false
            private set

        @Volatile private var instance: ListeningService? = null

        fun startFromApp(context: Context): Boolean {
            if (!ListeningController.canStart(context)) return false
            return try {
                ContextCompat.startForegroundService(context, Intent(context, ListeningService::class.java))
                true
            } catch (e: IllegalStateException) {
                Prefs(context).pendingResume = true
                ListeningController.postResumeNotification(context)
                false
            }
        }

        /** @deprecated Use startFromApp from a visible activity, or ListeningController. */
        fun start(context: Context) {
            startFromApp(context)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, ListeningService::class.java))
        }

        fun requestReload() {
            instance?.reloadRequested = true
        }
    }
}
