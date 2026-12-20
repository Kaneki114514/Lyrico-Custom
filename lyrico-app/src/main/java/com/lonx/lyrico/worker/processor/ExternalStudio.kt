package com.lonx.lyrico.worker.processor

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.lonx.lyrico.platform.storage.SafSiblingFileWriter
import com.lonx.lyrico.data.song.tag.LyricBackups
import com.lonx.lyrico.data.db.entity.BatchTaskItemEntity
import java.nio.ByteBuffer
import kotlinx.coroutines.*

/** Resolve only exact sibling names under an existing SAF tree grant. */
internal class ExternalStudio(private val context: Context) {
    data class Input(val source: Uri?, val raw: String, val outputName: String, val updating: Boolean)
    private val resolver get() = context.contentResolver

    private fun find(audio: Uri, name: String): Uri? {
        val parent = SafSiblingFileWriter.findParentDocumentId(context, audio)
            ?: throw BatchTaskSkippedException("无法定位目录 · 请通过文件夹授权")
        val list = DocumentsContract.buildChildDocumentsUriUsingTree(audio, parent)
        val fields = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME)
        return checkNotNull(resolver.query(list, fields, null, null, null)).use { cursor ->
            var hit: Uri? = null
            while (cursor.moveToNext()) {
                if (!cursor.getString(1).equals(name, true)) continue
                if (hit != null) throw BatchTaskSkippedException("同名歌词冲突 · $name")
                hit = DocumentsContract.buildDocumentUriUsingTree(audio, cursor.getString(0))
            }
            hit
        }
    }

    private fun read(uri: Uri): String = checkNotNull(resolver.openInputStream(uri)).use { input ->
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(16384)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            require(out.size() + n <= 8 * 1024 * 1024) { "外置歌词过大" }
            out.write(buffer, 0, n)
        }
        Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(out.toByteArray())).toString()
    }

    fun load(songUri: String, fileName: String, embedded: String?): Input {
        val audio = Uri.parse(songUri)
        val name = fileName.substringBeforeLast('.')
        require(name.isNotBlank() && '/' !in name)
        val ttml = find(audio, "$name.ttml")
        val source = ttml ?: find(audio, "$name.lrc")
        val raw = if (source == null) embedded.orEmpty() else read(source)
        if (raw.isBlank()) throw BatchTaskSkippedException("缺少同名歌词和主歌词")
        return Input(source, raw, "$name.ttml", ttml != null)
    }

    suspend fun save(item: BatchTaskItemEntity, input: Input, xml: String) = withContext(Dispatchers.IO) {
        val audio = Uri.parse(item.songUri)
        val target = find(audio, input.outputName)
        if (target != (if (input.updating) input.source else null) ||
            (input.source != null && read(input.source) != input.raw)) {
            throw BatchTaskSkippedException("外置歌词已变化 · 请重试")
        }
        if (target != null) LyricBackups.save(context, item.songUri + "#external",
            item.taskId + "/" + item.itemId, input.raw)
        ensureActive()
        withContext(NonCancellable) {
            val dest = target ?: run {
                val parent = checkNotNull(SafSiblingFileWriter.findParentDocumentId(context, audio))
                checkNotNull(DocumentsContract.createDocument(resolver,
                    DocumentsContract.buildDocumentUriUsingTree(audio, parent), "application/octet-stream", input.outputName))
            }
            fun write(value: String) {
                checkNotNull(resolver.openOutputStream(dest, "wt")).use { it.write(value.toByteArray()) }
                check(read(dest) == value) { "外置歌词回读不一致" }
            }
            try {
                if (target == null) check(dest == find(audio, input.outputName)) { "文件名冲突" }
                write(xml)
            } catch (e: Exception) {
                val restored = runCatching {
                    if (target != null) write(input.raw)
                    else check(DocumentsContract.deleteDocument(resolver, dest))
                }
                if (restored.isFailure) error("外置写入失败，恢复未成功，请检查文件及备份")
                throw e
            }
        }
    }
}
