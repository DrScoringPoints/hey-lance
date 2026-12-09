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
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import org.vosk.LibVosk
import org.vosk.LogLevel
import org.vosk.Model
import org.vosk.Recognizer

class ListeningService : Service() {

    private val prefs by lazy { Prefs(this) }
    private var thread: Thread? = null
    @Volatile private var running = false
    @Volatile private var pausedLocked = false
    @Volatile private var pausedForTarget = false
    @Volatile private var pausedBattery = false
    @Volatile private var batteryPercent = -1
    @Volatile private var batteryCharging = false
    private val pauseLock = Object()
    private var wakeLock: PowerManager.WakeLock? = null
    @Volatile private var reloadRequested = false
    private var receiverRegistered = false
    private val handler = Handler(Looper.getMainLooper())
    private val watchdog = object : Runnable {
        override fun run() {
            if (!running || !prefs.listeningEnabled) return
            if (thread?.isAlive != true) startLoop()
            handler.postDelayed(this, 5_000L)
        }
    }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF,
                Intent.ACTION_SCREEN_ON,
                Intent.ACTION_USER_PRESENT -> syncLockState()
                Intent.ACTION_BATTERY_CHANGED -> {
                    readBattery(intent)
                    syncLockState()
                }
            }
        }
    }

    private fun readBattery(intent: Intent?) {
        if (intent == null) return
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        batteryPercent = if (level >= 0 && scale > 0) level * 100 / scale else -1
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        batteryCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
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
            addAction(Intent.ACTION_BATTERY_CHANGED)
        }
        // Sticky broadcast: returns the current battery state right away.
        readBattery(
            ContextCompat.registerReceiver(this, screenReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        )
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
        handler.removeCallbacks(watchdog)
        handler.postDelayed(watchdog, 5_000L)
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val action = TaskRemovedPolicy.decide(prefs.listeningEnabled, hasMicPermission())
        if (action == TaskRemovedPolicy.Action.KEEP_AND_RESTART) {
            // A Recents swipe must not kill listening. Re-assert the FGS and
            // ask the system to start us again if this process is still going down.
            startAsForeground()
            startLoop()
            runCatching {
                ContextCompat.startForegroundService(
                    applicationContext,
                    Intent(applicationContext, ListeningService::class.java),
                )
            }
            return
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        running = false
        isRunning = false
        synchronized(pauseLock) { pauseLock.notifyAll() }
        instance = null
        thread = null
        handler.removeCallbacks(watchdog)
        if (receiverRegistered) runCatching { unregisterReceiver(screenReceiver) }
        wakeLock?.let { if (it.isHeld) it.release() }
        super.onDestroy()
    }

    private fun startLoop() {
        if (thread?.isAlive == true) return
        running = true
        syncLockState()
        thread = Thread({ listenLoop() }, "hey-lance-listen").also { it.start() }
    }

    private fun syncLockState() {
        val pause = LockPause.shouldPause(this, prefs.pauseWhileLocked)
        val battery = BatterySaver.shouldPause(prefs.batterySaver, batteryPercent, batteryCharging)
        val changed = pausedLocked != pause || pausedBattery != battery
        pausedLocked = pause
        pausedBattery = battery
        if (changed) {
            synchronized(pauseLock) { pauseLock.notifyAll() }
            if (isRunning) updateNotification()
        }
    }

    /** While the mic is released, sleep until a screen/unlock/battery event or the timeout. */
    private fun waitWhilePaused(timeoutMs: Long) {
        synchronized(pauseLock) {
            if (!running) return
            try {
                pauseLock.wait(timeoutMs)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
    }

    private fun setWakeLockHeld(hold: Boolean) {
        val wl = wakeLock ?: return
        if (hold && !wl.isHeld) {
            wl.acquire(WAKE_LOCK_TIMEOUT_MS)
        } else if (!hold && wl.isHeld) {
            wl.release()
        }
    }

    private fun listenLoop() {
        var record: AudioRecord? = null
        var model: Model? = null
        var rec: Recognizer? = null
        val shortBuf = ShortArray(FRAME_SAMPLES)
        val byteBuf = ByteArray(FRAME_SAMPLES * 2)
        val preRollBuf = ShortArray(SAMPLE_RATE * VoiceActivityGate.PRE_ROLL_MS / 1000)
        val preRollBytes = ByteArray(preRollBuf.size * 2)
        val gate = VoiceActivityGate(SAMPLE_RATE)
        var lastFire = 0L
        var lastFalse = 0L
        var lastWakeLogLine: String? = null
        var lastLockSync = 0L
        var lastGoodFrame = 0L
        var lastRestart = 0L
        var backoff = ListenRestartPolicy.resetBackoff()

        fun stopRecord() {
            runCatching { record?.stop() }
            runCatching { record?.release() }
            record = null
            setWakeLockHeld(false)
            gate.reset()
        }

        fun startRecord(): Boolean {
            stopRecord()
            val minBuf = AudioRecord.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(SAMPLE_RATE / 5 * 2)
            val created = AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuf * 2
            )
            if (created.state != AudioRecord.STATE_INITIALIZED) {
                runCatching { created.release() }
                record = null
                return false
            }
            created.startRecording()
            record = created
            // Keep the CPU awake only while we are actually recording.
            setWakeLockHeld(true)
            return true
        }

        /** Append a wake-check line, skipping a repeat of the same line in a row (growing partials). */
        fun logWakeCheck(heard: HeardResult, ended: Boolean, wakeSens: Int, phraseMatched: Boolean) {
            val line = WakeCheckLog.line(heard, ended, wakeSens, phraseMatched)
            if (line == lastWakeLogLine) return
            lastWakeLogLine = line
            runCatching { prefs.appendAutoTapLog(line) }
        }

        /**
         * Runs the wake checks on one Vosk result. Returns true if a wake fired.
         * Partials are only asked for while the gate is open and Vosk has not
         * ended the utterance, which is what lets a confident full "hey <name>"
         * fire early.
         */
        fun checkHeard(heard: HeardResult, ended: Boolean): Boolean {
            if (heard.text.isBlank()) return false
            val firedAt = SystemClock.elapsedRealtime()
            if (firedAt - lastFire < COOLDOWN_MS) return false
            val wakeSens = prefs.wakeSensitivity
            if (WakeGate.inFalseCooldown(lastFalse, firedAt, wakeSens)) return false
            val gateOk = WakeGate.accept(heard, wakeSens, finalResult = ended)
            val match = PhraseMatcher.match(
                heard = heard.text,
                wakePhrase = prefs.wakePhrase,
                pickerPhrase = prefs.pickerPhrase,
                bots = prefs.bots(),
                skipPicker = prefs.skipPicker,
                pickerOpen = prefs.pickerOpen,
                finalResult = ended,
            )
            if (!gateOk || match == null) {
                // Log only results that named a wake phrase: those are the ones that
                // could have fired, and ordinary speech stays out of the log.
                if (match != null) logWakeCheck(heard, ended, wakeSens, phraseMatched = true)
                if (!gateOk && ended) lastFalse = firedAt
                return false
            }
            lastFire = firedAt
            handleMatch(match)
            logWakeCheck(heard, ended, wakeSens, phraseMatched = true)
            return true
        }

        fun checkResult(currentRec: Recognizer, ended: Boolean): Boolean {
            val json = if (ended) currentRec.result else currentRec.partialResult
            return checkHeard(HeardResult.parse(json), ended)
        }

        /** Feeds [n] samples to Vosk and checks the result. Returns true if a wake fired. */
        fun feedRecognizer(samples: ShortArray, n: Int, dest: ByteArray): Boolean {
            val currentRec = rec ?: return false
            if (n <= 0) return false
            shortsToBytes(samples, n, dest)
            val ended = currentRec.acceptWaveForm(dest, n * 2)
            return checkResult(currentRec, ended)
        }

        try {
            val modelDir = ModelInstaller.ensure(this)
            LibVosk.setLogLevel(LogLevel.WARNINGS)
            model = Model(modelDir.absolutePath)
            rec = buildRecognizer(model!!)
            lastGoodFrame = SystemClock.elapsedRealtime()
            // 0 = never started, so the first pass may open the mic right away.
            lastRestart = 0L

            while (running && prefs.listeningEnabled) {
                if (reloadRequested) {
                    reloadRequested = false
                    runCatching { rec?.close() }
                    rec = buildRecognizer(model!!)
                }
                val now = SystemClock.elapsedRealtime()
                if (now - lastLockSync >= LOCK_POLL_MS) {
                    lastLockSync = now
                    syncLockState()
                }
                val dictationActive = ForegroundTracker.isDictationActive(now)
                if (pausedForTarget != dictationActive) {
                    pausedForTarget = dictationActive
                    if (isRunning) updateNotification()
                }
                val healthy = record != null && record!!.state == AudioRecord.STATE_INITIALIZED &&
                    record!!.recordingState == AudioRecord.RECORDSTATE_RECORDING
                val targetFront = if (healthy && !pausedLocked && !pausedBattery && !dictationActive) {
                    ForegroundTracker.isTargetInFront(prefs.resolvedGrokBotPackage(), now)
                } else {
                    false
                }
                val action = ListenRestartPolicy.decide(
                    listeningEnabled = true,
                    lockPaused = pausedLocked,
                    batterySaverPaused = pausedBattery,
                    dictationActive = dictationActive,
                    targetAppInFront = targetFront,
                    recordHealthy = healthy,
                    lastGoodFrameAtMs = lastGoodFrame,
                    lastRestartAtMs = lastRestart,
                    nowMs = now,
                    backoffMs = backoff,
                )
                when (action) {
                    ListenRestartPolicy.Action.RELEASE_MIC -> {
                        if (record != null) {
                            stopRecord()
                            runCatching { rec?.reset() }
                        }
                        // Screen/unlock/battery events wake this early via pauseLock.
                        waitWhilePaused(PAUSED_WAIT_MS)
                    }
                    ListenRestartPolicy.Action.RESTART_MIC -> {
                        stopRecord()
                        runCatching { rec?.reset() }
                        val ok = startRecord()
                        lastRestart = SystemClock.elapsedRealtime()
                        lastGoodFrame = lastRestart
                        backoff = if (ok) ListenRestartPolicy.resetBackoff()
                            else ListenRestartPolicy.nextBackoff(backoff)
                        if (!ok) waitWhilePaused(ListenRestartPolicy.IDLE_SLEEP_MS)
                    }
                    ListenRestartPolicy.Action.RECORD -> {
                        val n = try {
                            record!!.read(shortBuf, 0, shortBuf.size)
                        } catch (_: Exception) {
                            -1
                        }
                        if (n <= 0) {
                            SystemClock.sleep(50L)
                            continue
                        }
                        // n>0 counts as a live frame even when RMS is 0 (Grok Bot
                        // can silence concurrent capture without killing the recorder).
                        lastGoodFrame = SystemClock.elapsedRealtime()
                        backoff = ListenRestartPolicy.resetBackoff()

                        val useGate = prefs.soundGate
                        val gateAction = if (useGate) {
                            gate.onFrame(shortBuf, n, n * 1000L / SAMPLE_RATE, prefs.soundThreshold())
                        } else {
                            VoiceActivityGate.Action.FEED
                        }
                        when (gateAction) {
                            VoiceActivityGate.Action.SKIP -> {
                                // Quiet: Vosk does no work on this frame.
                            }
                            VoiceActivityGate.Action.OPEN -> {
                                val pre = gate.takePreRoll(preRollBuf)
                                var fired = feedRecognizer(preRollBuf, pre, preRollBytes)
                                if (!fired) fired = feedRecognizer(shortBuf, n, byteBuf)
                                if (fired) {
                                    runCatching { rec?.reset() }
                                    gate.reset()
                                }
                            }
                            VoiceActivityGate.Action.FEED -> {
                                if (feedRecognizer(shortBuf, n, byteBuf)) {
                                    runCatching { rec?.reset() }
                                    gate.reset()
                                }
                            }
                            VoiceActivityGate.Action.CLOSE -> {
                                val currentRec = rec
                                if (currentRec != null) {
                                    feedRecognizer(shortBuf, n, byteBuf)
                                    // End of the utterance: flush Vosk's final result once.
                                    val heard = HeardResult.parse(currentRec.finalResult)
                                    if (heard.text.isNotBlank()) {
                                        checkHeard(heard, ended = true)
                                    }
                                    currentRec.reset()
                                }
                            }
                        }
                    }
                }
            }
        } catch (_: Exception) {
            // The watchdog restarts this loop if listening is still on.
        } finally {
            pausedForTarget = false
            stopRecord()
            runCatching { rec?.close() }
            runCatching { model?.close() }
            setWakeLockHeld(false)
        }
    }

    private fun buildRecognizer(model: Model): Recognizer {
        val phrases = PhraseMatcher.grammarPhrases(
            prefs.wakePhrase, prefs.pickerPhrase, prefs.bots(), includeBareNames = prefs.pickerOpen,
        ) + UNKNOWN_WORD
        // "[unk]" lets noise and other speech decode as unknown. Without it Vosk
        // must snap every sound to the closest wake phrase.
        val grammar = phrases.joinToString(prefix = "[", postfix = "]") { "\"$it\"" }
        return try {
            Recognizer(model, SAMPLE_RATE.toFloat(), grammar).also {
                it.setWords(true)
                it.setPartialWords(true)
            }
        } catch (_: Exception) {
            Recognizer(model, SAMPLE_RATE.toFloat()).also {
                it.setWords(true)
                it.setPartialWords(true)
            }
        }
    }

    private fun handleMatch(match: PhraseMatch) {
        WakeClock.markWake()
        BackgroundLaunch.launch(this, match)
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
            this,
            LaunchPolicy.requestCode(LaunchPolicy.NotifKind.LISTENING),
            Intent(this, SettingsActivity::class.java).apply {
                action = LaunchPolicy.ACTION_OPEN_SETTINGS
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val text = when {
            pausedForTarget -> getString(R.string.notif_paused_target)
            pausedLocked && prefs.pauseWhileLocked -> getString(R.string.notif_paused)
            pausedBattery -> getString(R.string.notif_paused_battery)
            else -> getString(R.string.notif_listening)
        }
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
        private const val UNKNOWN_WORD = "[unk]"
        /** Mic read size: 100 ms at 16 kHz. */
        private const val FRAME_SAMPLES = SAMPLE_RATE / 10
        private const val PAUSED_WAIT_MS = 2_000L
        private const val LOCK_POLL_MS = 2_000L
        /** Safety cap only; the lock is released explicitly whenever the mic is released. */
        private const val WAKE_LOCK_TIMEOUT_MS = 6 * 60 * 60 * 1000L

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

        fun syncLockState(context: Context) {
            val service = instance
            if (service != null) {
                service.syncLockState()
                return
            }
            val prefs = Prefs(context)
        }
    }
}
