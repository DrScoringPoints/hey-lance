package com.heylance.app

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.heylance.app.databinding.ActivityEditBotBinding

class EditBotActivity : AppCompatActivity() {
    private lateinit var binding: ActivityEditBotBinding
    private lateinit var prefs: Prefs
    private var botId: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        binding = ActivityEditBotBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyCutoutPadding(binding.root)

        binding.type.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            listOf("Grok Bot chat", "Open the Grok app")
        )
        binding.startDictation.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            listOf("Follow app setting", "Always", "Never")
        )

        botId = intent.getStringExtra(EXTRA_ID)
        val existing = botId?.let { prefs.bot(it) }
        if (existing != null) {
            binding.heading.text = "Edit bot"
            binding.name.setText(existing.name)
            binding.description.setText(existing.description)
            binding.matchLabel.setText(existing.matchLabel)
            binding.phrase.setText(existing.phrases)
            binding.type.setSelection(if (existing.type == BotEntry.Type.GROK_APP) 1 else 0)
            binding.isDefault.isChecked = existing.isDefault
            binding.startDictation.setSelection(
                when (existing.startDictation) {
                    true -> 1
                    false -> 2
                    null -> 0
                }
            )
            binding.delete.visibility = android.view.View.VISIBLE
        } else {
            binding.heading.text = "Add a bot"
            binding.delete.visibility = android.view.View.GONE
        }


        binding.phrase.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) { refreshOovWarning() }
        })
        refreshOovWarning()

        binding.save.setOnClickListener { save() }
        binding.delete.setOnClickListener { confirmDelete() }
    }


    private fun refreshOovWarning() {
        Vocab.ensureLoaded(this)
        val unknown = Vocab.unknownWords(binding.phrase.text?.toString().orEmpty())
        if (unknown.isEmpty()) {
            binding.oovWarning.visibility = View.GONE
        } else {
            binding.oovWarning.visibility = View.VISIBLE
            binding.oovWarning.text = getString(R.string.oov_warning, unknown.joinToString(", "))
        }
    }

    private fun save() {
        val name = binding.name.text?.toString()?.trim().orEmpty()
        if (name.isEmpty()) {
            Toast.makeText(this, "Name is required.", Toast.LENGTH_SHORT).show()
            return
        }
        val type = if (binding.type.selectedItemPosition == 1) BotEntry.Type.GROK_APP else BotEntry.Type.GROK_BOT
        val id = botId ?: Prefs.newId()
        val bot = BotEntry(
            id = id,
            name = name,
            description = binding.description.text?.toString()?.trim().orEmpty(),
            matchLabel = binding.matchLabel.text?.toString()?.trim().orEmpty(),
            type = type,
            phrases = binding.phrase.text?.toString()?.trim().orEmpty(),
            isDefault = binding.isDefault.isChecked,
            startDictation = when (binding.startDictation.selectedItemPosition) {
                1 -> true
                2 -> false
                else -> null
            },
        )
        prefs.upsert(bot)
        finish()
    }

    private fun confirmDelete() {
        val id = botId ?: return
        AlertDialog.Builder(this)
            .setMessage("Delete this bot?")
            .setPositiveButton("Delete") { _, _ ->
                prefs.delete(id)
                finish()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    companion object {
        private const val EXTRA_ID = "bot_id"
        fun intent(context: Context, id: String?): Intent {
            return Intent(context, EditBotActivity::class.java).apply {
                if (id != null) putExtra(EXTRA_ID, id)
            }
        }
    }
}
