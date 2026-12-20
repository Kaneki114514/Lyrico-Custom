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
        currentCoroutineContext().ensureActive()
        if (verified.size >= 16) verified.clear()
        verified[key] = payload
        return payload
    }

    suspend fun prepare(original: FusionHit?, translation: FusionHit?, local: String,
        title: String, artist: String, tracks: StudioTracks, keepCredits: Boolean = true): LyricFusion.Plan = withContext(Dispatchers.IO) {
        suspend fun fetch(hit: FusionHit?, donor: Boolean): Result<String>? {
            if (hit == null) return null
            return try {
                val payload = load(hit, donor && hit.song.pluginId != FusionCandidates.QQ)
                val xml = LyricFusion.render(payload, donor, !donor && tracks.roman)
                Result.success(FusionDocument.clean(xml, hit.song.pluginId))
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                Result.failure(e)
            }
        }
        if (tracks.translated && original != null && translation != null &&
            FusionCandidates.sameVersion(original, translation)) {
            val chosen = if (translation.payload != null && (original.payload == null ||
                FusionCandidates.hasTranslation(translation.payload))) translation else original
            val full = load(chosen, false)
            val pair = try {
                LyricFusion.render(full, true, tracks.roman)
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                val primary = LyricFusion.render(full, false, tracks.roman)
                return@withContext LyricFusion.prepare(FusionDocument.clean(primary, original.song.pluginId),
                    null, title, artist).copy(notice = "译轨无法读取，保留原文 · " + e.message.orEmpty())
            }
            val xml = FusionDocument.clean(pair, original.song.pluginId)
            val hasTranslation = StudioDraft.translationTexts(xml).any(LyricFusion::isTranslation)
            return@withContext LyricFusion.prepare(xml, null, title, artist).copy(
                notice = if (hasTranslation) "已使用同一版本的原文和翻译" else "该版本没有译文，已保留原文")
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
            val combineCredits = keepCredits && primary?.getOrNull() != null && original != null && translation != null &&
                original.song.pluginId == com.lonx.lyrico.plugin.source.APPLE &&
                translation.song.pluginId == FusionCandidates.QQ && donor != null &&
                FusionCandidates.sameSong(translation.song, original.song.title, original.song.artist)
            val merged = if (combineCredits) FusionDocument.withCredits(input, requireNotNull(donor), title, artist) else input
            val usable = donor?.takeIf { StudioDraft.translationTexts(it).any(LyricFusion::isTranslation) }
            val messages = notes.toMutableList()
            if (donor != null && usable == null) messages += "该版本没有译文"
            if (merged != input) messages += "已保留 QQ 音乐片头"
            else if (combineCredits) messages += "未添加片头，未识别到独立署名或前奏时间不足"
            LyricFusion.prepare(merged, usable, title, artist).copy(notice = messages.joinToString(" · "))
        } catch (e: Exception) {
            if (donor == null) throw e
            LyricFusion.prepare(base, null, title, artist).copy(notice = "已保留原文 · " + e.message.orEmpty())
        }
    }
}
