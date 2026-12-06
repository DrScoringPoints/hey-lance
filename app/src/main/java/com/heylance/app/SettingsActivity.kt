package com.heylance.app

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.heylance.app.databinding.ActivitySettingsBinding

class SettingsActivity : AppCompatActivity() {
    private lateinit var binding: ActivitySettingsBinding
    private lateinit var prefs: Prefs
    private var ready = false
    private var suppressListen = false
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
        bindListenSwitch()
    }

    private val exportLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        try {
            contentResolver.openOutputStream(uri)?.use { it.write(prefs.exportJson().toByteArray()) }
            Toast.makeText(this, "Bot list exported.", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Could not export: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private val importLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        try {
            val raw = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }.orEmpty()
            prefs.importJson(raw)
            bind()
            Toast.makeText(this, "Bot list imported.", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Could not import: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyCutoutPadding(binding.root)

        binding.sensitivity.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            listOf("Low", "Normal", "High")
        )

        bind()
        ready = true

        binding.listenSwitch.setOnCheckedChangeListener { _, checked ->
            if (!ready || suppressListen) return@setOnCheckedChangeListener
            if (checked) enableListening() else ListeningController.stop(this)
            bindListenSwitch()
        }
        binding.pauseLocked.setOnCheckedChangeListener { _, checked ->
            if (ready) prefs.pauseWhileLocked = checked
        }
        binding.soundGate.setOnCheckedChangeListener { _, checked ->
            if (ready) prefs.soundGate = checked
        }
        binding.skipPicker.setOnCheckedChangeListener { _, checked ->
            if (ready) prefs.skipPicker = checked
        }

        binding.manageBots.setOnClickListener {
            startActivity(Intent(this, MainActivity::class.java))
            Toast.makeText(
                this,
                "Use the main screen: tap a bot to open it, long-press to edit, or add one at the bottom.",
                Toast.LENGTH_LONG
            ).show()
        }
        binding.exportBots.setOnClickListener { exportLauncher.launch("hey-lance-bots.json") }
        binding.importBots.setOnClickListener { importLauncher.launch(arrayOf("application/json", "text/*")) }
        binding.openA11y.setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        binding.battery.setOnClickListener { requestBatteryExemption() }
        binding.shareLog.setOnClickListener {
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, "Hey Lance auto-tap log")
                putExtra(Intent.EXTRA_TEXT, prefs.readAutoTapLog())
            }
            startActivity(Intent.createChooser(send, "Share last auto-tap log"))
        }

        val ver = try {
            @Suppress("DEPRECATION")
            packageManager.getPackageInfo(packageName, 0).versionName
        } catch (_: Exception) {
            "2.0.1"
        }
        binding.version.text = "Hey Lance $ver (2026 rebuild)  ·  com.heylance.app"
    }

    override fun onResume() {
        super.onResume()
        ListeningController.onAppForeground(this)
        bindListenSwitch()
    }

    override fun onPause() {
        prefs.wakePhrase = binding.wakePhrase.text?.toString().orEmpty().ifBlank { "hey lance" }
        prefs.pickerPhrase = binding.pickerPhrase.text?.toString().orEmpty().ifBlank { "open picker" }
        prefs.sensitivity = binding.sensitivity.selectedItemPosition
        super.onPause()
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
    }

    private fun bind() {
        bindListenSwitch()
        binding.pauseLocked.isChecked = prefs.pauseWhileLocked
        binding.soundGate.isChecked = prefs.soundGate
        binding.skipPicker.isChecked = prefs.skipPicker
        binding.sensitivity.setSelection(prefs.sensitivity.coerceIn(0, 2))
        binding.wakePhrase.setText(prefs.wakePhrase)
        binding.pickerPhrase.setText(prefs.pickerPhrase)
    }

    private fun bindListenSwitch() {
        val state = ListeningController.uiState(this)
        val checked = state == ListeningController.UiState.LISTENING ||
            state == ListeningController.UiState.PAUSED_LOCKED ||
            state == ListeningController.UiState.PENDING_RESUME
        suppressListen = true
        binding.listenSwitch.isChecked = checked
        suppressListen = false
    }

    private fun requestBatteryExemption() {
        if (Build.VERSION.SDK_INT < 23) return
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        if (pm.isIgnoringBatteryOptimizations(packageName)) {
            Toast.makeText(this, "Background listening is already allowed.", Toast.LENGTH_SHORT).show()
            return
        }
        val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
        intent.data = Uri.parse("package:$packageName")
        startActivity(intent)
    }
}
