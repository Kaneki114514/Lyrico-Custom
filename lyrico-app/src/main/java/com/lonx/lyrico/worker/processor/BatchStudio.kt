package com.lonx.lyrico.worker.processor

import android.content.Context
import com.lonx.audiotag.model.AudioTagData
import com.lonx.audiotag.model.frontCoverOrFallback
import com.lonx.lyrico.data.db.entity.BatchTaskItemEntity
import com.lonx.lyrico.data.plugin.PluginSourceType
import com.lonx.lyrico.data.lyrics.FusionOrder
import com.lonx.lyrico.data.lyrics.LyricsFormatConfig
import com.lonx.lyrico.data.plugin.PluginCapability
import com.lonx.lyrico.domain.ttmlstudio.*
import com.lonx.lyrico.domain.ttmlstudio.StudioAssembly.Track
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
        val identity = listOf("fusion28", tags.title, tags.artist, tags.album, config.studioMode, config.studioOrder, config.lyricRenderConfig,
            StudioCheckpoint.digest(tags.lyrics.orEmpty())).joinToString("\u0000")
        return StudioCheckpoint(context, item.itemId, identity)
    }

    suspend fun prepare(tags: AudioTagData, raw: String, config: LyricsFormatConfig,
        checkpoint: StudioCheckpoint): String = withContext(Dispatchers.IO) {
        val title = tags.title.orEmpty()
        val artist = tags.artist.orEmpty()
        val cover = StudioWork.compute { decodeAlbumArtwork(tags.pictures?.frontCoverOrFallback()?.data) }
            ?: if (config.studioMode == "fusion") null else skip("缺少可用封面")
        val base = StudioWork.compute { TtmlStudioEngine.convert(TtmlStudioRequest(raw, title, artist, applyColors = false)) }
        if (!base.report.canExport || base.previewLines.isEmpty()) skip("格式或时间轴异常")
        val song = StudioSong(title, artist, base.previewLines)
        val japanese = song.japanese
        if (song.sung.isEmpty()) skip("未识别到唱词")
        val tracks = config.lyricRenderConfig?.let { StudioTracks.from(it) } ?: StudioTracks.bilingual
        var input = raw
        val mergedStage = "fusion/aligned"
        val restored = if (config.studioMode == "fusion") checkpoint.get(mergedStage) else null
        if (restored != null) input = restored
        else if (japanese && config.studioMode == "fusion") {
            if (base.previewLines.any { it.rubies.isNotEmpty() || !it.translation.isNullOrBlank() } ||
                raw.contains("transliteration", ignoreCase = true)) skip("已有注音、译文或音译，请在主搜索核对")
            val preview = mergeSources(tags, raw, song, config, checkpoint, tracks)
            if (preview.review.isNotEmpty()) skip("译文待对齐 · ${preview.review.size} 行")
            input = preview.xml
            if (preview.lines.any { !it.translation.isNullOrBlank() }) checkpoint.put(mergedStage, input)
        }
        val (output, _) = FusionPipeline.annotate(input, song, client, cover, tracks, FusionPipeline.Resources()) {
            if (!it.successful) skip("注音来源 · ${it.error.orEmpty()}")
            if ((it.matchedPercent ?: 0) < 90) skip("网页匹配度不足 · ${it.matchedPercent}%")
        }
        if (!output.report.canExport) skip("校验失败 · ${output.report.blockers.first().title}")
        if (!tracks.translationOnly && output.unresolvedCount > 0) skip("缺少假名 · ${output.unresolvedCount} 处")
        output.report.reviews.firstOrNull { it.code != "PLAYER_IMPORT_NOT_TESTED" }?.let { skip("待复核 · ${it.title}") }
        val xml = if (japanese && config.studioMode == "fusion")
            StudioWork.compute { tracks.output(output.outputTtml) } else output.outputTtml
        if (xml == raw) skip("歌词无变化")
        xml
    }

    private suspend fun mergeSources(
        tags: AudioTagData, raw: String, song: StudioSong, config: LyricsFormatConfig,
        checkpoint: StudioCheckpoint, tracks: StudioTracks,
    ): LyricFusion.Preview {
        val title = song.title.orEmpty()
        val artist = song.artist.orEmpty()
        val order = config.studioOrder.ifEmpty { FusionOrder(context).snapshot() }
        val available = sources.getSources(PluginSourceType.LYRICS).associateBy { it.id }
        val session = FusionSession(available.values.toList())
        val originalIds = order["Original"].orEmpty()
        val translatedIds = order["Translation"].orEmpty()
        val linked = tracks.translated && originalIds.isNotEmpty() &&
            originalIds.first() == translatedIds.firstOrNull()
        suspend fun fetch(part: String, translation: Boolean, full: Boolean = false): Track? {
            val ids = order[part].orEmpty()
            if (ids.isEmpty()) return null
            if (title.isBlank() || artist.isBlank()) return null
            val problems = mutableListOf<String>()
            for (id in ids) {
                currentCoroutineContext().ensureActive()
                val source = available[id]
                if (source == null) {
                    problems += "$id 未启用"
                    continue
                }
                val useFull = full && id == translatedIds.firstOrNull()
                val stage = "$part/$id/$useFull"
                checkpoint.get(stage)?.let { return Track(id, it) }
                try {
                    val xml = withTimeoutOrNull(if (id == APPLE) 26000L else 14000L) {
                        val hits = FusionCandidates.search(source, "$title $artist", title, artist,
                            null, 1, PluginCapability.SEARCH_SONGS in source.capabilities, translation,
                            verifyTranslations = false).filter { FusionCandidates.sameSong(it.song, title, artist) }
                        val hit = hits.singleOrNull() ?: hits.singleOrNull {
                            it.song.album.isNotBlank() && it.song.album == tags.album
                        } ?: error("无唯一版本")
                        val payload = session.load(hit, donor = translation && id != FusionCandidates.QQ, unique = true)
                        StudioWork.compute {
                            val result = StudioAssembly.render(id, payload, translation || useFull,
                                roman = tracks.roman && !translation).xml
                            require(result.isNotBlank()) { "歌词为空" }
                            if (translation) require(StudioDraft.translationTexts(result).isNotEmpty()) { "没有翻译" }
                            result
                        }
                    }
                    if (xml != null) {
                        checkpoint.put(stage, xml)
                        return Track(id, xml)
                    }
                    problems += "${source.name} 超时"
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    problems += "${source.name} ${e.message.orEmpty().take(64)}"
                }
            }
            if (tracks.translationOnly && translation) skip("未取得译文 · ${problems.joinToString("、")}")
            return null
        }
        return withTimeoutOrNull(45000L) {
            val main = async { fetch("Original", false, linked) }
            val secondary = async { if (tracks.translated && !linked) fetch("Translation", true) else null }
            val primary = main.await()
            val other = secondary.await() ?: if (linked && primary?.id != translatedIds.firstOrNull()) fetch("Translation", true) else null
            ensureActive()
            StudioWork.compute {
                val plan = StudioAssembly.plan(primary, other, raw, title, artist, allowCredits = true)
                val proposed = StudioSong(title, artist, plan.lines)
                // Do not replace local vocals when an automatic search picked another version.
                val selected = when {
                    song.versionKey == proposed.versionKey -> plan
                    linked && primary != null && StudioDraft.translationTexts(primary.xml).isNotEmpty() ->
                        LyricFusion.prepare(raw, primary.xml, title, artist)
                    else -> LyricFusion.prepare(raw, other?.xml, title, artist)
                }
                if (tracks.translationOnly && selected.rows.isEmpty() && selected.lines.none { !it.translation.isNullOrBlank() })
                    skip("所选版本没有译文")
                selected.applyEdits(emptyMap())
            }
        } ?: skip("插件请求超时")
    }

    suspend fun backup(item: BatchTaskItemEntity, raw: String) =
        LyricBackups.save(context, item.songUri, item.taskId + "/" + item.itemId, raw)

    private fun skip(reason: String): Nothing = throw BatchTaskSkippedException(reason)
}
