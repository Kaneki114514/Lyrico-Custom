package com.lonx.lyrico.domain.ttmlstudio

import com.lonx.lyrico.data.lyrics.LyricsResult
import com.lonx.lyrico.data.song.search.SearchSource
import com.lonx.lyrico.data.song.search.SongSearchResult
import kotlinx.coroutines.*
import com.lonx.lyrico.data.lyrics.LyricsCandidateResult
import com.lonx.lyrico.domain.ttmlstudio.StudioAssembly.Track

/** Per-song cache. A successful original lookup does not prove this version includes a translation. */
internal class FusionSession(sources: List<SearchSource>) {
    private fun artistAliases(value: String): Set<String> {
        val parts = value.split(Regex("""(?i)\s+from\s+|[（(）)]"""))
        return (listOf(value) + parts.take(1) + Regex("""[（(]([^）)]+)[）)]""").findAll(value)
            .map { it.groupValues[1] }.toList()).map(::songKey).filter { it.isNotBlank() }.toSet()
    }
    private val plugins = sources.associateBy { it.id }
    private val candidates = StudioCache<SongSearchResult, List<LyricsCandidateResult>>(16)

    suspend fun load(hit: FusionHit, donor: Boolean, unique: Boolean = false): LyricsResult {
        val song = hit.song
        val source = plugins[song.pluginId] ?: error("来源已停用")
        val supplied = hit.payload
        if (supplied != null && (!donor || StudioWork.compute { FusionCandidates.hasTranslation(supplied) }))
            return supplied
        val raw = candidates.get(song, { it.isNotEmpty() }) {
            StudioWork.request {
                withTimeout(18000L) { source.getLyricsCandidates(song).toList() }
            }
        }
        // Cache full source responses. Track policy and uniqueness are per caller.
        return StudioWork.compute {
            val choices = raw.filter { option ->
                val other = option.song
                (song.artist.isBlank() || other.artist.isBlank() || UtaTenFurigana.sameArtist(song.artist, other.artist)) &&
                    (song.title.isBlank() || other.title.isBlank() || songKey(song.title) == songKey(other.title)) &&
                    (!donor || FusionCandidates.hasTranslation(option.lyrics))
            }
            val matching = choices.filter { song.id.isNotBlank() && it.song.id == song.id }
            val options = matching.ifEmpty {
                if (song.pluginId == FusionCandidates.QQ && song.id.isNotBlank())
                    choices.filter { it.song.id.isBlank() } else choices
            }
            if (unique && options.size > 1) error("歌词存在多个版本")
            if (song.pluginId == FusionCandidates.QQ && options.size > 1)
                (options.firstOrNull { FusionCandidates.hasTranslation(it.lyrics) } ?: options.firstOrNull())?.lyrics
            else options.firstOrNull()?.lyrics
        } ?: error(if (donor) "此版本没有译文，请更换版本或来源" else "该版本没有可用歌词")
    }

    suspend fun prepare(original: FusionHit?, translation: FusionHit?, local: String,
        title: String, artist: String, tracks: StudioTracks, keepCredits: Boolean = true): LyricFusion.Plan = withContext(Dispatchers.IO) {
        suspend fun fetch(hit: FusionHit?, donor: Boolean): Result<Track>? {
            if (hit == null) return null
            return try {
                val payload = load(hit, donor && hit.song.pluginId != FusionCandidates.QQ)
                Result.success(StudioWork.compute {
                    StudioAssembly.render(hit.song.pluginId, payload, donor, !donor && tracks.roman)
                })
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                Result.failure(e)
            }
        }
        if (tracks.translated && original != null && translation != null &&
            FusionCandidates.sameVersion(original, translation)) {
            val chosen = if (translation.payload != null && (original.payload == null ||
                StudioWork.compute { FusionCandidates.hasTranslation(translation.payload) })) translation else original
            val full = load(chosen, false)
            return@withContext StudioWork.compute {
                val pair = try {
                    StudioAssembly.render(original.song.pluginId, full, true, tracks.roman)
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    val primary = StudioAssembly.render(original.song.pluginId, full, false, tracks.roman)
                    return@compute LyricFusion.prepare(primary.xml, null, title, artist)
                        .copy(notice = "译轨无法读取，保留原文 · " + e.message.orEmpty())
                }
                val hasTranslation = StudioDraft.translationTexts(pair.xml).any(LyricFusion::isTranslation)
                LyricFusion.prepare(pair.xml, null, title, artist).copy(
                    notice = if (hasTranslation) "已使用同一版本的原文和翻译" else "该版本没有译文，已保留原文")
            }
        }
        val left = async { fetch(original, false) }
        val right = async { fetch(translation?.takeIf { tracks.translated }, true) }
        val primary = left.await()
        val secondary = right.await()
        StudioWork.compute {
            val track = primary?.getOrNull()
            val donor = secondary?.getOrNull()
            val base = track?.xml?.takeIf { it.isNotBlank() } ?: local
            val notes = listOfNotNull(primary?.exceptionOrNull()?.let { "原文获取失败" },
                secondary?.exceptionOrNull()?.let { "译文获取失败" })
            if (base.isBlank()) {
                val xml = donor?.xml
                require(!xml.isNullOrBlank()) { notes.joinToString(" · ").ifBlank { "可手动输入歌词" } }
                val only = StudioTracks(false, true, true).output(xml)
                return@compute LyricFusion.prepare(only, null, title, artist).copy(notice = "仅使用译文及其时间轴")
            }
            val input = if (track == null && donor != null && base.trimStart().removePrefix("\uFEFF").trimStart().startsWith("<"))
                StudioDraft.normalizeDonor(StudioTracks(tracks.roman, true, false).output(base)) else base
            try {
                val credits = keepCredits && original != null && translation != null &&
                    (FusionCandidates.sameSong(translation.song, original.song.title, original.song.artist) ||
                        (songKey(original.song.title).isNotEmpty() &&
                        songKey(original.song.title) == songKey(translation.song.title) &&
                        (artistAliases(original.song.artist) intersect artistAliases(translation.song.artist)).isNotEmpty()))
                StudioAssembly.plan(track, donor, input, title, artist, credits, notes)
            } catch (e: Exception) {
                if (donor == null || e is CancellationException) throw e
                LyricFusion.prepare(base, null, title, artist).copy(notice = "已保留原文 · " + e.message.orEmpty())
            }
        }
    }
}
