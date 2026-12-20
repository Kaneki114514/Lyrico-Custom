package com.lonx.lyrico.worker.processor

import android.content.Context
import com.lonx.audiotag.model.AudioTagData
import com.lonx.audiotag.model.frontCoverOrFallback
import com.lonx.lyrico.data.db.entity.BatchTaskItemEntity
import com.lonx.lyrico.data.plugin.PluginSourceType
import com.lonx.lyrico.data.lyrics.FusionOrder
import com.lonx.lyrico.data.lyrics.LyricsFormatConfig
import com.lonx.lyrico.data.plugin.PluginCapability
import com.lonx.lyrico.data.song.search.SongSearchResult
import com.lonx.lyrico.domain.ttmlstudio.*
import com.lonx.lyrico.plugin.source.*
import com.lonx.lyrico.platform.artwork.decodeAlbumArtwork
import kotlinx.coroutines.*
import okhttp3.OkHttpClient
import com.lonx.lyrico.data.song.tag.LyricBackups

internal class BatchStudio(
    private val context: Context,
    private val sources: SearchSourceProvider,
    private val client: OkHttpClient,
) {
    suspend fun checkEmbedded(uri: String, main: String) {
        val embedded = try {
            withContext(Dispatchers.IO) { com.lonx.lyrico.data.song.tag.SyncLyrics.read(context, uri, main) }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            skip("无法核对内嵌轨")
        }
        if (embedded != null) skip("有其他内嵌轨 · 请先打开歌词栏核对")
    }

    fun checkpoint(item: BatchTaskItemEntity, tags: AudioTagData, config: LyricsFormatConfig): StudioCheckpoint {
        val identity = listOf(tags.title, tags.artist, tags.album, config.studioMode, config.studioOrder,
            StudioCheckpoint.digest(tags.lyrics.orEmpty())).joinToString("\u0000")
        return StudioCheckpoint(context, item.itemId, identity)
    }

    suspend fun prepare(tags: AudioTagData, raw: String, config: LyricsFormatConfig,
        checkpoint: StudioCheckpoint): String = withContext(Dispatchers.IO) {
        val title = tags.title.orEmpty()
        val artist = tags.artist.orEmpty()
        val cover = decodeAlbumArtwork(tags.pictures?.frontCoverOrFallback()?.data)
            ?: skip("缺少可用封面")
        val base = TtmlStudioEngine.convert(TtmlStudioRequest(raw, title, artist, applyColors = false))
        if (!base.report.canExport || base.previewLines.isEmpty()) skip("格式或时间轴异常")
        val original = base.previewLines.map { it.original }
        val japanese = TtmlDomEditor.hasJapaneseVocals(original, title, artist)
        val sung = original.filterIndexed { i, s -> !TtmlDomEditor.isNonSungLine(s, title, artist, i) }
        if (sung.isEmpty()) skip("未识别到唱词")
        var input = raw
        if (japanese && config.studioMode == "fusion") {
            if (base.previewLines.any { it.rubies.isNotEmpty() || !it.translation.isNullOrBlank() } ||
                raw.contains("transliteration", ignoreCase = true)) skip("已有注音、译文或音译，请在主搜索核对")
            val order = config.studioOrder.ifEmpty { FusionOrder(context).snapshot() }
            val available = sources.getSources(PluginSourceType.LYRICS).associateBy { it.id }
            val fetched = mutableMapOf<String, com.lonx.lyrico.data.lyrics.LyricsResult>()
            suspend fun fetch(part: String, translation: Boolean): String? {
                val ids = order[part].orEmpty()
                if (ids.isEmpty()) return null
                if (title.isBlank() || artist.isBlank()) skip("缺少歌名或歌手")
                val problems = mutableListOf<String>()
                for (id in ids) {
                    ensureActive()
                    val source = available[id]
                    if (source == null) {
                        problems += "$id 未启用"
                        continue
                    }
                    val stage = "$part/$id"
                    checkpoint.get(stage)?.let { return it }
                    try {
                        val xml = withTimeoutOrNull(if (id == APPLE) 26000L else 14000L) {
                            val payload = fetched[id] ?: run {
                                val candidate = if (PluginCapability.SEARCH_SONGS in source.capabilities) {
                                    val hits = source.findVersions("$title $artist", title, artist).filter {
                                        it.title.trim().equals(title.trim(), true) && it.artist.trim().equals(artist.trim(), true)
                                    }
                                    hits.singleOrNull() ?: hits.singleOrNull {
                                        it.album.isNotBlank() && it.album == tags.album
                                    } ?: error("无唯一版本")
                                } else SongSearchResult("", source.id, source.name, title, artist)
                                source.getLyricsCandidates(candidate).singleOrNull()?.lyrics
                                    ?.also { fetched[id] = it } ?: error("歌词缺失或多版本")
                            }
                            LyricFusion.render(payload, translation).also { result ->
                                require(result.isNotBlank()) { "歌词为空" }
                                if (translation) require(StudioDraft.translationTexts(result).isNotEmpty()) { "没有翻译" }
                            }
                        }
                        if (xml != null) {
                            checkpoint.put(stage, xml)
                            return xml
                        }
                        problems += "${source.name} 超时"
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                        problems += "${source.name} ${e.message.orEmpty().take(64)}"
                    }
                }
                val label = if (translation) "翻译" else "原文"
                skip("${label}来源未匹配 · ${problems.joinToString("、")}")
            }
            val preview = withTimeoutOrNull(45000L) {
                val text = fetch("Original", false) ?: raw
                val donor = fetch("Translation", true)
                LyricFusion.preview(text, donor, title, artist)
            } ?: skip("插件请求超时")
            if (preview.review.isNotEmpty()) skip("译文待对齐 · ${preview.review.size} 行")
            fun key(rows: List<String>) = rows.joinToString("").filterNot { it.isWhitespace() }
            if (key(sung) != key(preview.lines.map { it.original }.filterIndexed { i, s -> !TtmlDomEditor.isNonSungLine(s, title, artist, i) })) skip("版本文本有差异，请在主搜索确认")
            input = preview.xml
        }
        val lookup = if (japanese && sung.any(JapaneseScript::hasRubyBase)) {
            ReadingSources.lookup(title, artist, client, sung, original).also {
                if (!it.successful) skip("注音来源 · ${it.error.orEmpty()}")
                if ((it.matchedPercent ?: 0) < 90) skip("网页匹配度不足 · ${it.matchedPercent}%")
            }
        } else null
        ensureActive()
        val output = TtmlStudioEngine.convert(TtmlStudioRequest(input, title, artist, cover,
            onlineReadings = lookup?.entries.orEmpty(), applyColors = true))
        if (!output.report.canExport) skip("校验失败 · ${output.report.blockers.first().title}")
        if (output.unresolvedCount > 0) skip("缺少假名 · ${output.unresolvedCount} 处")
        output.report.reviews.firstOrNull { it.code != "PLAYER_IMPORT_NOT_TESTED" }?.let { skip("待复核 · ${it.title}") }
        if (output.outputTtml == raw) skip("歌词无变化")
        output.outputTtml
    }

    suspend fun backup(item: BatchTaskItemEntity, raw: String) =
        LyricBackups.save(context, item.songUri, item.taskId + "/" + item.itemId, raw)

    private fun skip(reason: String): Nothing = throw BatchTaskSkippedException(reason)
}
