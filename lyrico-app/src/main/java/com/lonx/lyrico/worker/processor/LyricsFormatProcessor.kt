package com.lonx.lyrico.worker.processor

import com.lonx.audiotag.model.AudioTagData
import com.lonx.lyrico.data.db.entity.BatchTaskEntity
import com.lonx.lyrico.data.db.entity.BatchTaskItemEntity
import com.lonx.lyrico.data.lyrics.LyricsFormatConfig
import com.lonx.lyrico.data.song.library.SongLibraryRepository
import com.lonx.lyrico.data.song.tag.AudioTagReadOptions
import com.lonx.lyrico.data.song.tag.AudioTagRepository
import com.lonx.lyrico.domain.lyrics.LyricsProcessingResult
import com.lonx.lyrico.domain.lyrics.LyricsProcessor
import com.lonx.lyrico.domain.song.usecase.SaveAudioTagsResult
import com.lonx.lyrico.domain.song.usecase.SaveAudioTagsUseCase
import kotlinx.serialization.json.Json
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

class LyricsFormatProcessor(
    private val songLibraryRepository: SongLibraryRepository,
    private val saveAudioTagsUseCase: SaveAudioTagsUseCase,
    private val audioTagRepository: AudioTagRepository,
    context: android.content.Context? = null,
    sources: com.lonx.lyrico.plugin.source.SearchSourceProvider? = null,
    client: okhttp3.OkHttpClient? = null,
) : BatchTaskProcessor {

    private val external = context?.let { ExternalStudio(it) }
    private val studioService = if (context != null && sources != null && client != null)
        BatchStudio(context, sources, client) else null

    override suspend fun process(
        task: BatchTaskEntity,
        item: BatchTaskItemEntity,
        onProgress: suspend (Float) -> Unit
    ): BatchTaskProcessResult {
        val config = task.configJson?.let {
            Json.decodeFromString<LyricsFormatConfig>(it)
        } ?: throw BatchTaskSkippedException("No config")

        val song = songLibraryRepository.getSongByUri(item.songUri)
            ?: throw BatchTaskSkippedException("Song not found")

        val tags = audioTagRepository.read(song.uri, AudioTagReadOptions(strict = true, readPictures = config.studioMode != "off"))
        if (config.studioMode == "external") {
            val io = requireNotNull(external)
            val studio = requireNotNull(studioService)
            val input = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                io.load(song.uri, song.fileName, tags.lyrics)
            }
            val checkpoint = studio.checkpoint(item, tags.copy(lyrics = input.raw), config)
            val output = studio.prepare(tags, input.raw.removePrefix("\uFEFF"), config, checkpoint)
            io.save(item, input, output.xml)
            checkpoint.clear()
            return BatchTaskProcessResult()
        }
        val lyrics = tags.lyrics
        if (lyrics.isNullOrBlank()) {
            throw BatchTaskSkippedException("缺少主歌词 · 未判定为纯音乐")
        }

        if (config.studioMode in setOf("quick", "fusion")) {
            val studio = requireNotNull(studioService)
            if (tags.customFields.any { com.lonx.lyrico.data.song.tag.isExtraLyric(it.key) && it.value.isNotBlank() })
                throw BatchTaskSkippedException("其他内嵌歌词 · 请在歌词栏核对")
            studio.checkEmbedded(song.uri, lyrics)
            val checkpoint = studio.checkpoint(item, tags, config)
            val prepared = studio.prepare(tags, lyrics, config, checkpoint)
            val output = prepared.xml
            currentCoroutineContext().ensureActive()
            studio.backup(item, lyrics)
            val before = audioTagRepository.read(song.uri, AudioTagReadOptions(strict = true, readPictures = false))
            if (before.lyrics != lyrics || before.title != tags.title || before.artist != tags.artist) {
                throw BatchTaskSkippedException("处理期间歌曲已变化")
            }
            currentCoroutineContext().ensureActive()
            val write = saveAudioTagsUseCase.patch(item.songUri, AudioTagData(lyrics = output))
            check(write is SaveAudioTagsResult.Success) { "写入失败" }
            val checkBack = audioTagRepository.read(song.uri, AudioTagReadOptions(strict = true, readPictures = false))
            check(checkBack.lyrics == output) { "回读不一致，已保留原歌词备份" }
            checkpoint.clear()
            return BatchTaskProcessResult(resultJson = prepared.notice)
        }

        val columnEdit = if (config.legacyColumnEdits.isEmpty()) null else {
            config.legacyColumnEdits[item.songUri]
                ?: throw BatchTaskSkippedException("No column mapping for this song")
        }
        val convertedLyrics = when (val processed = LyricsProcessor.process(
            raw = lyrics,
            options = config.processingOptions(),
            requireWordLevelTiming = true,
            columnEdit = columnEdit
        )) {
            is LyricsProcessingResult.Changed -> processed.text
            LyricsProcessingResult.Unchanged -> throw BatchTaskSkippedException("Converted lyrics are unchanged")
            LyricsProcessingResult.Empty -> throw BatchTaskSkippedException("Converted lyrics are empty")
            is LyricsProcessingResult.Unsupported -> throw BatchTaskSkippedException(
                if (processed.reason == LyricsProcessingResult.Reason.SOURCE_CHANGED) {
                    "Lyrics changed since the task was created"
                } else "Cannot process lyrics: ${processed.reason}"
            )
        }

        val result = saveAudioTagsUseCase.patch(
            item.songUri,
            AudioTagData(lyrics = convertedLyrics)
        )

        if (result !is SaveAudioTagsResult.Success) {
            throw Exception("Write failed")
        }

        return BatchTaskProcessResult()
    }
}
