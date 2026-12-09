package com.heylance.app

import org.junit.Assert.assertEquals
import org.junit.Test

class TargetAppsTest {
    private val bot = TargetApps.GROK_BOT_PACKAGE
    private val grok = TargetApps.GROK_APP_PACKAGE

    @Test
    fun grokAppTypeAlwaysUsesRegularGrok() {
        assertEquals(grok, TargetApps.packageForEntry(BotEntry.Type.GROK_APP, "anything.else"))
    }

    @Test
    fun grokBotTypeUsesResolvedPackage() {
        assertEquals(bot, TargetApps.packageForEntry(BotEntry.Type.GROK_BOT, bot))
        assertEquals("com.example.custom", TargetApps.packageForEntry(BotEntry.Type.GROK_BOT, "com.example.custom"))
    }

    @Test
    fun savedPickWinsIfStillInstalled() {
        val got = TargetApps.resolveGrokBotPackage(
            savedPackage = "com.example.sideload",
            installedPackages = setOf(bot, grok, "com.example.sideload"),
            labelsByPackage = mapOf(
                bot to "Grok Bot",
                grok to "Grok",
                "com.example.sideload" to "Grok Bot",
            ),
        )
        assertEquals("com.example.sideload", got)
    }

    @Test
    fun staleSavedPickFallsBackToKnownPackageIfInstalled() {
        val got = TargetApps.resolveGrokBotPackage(
            savedPackage = "com.old.uninstalled",
            installedPackages = setOf(bot, grok),
            labelsByPackage = mapOf(bot to "Grok Bot", grok to "Grok"),
        )
        assertEquals(bot, got)
    }

    @Test
    fun prefersExactGrokBotLabelOverPlainGrok() {
        val got = TargetApps.resolveGrokBotPackage(
            savedPackage = null,
            installedPackages = setOf("ai.x.other", grok),
            labelsByPackage = mapOf(
                grok to "Grok",
                "ai.x.other" to "Grok Bot",
            ),
        )
        assertEquals("ai.x.other", got)
    }

    @Test
    fun knownPackageWinsWhenInstalledEvenIfLabelDiffers() {
        val got = TargetApps.resolveGrokBotPackage(
            savedPackage = "",
            installedPackages = setOf(bot, grok),
            labelsByPackage = mapOf(bot to "Weird Label", grok to "Grok"),
        )
        assertEquals(bot, got)
    }

    @Test
    fun fallsBackToKnownPackageWhenNothingIsInstalled() {
        val got = TargetApps.resolveGrokBotPackage(
            savedPackage = null,
            installedPackages = emptySet(),
            labelsByPackage = emptyMap(),
        )
        assertEquals(bot, got)
    }
}
