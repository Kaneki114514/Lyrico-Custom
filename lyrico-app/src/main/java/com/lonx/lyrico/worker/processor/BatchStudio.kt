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
        val identity = listOf("fusion28.2", tags.title, tags.artist, tags.album, config.studioMode, config.studioOrder.ifEmpty { FusionOrder(context).snapshot() }, config.lyricRenderConfig,
            StudioCheckpoint.digest(tags.lyrics.orEmpty())).joinToString("\u0000")
        return StudioCheckpoint(context, item.itemId, identity)
    }

    data class Prepared(val xml: String, val notice: String?)

    suspend fun prepare(tags: AudioTagData, raw: String, config: LyricsFormatConfig,
        checkpoint: StudioCheckpoint): Prepared = withContext(Dispatchers.IO) {
        val warnings = linkedSetOf<String>()
        val fusion = config.studioMode == "fusion"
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
        val allowPartial = fusion && !tracks.translationOnly
        var input = raw
        var selectedSong = song
        val mergedStage = "fusion/aligned"
        val restored = if (config.studioMode == "fusion") checkpoint.get(mergedStage) else null
        val restoredLines = restored?.let { StudioWork.compute {
            runCatching { StudioDraft.displayLines(it) }.getOrNull()
        } }?.takeIf { it.isNotEmpty() }
        if (restored != null && restoredLines != null) {
            input = restored
            selectedSong = StudioSong(title, artist, restoredLines)
        } else if (japanese && config.studioMode == "fusion") {
            if (base.previewLines.any { it.rubies.isNotEmpty() || !it.translation.isNullOrBlank() } ||
                raw.contains("transliteration", ignoreCase = true)) skip("已有注音、译文或音译，请在主搜索核对")
            val preview = mergeSources(tags, raw, song, config, checkpoint, tracks)
            if (preview.review.isNotEmpty()) {
                if (!allowPartial) skip("译文待对齐 · ${preview.review.size} 行")
                warnings += "译文待对齐 ${preview.review.size} 行"
            }
            input = preview.xml
            selectedSong = StudioSong(title, artist, preview.lines)
            val translated = preview.lines.any { LyricFusion.isTranslation(it.translation.orEmpty()) }
            if (tracks.translated && !translated) {
                if (tracks.translationOnly) skip("未取得可用译文")
                warnings += "未取得译文"
            }
            if (preview.review.isEmpty() && translated) checkpoint.put(mergedStage, input)
        }
        val (output, _) = FusionPipeline.annotate(input, selectedSong, client, cover, tracks, FusionPipeline.Resources()) {
            if (!it.successful) {
                if (!allowPartial) skip("注音来源 · ${it.error.orEmpty()}")
                warnings += "未取得注音"
            } else if ((it.matchedPercent ?: 0) < 90) skip("网页匹配度不足 · ${it.matchedPercent}%")
        }
        if (!output.report.canExport) skip("校验失败 · ${output.report.blockers.first().title}")
        for (review in output.report.reviews) {
            when (review.code) {
                "PLAYER_IMPORT_NOT_TESTED" -> continue
                "RUBY_UNRESOLVED", "RUBY_UNTIMED", "RUBY_NEEDS_WORD_TIMING", "TIMELINE_LINE_ONLY", "COLOR_NO_COVER" ->
                    if (allowPartial) warnings += review.title else skip("待复核 · ${review.title}")
                else -> skip("待复核 · ${review.title}")
            }
        }
        if (warnings.isNotEmpty() && output.readings.none { it.resolved } &&
            output.previewLines.none { !it.translation.isNullOrBlank() }) skip("没有可应用的结果")
        val xml = if (japanese && config.studioMode == "fusion")
            StudioWork.compute { tracks.output(output.outputTtml) } else output.outputTtml
        if (xml == raw) skip("歌词无变化")
        Prepared(xml, warnings.takeIf { it.isNotEmpty() }?.joinToString("、", prefix = "部分完成 · "))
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
                            verifyTranslations = false)
                        val hit = FusionCandidates.select(hits, title, artist, tags.album) ?: error("无唯一版本")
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
            val paired = linked && primary != null && primary.id == translatedIds.firstOrNull() &&
                StudioWork.compute { StudioDraft.translationTexts(primary.xml).any(LyricFusion::isTranslation) }
            val other = secondary.await() ?: if (linked && !paired) fetch("Translation", true) else null
            ensureActive()
            StudioWork.compute {
                val plan = StudioAssembly.plan(primary, other, raw, title, artist, allowCredits = true)
                val proposed = StudioSong(title, artist, plan.lines)
                // Do not replace local vocals when an automatic search picked another version.
                val selected = when {
                    song.versionKey == proposed.versionKey -> plan
                    linked && primary != null && StudioDraft.translationTexts(primary.xml).isNotEmpty() ->
                        StudioAssembly.plan(null, primary, raw, title, artist, allowCredits = true)
                    else -> StudioAssembly.plan(null, other, raw, title, artist, allowCredits = true)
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

