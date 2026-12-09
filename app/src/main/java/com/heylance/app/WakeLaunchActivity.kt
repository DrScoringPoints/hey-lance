package com.heylance.app

import android.os.Build
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity

/**
 * Throwaway trampoline in its own task. A wake must start Grok Bot here
 * and never leave Main or Settings as the next activity in the task.
 */
class WakeLaunchActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
        BackgroundLaunch.cancel(this)
        handle(intent)
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handle(intent)
    }

    private fun handle(intent: android.content.Intent?) {
        val action = intent?.action.orEmpty()
        val picker = intent?.getBooleanExtra(BackgroundLaunch.EXTRA_OPEN_PICKER, false) == true
        val botId = intent?.getStringExtra(BackgroundLaunch.EXTRA_BOT_ID)
        val resume = action == LaunchPolicy.ACTION_RESUME_LISTENING ||
            action == ListeningController.ACTION_RESUME
        val uiInFront = HeyLanceApp.isForeground
        logWake("activity=WakeLaunchActivity action=$action picker=$picker botId=$botId resume=$resume uiInFront=$uiInFront")

        if (resume) {
            if (prefsListening()) ListeningController.startFromApp(this)
            finishTrampoline()
            return
        }

        if (LaunchPolicy.shouldMoveTaskToBack(uiInFront)) {
            moveTaskToBack(true)
        }

        if (picker) {
            logWake("starting PickerActivity (open-picker phrase)")
            GrokLauncher.openPicker(this)
        } else {
            val bot = botId?.let { Prefs(this).bot(it) }
            if (bot != null) {
                logWake("starting GrokLauncher for bot=${bot.name} type=${bot.type}")
                GrokLauncher.open(this, bot)
            } else {
                logWake("no bot id; starting PickerActivity")
                GrokLauncher.openPicker(this)
            }
        }
        finishTrampoline()
    }

    private fun prefsListening(): Boolean = Prefs(this).listeningEnabled

    private fun finishTrampoline() {
        if (Build.VERSION.SDK_INT >= 21) {
            finishAndRemoveTask()
        } else {
            finish()
        }
    }

    private fun logWake(msg: String) {
        val line = "${WakeClock.prefix()} wake $msg\n"
        Prefs(this).appendAutoTapLogText(line)
    }
}
