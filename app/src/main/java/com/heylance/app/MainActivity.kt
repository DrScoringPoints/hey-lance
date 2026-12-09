package com.heylance.app

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.heylance.app.databinding.ActivityMainBinding
import com.heylance.app.databinding.ItemBotBinding

class MainActivity : AppCompatActivity() {
    private lateinit var binding: ActivityMainBinding
    private lateinit var prefs: Prefs
    private var suppressSwitch = false
    private var pendingEnable = false

    private val permLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        if (pendingEnable) {
            pendingEnable = false
            if (ListeningController.canStart(this)) {
                ListeningController.startFromApp(this)
            } else {
                ListeningController.stop(this)
                Toast.makeText(this, R.string.mic_rationale, Toast.LENGTH_LONG).show()
            }
        }
        refresh()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyCutoutPadding(binding.root)

        binding.listenSwitch.setOnCheckedChangeListener { _, checked ->
            if (suppressSwitch) return@setOnCheckedChangeListener
            if (checked) enableListening() else ListeningController.stop(this)
            refresh()
        }
        binding.openPicker.setOnClickListener {
            startActivity(Intent(this, PickerActivity::class.java))
        }
        binding.openSettings.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        handleResumeIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleResumeIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        ListeningService.syncLockState(this)
        ListeningController.onAppForeground(this)
        refresh()
    }

    private fun handleResumeIntent(intent: Intent?) {
        if (intent?.action == ListeningController.ACTION_RESUME && prefs.listeningEnabled) {
            enableListening()
        }
    }

    private fun enableListening() {
        val missing = ListeningController.missingPermissions(this)
        if (missing.isNotEmpty()) {
            pendingEnable = true
            permLauncher.launch(missing)
            return
        }
        if (!ListeningController.startFromApp(this)) {
            Toast.makeText(this, R.string.mic_rationale, Toast.LENGTH_LONG).show()
        }
        refresh()
    }

    private fun refresh() {
        val state = ListeningController.uiState(this)
        val checked = state == ListeningController.UiState.LISTENING ||
            state == ListeningController.UiState.PAUSED_LOCKED ||
            state == ListeningController.UiState.PAUSED_TARGET ||
            state == ListeningController.UiState.PENDING_RESUME
        suppressSwitch = true
        binding.listenSwitch.isChecked = checked
        suppressSwitch = false
        binding.statusLabel.setText(
            when (state) {
                ListeningController.UiState.PAUSED_LOCKED -> R.string.listening_paused
                ListeningController.UiState.PAUSED_TARGET -> R.string.listening_paused_target
                ListeningController.UiState.LISTENING -> R.string.listening_on
                ListeningController.UiState.PENDING_RESUME -> R.string.listening_pending
                ListeningController.UiState.NEEDS_PERMISSION -> R.string.listening_needs_permission
                ListeningController.UiState.OFF -> R.string.listening_off
            }
        )
        binding.statusHint.text = when (state) {
            ListeningController.UiState.OFF ->
                getString(R.string.hint_off, prefs.wakePhrase)
            ListeningController.UiState.NEEDS_PERMISSION ->
                getString(R.string.hint_needs_permission)
            ListeningController.UiState.PENDING_RESUME ->
                getString(R.string.hint_pending)
            ListeningController.UiState.PAUSED_LOCKED ->
                getString(R.string.hint_paused)
            ListeningController.UiState.PAUSED_TARGET ->
                getString(R.string.hint_paused_target)
            ListeningController.UiState.LISTENING ->
                getString(R.string.hint_on, prefs.wakePhrase)
        }
        renderBots()
    }

    private fun renderBots() {
        val host: LinearLayout = binding.botList
        host.removeAllViews()
        val inflater = LayoutInflater.from(this)
        for (bot in prefs.bots()) {
            val row = ItemBotBinding.inflate(inflater, host, false)
            row.name.text = bot.name
            val desc = bot.description.ifBlank { bot.typeLabel() }
            val phrase = bot.phraseList().firstOrNull().orEmpty()
            row.description.text = if (phrase.isNotBlank()) "$desc  ·  $phrase" else desc
            row.root.setOnClickListener { GrokLauncher.open(this, bot) }
            row.root.setOnLongClickListener {
                startActivity(EditBotActivity.intent(this, bot.id))
                true
            }
            host.addView(row.root)
        }
        val add = TextView(this).apply {
            text = getString(R.string.add_a_bot)
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.primary))
            textSize = 16f
            setPadding(16, 32, 16, 32)
            setOnClickListener { startActivity(EditBotActivity.intent(this@MainActivity, null)) }
        }
        host.addView(add)
    }
}
