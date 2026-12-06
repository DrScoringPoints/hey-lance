package com.heylance.app

import android.os.Bundle
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.heylance.app.databinding.ActivityPickerBinding
import com.heylance.app.databinding.ItemBotBinding

class PickerActivity : AppCompatActivity() {
    private lateinit var binding: ActivityPickerBinding
    private lateinit var prefs: Prefs

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        binding = ActivityPickerBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyCutoutPadding(binding.root)
        binding.list.layoutManager = LinearLayoutManager(this)
    }

    override fun onResume() {
        super.onResume()
        prefs.pickerOpen = true
        val bots = prefs.bots()
        binding.list.adapter = Adapter(bots) { bot ->
            GrokLauncher.open(this, bot)
            finish()
        }
    }

    override fun onPause() {
        prefs.pickerOpen = false
        super.onPause()
    }

    private class Adapter(
        private val bots: List<BotEntry>,
        private val onClick: (BotEntry) -> Unit,
    ) : RecyclerView.Adapter<Adapter.VH>() {
        class VH(val binding: ItemBotBinding) : RecyclerView.ViewHolder(binding.root)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val binding = ItemBotBinding.inflate(LayoutInflater.from(parent.context), parent, false)
            return VH(binding)
        }

        override fun getItemCount(): Int = bots.size

        override fun onBindViewHolder(holder: VH, position: Int) {
            val bot = bots[position]
            holder.binding.name.text = bot.name
            holder.binding.description.text = bot.description.ifBlank { bot.typeLabel() }
            holder.binding.root.setOnClickListener { onClick(bot) }
        }
    }
}
