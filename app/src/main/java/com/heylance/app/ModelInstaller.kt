package com.heylance.app

import android.content.Context
import java.io.File
import java.io.FileOutputStream

object ModelInstaller {
    private const val ASSET_DIR = "vosk-model-small-en-us"
    private const val DEST_DIR = "vosk-model-small-en-us"

    fun modelDir(context: Context): File = File(context.filesDir, DEST_DIR)

    fun ensure(context: Context): File {
        val dest = modelDir(context)
        val marker = File(dest, "conf/mfcc.conf")
        if (marker.exists()) return dest
        dest.deleteRecursively()
        dest.mkdirs()
        copyAssetDir(context, ASSET_DIR, dest)
        check(marker.exists()) { "Vosk model is missing from the app assets." }
        return dest
    }

    private fun copyAssetDir(context: Context, assetPath: String, dest: File) {
        val names = context.assets.list(assetPath) ?: return
        if (names.isEmpty()) {
            dest.parentFile?.mkdirs()
            context.assets.open(assetPath).use { input ->
                FileOutputStream(dest).use { output -> input.copyTo(output) }
            }
            return
        }
        dest.mkdirs()
        for (name in names) {
            copyAssetDir(context, "$assetPath/$name", File(dest, name))
        }
    }
}
