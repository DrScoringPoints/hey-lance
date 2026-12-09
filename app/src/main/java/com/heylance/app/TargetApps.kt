package com.heylance.app

import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build

/**
 * The regular Grok app and the Grok Bot app are different packages.
 * Grok Bot's Play Store id is [GROK_BOT_PACKAGE] (confirmed Dec 2026:
 * https://play.google.com/store/apps/details?id=ai.x.grok.bot).
 */
object TargetApps {
    const val GROK_APP_PACKAGE = "ai.x.grok"
    const val GROK_BOT_PACKAGE = "ai.x.grok.bot"

    data class Launchable(val packageName: String, val label: String)

    fun packageForEntry(type: BotEntry.Type, grokBotPackage: String): String {
        return when (type) {
            BotEntry.Type.GROK_APP -> GROK_APP_PACKAGE
            BotEntry.Type.GROK_BOT -> grokBotPackage.ifBlank { GROK_BOT_PACKAGE }
        }
    }

    /**
     * Prefer a still-installed saved pick, then the known Play Store package
     * if it is installed, then an installed app whose launcher label is
     * exactly "Grok Bot". Fall back to the known package even if it is not
     * installed yet, so the launcher can show a clear missing-app message.
     */
    fun resolveGrokBotPackage(
        savedPackage: String?,
        installedPackages: Set<String>,
        labelsByPackage: Map<String, String>,
        defaultPackage: String = GROK_BOT_PACKAGE,
    ): String {
        val saved = savedPackage?.trim().orEmpty()
        if (saved.isNotEmpty() && saved in installedPackages) return saved
        if (defaultPackage in installedPackages) return defaultPackage
        val labelled = labelsByPackage
            .filter { (pkg, label) ->
                pkg in installedPackages && label.trim().equals("Grok Bot", ignoreCase = true)
            }
            .keys
        if (defaultPackage in labelled) return defaultPackage
        if (labelled.size == 1) return labelled.first()
        if (labelled.isNotEmpty()) return labelled.sorted().first()
        return defaultPackage
    }

    fun isLaunchable(pm: PackageManager, packageName: String): Boolean {
        if (packageName.isBlank()) return false
        return pm.getLaunchIntentForPackage(packageName) != null
    }

    fun listLaunchable(pm: PackageManager): List<Launchable> {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = if (Build.VERSION.SDK_INT >= 33) {
            pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(intent, 0)
        }
        val out = ArrayList<Launchable>(resolved.size)
        val seen = HashSet<String>()
        for (info in resolved) {
            val pkg = info.activityInfo?.packageName ?: continue
            if (!seen.add(pkg)) continue
            val label = info.loadLabel(pm)?.toString()?.trim().orEmpty().ifBlank { pkg }
            out += Launchable(pkg, label)
        }
        return out.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.label })
    }

    fun installedPackages(pm: PackageManager): Set<String> =
        listLaunchable(pm).map { it.packageName }.toSet()

    fun labelsByPackage(pm: PackageManager): Map<String, String> =
        listLaunchable(pm).associate { it.packageName to it.label }

    fun resolveFromDevice(pm: PackageManager, savedPackage: String?): String {
        return resolveGrokBotPackage(savedPackage, installedPackages(pm), labelsByPackage(pm))
    }
}
