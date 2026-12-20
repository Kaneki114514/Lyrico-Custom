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
        verified[key] = payload
        return payload
    }

    suspend fun prepare(original: FusionHit?, translation: FusionHit?, local: String,
        title: String, artist: String, tracks: StudioTracks): LyricFusion.Plan = withContext(Dispatchers.IO) {
        val donor = translation?.takeIf { tracks.translated }?.let { LyricFusion.render(load(it, true), true) }
        val base = original?.let { LyricFusion.render(load(it, false), false, tracks.roman) } ?: local
        require(base.isNotBlank()) { "请指定带时间轴的原文" }
        val input = if (original == null && donor != null && base.trimStart().removePrefix("\uFEFF").trimStart().startsWith("<"))
            StudioDraft.normalizeDonor(StudioTracks(tracks.roman, true, false).output(base)) else base
        LyricFusion.prepare(input, donor, title, artist)
    }
}
