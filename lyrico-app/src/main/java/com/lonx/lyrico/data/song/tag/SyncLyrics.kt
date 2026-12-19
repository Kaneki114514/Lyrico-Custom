package com.lonx.lyrico.data.song.tag

import android.content.Context
import android.os.ParcelFileDescriptor
import android.system.Os
import androidx.core.net.toUri
import java.io.File
import java.io.FileDescriptor
import java.io.IOException

data class SyncLyrics(val keys: List<String>, val original: List<String>, val draft: List<String> = original) {
    val changed get() = original != draft

    fun saved(): SyncLyrics? {
        val keep = draft.indices.filter { draft[it].isNotEmpty() }
        return if (keep.isEmpty()) null else SyncLyrics(keep.map { keys[it] }, keep.map { draft[it] })
    }

    private fun checked(fd: FileDescriptor): SyltTag {
        val tag = scan(fd)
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
            val actual = scan(fd)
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
        private fun scan(fd: FileDescriptor): SyltTag? = SyltTag.find { offset, count ->
            val bytes = ByteArray(count)
            var p = 0
            while (p < count) {
                val n = Os.pread(fd, bytes, p, count - p, offset + p)
                if (n <= 0) throw IOException("同步歌词读取失败")
                p += n
            }
            bytes
        }

        fun read(context: Context, path: String): SyncLyrics? {
            val uri = path.toUri()
            val descriptor = when (uri.scheme) {
                null, "file" -> ParcelFileDescriptor.open(File(uri.path ?: path), ParcelFileDescriptor.MODE_READ_ONLY)
                else -> context.contentResolver.openFileDescriptor(uri, "r")
            }
            return descriptor?.use { pfd ->
                scan(pfd.fileDescriptor)?.let { SyncLyrics(it.keys(), it.texts()) }
            }
        }
    }
}
