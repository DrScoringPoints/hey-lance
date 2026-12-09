package com.heylance.app

import android.app.NotificationManager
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
            val raw = contentResolver.openInputStream(uri)
                ?.bufferedReader(Charsets.UTF_8)
                ?.use { it.readText() }
                .orEmpty()
                .trim()
                .removePrefix("﻿")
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
        binding.wakeSensitivity.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            listOf("Low (strict)", "Normal", "High")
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
        binding.batterySaver.setOnCheckedChangeListener { _, checked ->
            if (ready) {
                prefs.batterySaver = checked
                ListeningService.syncLockState(this)
            }
        }
        binding.skipPicker.setOnCheckedChangeListener { _, checked ->
            if (ready) prefs.skipPicker = checked
        }
        binding.startDictation.setOnCheckedChangeListener { _, checked ->
            if (ready) prefs.startDictation = checked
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
        binding.importBots.setOnClickListener { importLauncher.launch(arrayOf("*/*")) }
        binding.openA11y.setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        binding.pickGrokBot.setOnClickListener {
            startActivity(Intent(this, PickGrokBotActivity::class.java))
        }
        binding.battery.setOnClickListener { requestBatteryExemption() }
        binding.openOverlay.setOnClickListener { requestOverlayPermission() }
        binding.openFullScreen.setOnClickListener { requestFullScreenPermission() }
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
            "2.0.6"
        }
        binding.version.text = "Hey Lance $ver (2026 rebuild)  ·  com.heylance.app"
    }

    override fun onResume() {
        super.onResume()
        ListeningService.syncLockState(this)
        ListeningController.onAppForeground(this)
        bindListenSwitch()
        bindGrokBotSummary()
    }

    override fun onPause() {
        prefs.wakePhrase = binding.wakePhrase.text?.toString().orEmpty().ifBlank { "hey lance" }
        prefs.pickerPhrase = binding.pickerPhrase.text?.toString().orEmpty().ifBlank { "open picker" }
        prefs.sensitivity = binding.sensitivity.selectedItemPosition
        prefs.wakeSensitivity = binding.wakeSensitivity.selectedItemPosition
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
        bindGrokBotSummary()
        binding.pauseLocked.isChecked = prefs.pauseWhileLocked
        binding.soundGate.isChecked = prefs.soundGate
        binding.batterySaver.isChecked = prefs.batterySaver
        binding.skipPicker.isChecked = prefs.skipPicker
        binding.sensitivity.setSelection(prefs.sensitivity.coerceIn(0, 2))
        binding.wakeSensitivity.setSelection(prefs.wakeSensitivity.coerceIn(0, 2))
        binding.startDictation.isChecked = prefs.startDictation
        binding.wakePhrase.setText(prefs.wakePhrase)
        binding.pickerPhrase.setText(prefs.pickerPhrase)
    }

    private fun bindListenSwitch() {
        val state = ListeningController.uiState(this)
        val checked = state == ListeningController.UiState.LISTENING ||
            state == ListeningController.UiState.PAUSED_LOCKED ||
            state == ListeningController.UiState.PAUSED_TARGET ||
            state == ListeningController.UiState.PENDING_RESUME
        suppressListen = true
        binding.listenSwitch.isChecked = checked
        suppressListen = false
    }

    private fun bindGrokBotSummary() {
        val pkg = prefs.resolvedGrokBotPackage()
        val saved = prefs.grokBotPackage
        val label = try {
            val appInfo = packageManager.getApplicationInfo(pkg, 0)
            packageManager.getApplicationLabel(appInfo).toString()
        } catch (_: Exception) {
            null
        }
        binding.grokBotSummary.text = when {
            label != null -> "$label ($pkg)"
            saved.isNotBlank() -> saved
            else -> "Default: Grok Bot ($pkg). Tap to pick a different app if this is wrong."
        }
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

    private fun requestOverlayPermission() {
        if (Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Display over other apps is already allowed.", Toast.LENGTH_SHORT).show()
            return
        }
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:$packageName")
        )
        startActivity(intent)
    }

    private fun requestFullScreenPermission() {
        if (Build.VERSION.SDK_INT >= 34) {
            val nm = getSystemService(NotificationManager::class.java)
            if (nm.canUseFullScreenIntent()) {
                Toast.makeText(this, "Full-screen notifications are already allowed.", Toast.LENGTH_SHORT).show()
                return
            }
            val intent = Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT)
            intent.data = Uri.parse("package:$packageName")
            startActivity(intent)
        } else {
            Toast.makeText(this, "This device does not need a separate full-screen notification setting.", Toast.LENGTH_SHORT).show()
        }
    }
}
