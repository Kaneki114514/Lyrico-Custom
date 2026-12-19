package com.lonx.lyrico.data.song.tag

import android.content.Context
import android.os.ParcelFileDescriptor
import android.system.Os
import androidx.core.net.toUri
import java.io.File
import java.io.FileDescriptor
import java.io.IOException

data class SyncLyrics(val keys: List<String>, val original: List<String>, val draft: List<String> = original) {
    val includesPlain get() = keys.any { it.substringAfter('/').startsWith("USLT/") }

    val changed get() = original != draft

    fun saved(): SyncLyrics? {
        val keep = draft.indices.filter { draft[it].isNotEmpty() }
        return if (keep.isEmpty()) null else SyncLyrics(keep.map { keys[it] }, keep.map { draft[it] })
    }

    private fun checked(fd: FileDescriptor): SyltTag {
        val tag = scan(fd, includesPlain)
        check(tag != null && tag.keys() == keys && tag.texts() == original) {
            "文件中的同步歌词已变化，请重新打开后编辑"
        }
        return tag
    }

    fun validate(fd: FileDescriptor) {
        checked(fd).replace(draft)
    }

    fun save(fd: FileDescriptor) {
        val tag = checked(fd)
        val next = tag.replace(draft)
        val start = next.indices.firstOrNull { next[it] != tag.bytes[it] } ?: return
        val end = next.indices.last { next[it] != tag.bytes[it] } + 1
        fun write(bytes: ByteArray) {
            var p = start
            while (p < end) {
                val n = Os.pwrite(fd, bytes, p, end - p, tag.offset + p)
                if (n <= 0) throw IOException("同步歌词写入失败")
                p += n
            }
            Os.fsync(fd)
        }
        try {
            write(next)
            val actual = scan(fd, includesPlain)
            val expected = saved()
            check(actual?.keys() == expected?.keys && actual?.texts() == expected?.original) {
                "同步歌词回读校验失败"
            }
        } catch (failure: Exception) {
            try { write(tag.bytes) } catch (rollback: Exception) { failure.addSuppressed(rollback) }
            throw failure
        }
    }

    companion object {
        private fun scan(fd: FileDescriptor, plain: Boolean): SyltTag? = SyltTag.find({ offset, count ->
            val bytes = ByteArray(count)
            var p = 0
            while (p < count) {
                val n = Os.pread(fd, bytes, p, count - p, offset + p)
                if (n <= 0) throw IOException("同步歌词读取失败")
                p += n
            }
            bytes
        }, plain)

        fun checkPlainTracks(fd: FileDescriptor, main: String?) {
            val tag = scan(fd, true) ?: return
            val plain = tag.keys().withIndex().filter { it.value.substringAfter('/').startsWith("USLT/") }
            require(plain.isEmpty() || (plain.size == 1 && tag.texts()[plain.first().index] == main)) {
                "检测到其他 USLT 歌词，请在内嵌轨中单独处理"
            }
        }

        fun read(context: Context, path: String, main: String? = null): SyncLyrics? {
            val uri = path.toUri()
            val descriptor = when (uri.scheme) {
                null, "file" -> ParcelFileDescriptor.open(File(uri.path ?: path), ParcelFileDescriptor.MODE_READ_ONLY)
                else -> context.contentResolver.openFileDescriptor(uri, "r")
            }
            return descriptor?.use { pfd ->
                val all = scan(pfd.fileDescriptor, true) ?: return@use null
                val keys = all.keys()
                val values = all.texts()
                val plain = keys.indices.filter { keys[it].substringAfter('/').startsWith("USLT/") }
                val visible = if (plain.size == 1 && values[plain.first()] == main)
                    keys.indices.filterNot { it == plain.first() } else keys.indices.toList()
                if (visible.isEmpty()) null else SyncLyrics(visible.map { keys[it] }, visible.map { values[it] })
            }
        }
    }
}
