package com.lonx.lyrico.worker.processor

import android.content.Context
import android.util.AtomicFile
import java.io.File
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/** Private, disposable intermediates only. Original lyric backups live outside cache. */
internal class StudioCheckpoint(context: Context, itemId: String, private val identity: String) {
    private val dir = File(context.cacheDir, "studio-v24/" + digest(itemId))
    private fun file(stage: String) = AtomicFile(File(dir, digest(identity + stage) + ".gz"))

    fun get(stage: String): String? = runCatching {
        GZIPInputStream(file(stage).openRead()).bufferedReader().use { it.readText() }
    }.getOrNull()

    fun put(stage: String, text: String) {
        if (text.isBlank() || text.length > 2000000) return
        runCatching {
            if (!dir.isDirectory && !dir.mkdirs()) return
            val file = file(stage)
            val output = file.startWrite()
            try {
                val compressed = GZIPOutputStream(output)
                compressed.write(text.toByteArray())
                compressed.finish()
                file.finishWrite(output)
            } catch (e: Exception) {
                file.failWrite(output)
            }
        }
    }

    fun clear() { runCatching { dir.deleteRecursively() } }

    companion object {
        fun digest(value: String): String =
            MessageDigest.getInstance("SHA-256").digest(value.toByteArray())
                .joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }
    }
}
