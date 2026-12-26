package com.lonx.lyrico.data.song.tag

import android.content.Context
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal object LyricBackups {
    private fun folder(context: Context, uri: String): File =
        File(context.noBackupFilesDir, "lyric-backups/${UUID.nameUUIDFromBytes(uri.toByteArray())}")

    suspend fun latest(context: Context, uri: String): String? = withContext(Dispatchers.IO) {
        folder(context, uri).listFiles()?.filter { it.extension == "txt" }
            ?.maxByOrNull { it.lastModified() }?.readText()
    }

    suspend fun save(context: Context, uri: String, itemKey: String, raw: String) = withContext(Dispatchers.IO) {
        val dir = folder(context, uri)
        check(dir.isDirectory || dir.mkdirs()) { "无法创建备份目录" }
        val file = File(dir, "${UUID.nameUUIDFromBytes(itemKey.toByteArray())}.txt")
        if (!file.exists()) {
            val temp = File.createTempFile("ttml-", ".tmp", dir)
            try {
                temp.outputStream().use { out -> out.write(raw.toByteArray()); out.fd.sync() }
                check(temp.renameTo(file)) { "备份失败" }
            } finally { temp.delete() }
        }
        check(file.readText() == raw) { "原歌词与备份不一致" }
    }
}
