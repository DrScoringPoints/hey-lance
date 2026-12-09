package com.heylance.app

import android.os.Bundle
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.heylance.app.databinding.ActivityPickerBinding
import com.heylance.app.databinding.ItemBotBinding

class PickGrokBotActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = Prefs(this)
        val binding = ActivityPickerBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyCutoutPadding(binding.root)
        binding.pickerTitle.setText(R.string.grok_bot_app_title)
        binding.pickerHint.setText(R.string.grok_bot_app_hint)
        val current = prefs.resolvedGrokBotPackage()
        val apps = TargetApps.listLaunchable(packageManager)
        binding.list.layoutManager = LinearLayoutManager(this)
        binding.list.adapter = Adapter(apps, current) { app ->
            prefs.grokBotPackage = app.packageName
            Toast.makeText(this, getString(R.string.grok_bot_app_set, app.label), Toast.LENGTH_SHORT).show()
            finish()
        }
    }

    private class Adapter(
        private val apps: List<TargetApps.Launchable>,
        private val currentPackage: String,
        private val onClick: (TargetApps.Launchable) -> Unit,
    ) : RecyclerView.Adapter<Adapter.VH>() {
        class VH(val binding: ItemBotBinding) : RecyclerView.ViewHolder(binding.root)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val binding = ItemBotBinding.inflate(LayoutInflater.from(parent.context), parent, false)
            return VH(binding)
        }

        override fun getItemCount(): Int = apps.size

        override fun onBindViewHolder(holder: VH, position: Int) {
            val app = apps[position]
            val mark = if (app.packageName == currentPackage) "  ✓" else ""
            holder.binding.name.text = app.label + mark
            holder.binding.description.text = app.packageName
            holder.binding.root.setOnClickListener { onClick(app) }
        }
    }
}
