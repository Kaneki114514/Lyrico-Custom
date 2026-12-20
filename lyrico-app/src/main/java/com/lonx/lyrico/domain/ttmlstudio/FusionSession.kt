package com.lonx.lyrico.domain.ttmlstudio

import com.lonx.lyrico.data.lyrics.LyricsResult
import com.lonx.lyrico.data.song.search.SearchSource
import com.lonx.lyrico.data.song.search.SongSearchResult
import kotlinx.coroutines.*
import java.util.concurrent.ConcurrentHashMap

/** Per-song cache. A successful original lookup does not prove this version includes a translation. */
internal class FusionSession(sources: List<SearchSource>) {
    private val plugins = sources.associateBy { it.id }
    private val verified = ConcurrentHashMap<Pair<SongSearchResult, Boolean>, LyricsResult>()

    suspend fun load(hit: FusionHit, donor: Boolean, unique: Boolean = false): LyricsResult {
        val song = hit.song
        val key = song to donor
        val source = plugins[song.pluginId] ?: error("来源已停用")
        if (!unique) verified[key]?.let { return it }
        val payload = hit.payload?.takeIf { !donor || FusionCandidates.hasTranslation(it) } ?: withTimeout(18000L) {
            val choices = source.getLyricsCandidates(song).filter { option ->
                val other = option.song
                (song.artist.isBlank() || other.artist.isBlank() || UtaTenFurigana.sameArtist(song.artist, other.artist)) &&
                    (song.title.isBlank() || other.title.isBlank() || songKey(song.title) == songKey(other.title)) &&
                    (!donor || FusionCandidates.hasTranslation(option.lyrics))
            }
            if (unique && choices.size > 1) error("歌词存在多个版本")
            choices.firstOrNull()?.lyrics
        } ?: error(if (donor) "此版本没有译文，请更换版本或来源" else "该版本没有可用歌词")
        currentCoroutineContext().ensureActive()
        if (verified.size >= 16) verified.clear()
        verified[key] = payload
        return payload
    }

    suspend fun prepare(original: FusionHit?, translation: FusionHit?, local: String,
        title: String, artist: String, tracks: StudioTracks): LyricFusion.Plan = withContext(Dispatchers.IO) {
        suspend fun fetch(hit: FusionHit?, donor: Boolean): Result<String>? {
            if (hit == null) return null
            return try {
                Result.success(LyricFusion.render(load(hit, donor), donor, !donor && tracks.roman))
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                Result.failure(e)
            }
        }
        val left = async { fetch(original, false) }
        val right = async { fetch(translation?.takeIf { tracks.translated }, true) }
        val primary = left.await()
        val secondary = right.await()
        val donor = secondary?.getOrNull()
        val base = primary?.getOrNull()?.takeIf { it.isNotBlank() } ?: local
        val notes = listOfNotNull(primary?.exceptionOrNull()?.let { "原文获取失败" },
            secondary?.exceptionOrNull()?.let { "译文获取失败" })
        if (base.isBlank()) {
            require(!donor.isNullOrBlank()) { notes.joinToString(" · ").ifBlank { "可手动输入歌词" } }
            val only = StudioTracks(false, true, true).output(donor)
            return@withContext LyricFusion.prepare(only, null, title, artist).copy(notice = "仅使用译文及其时间轴")
        }
        val input = if (primary?.getOrNull() == null && donor != null && base.trimStart().removePrefix("\uFEFF").trimStart().startsWith("<"))
            StudioDraft.normalizeDonor(StudioTracks(tracks.roman, true, false).output(base)) else base
        try {
            LyricFusion.prepare(input, donor, title, artist).copy(notice = notes.joinToString(" · "))
        } catch (e: Exception) {
            if (donor == null) throw e
            LyricFusion.prepare(base, null, title, artist).copy(notice = "已保留原文 · " + e.message.orEmpty())
        }
    }
}
