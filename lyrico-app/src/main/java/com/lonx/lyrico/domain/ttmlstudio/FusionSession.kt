package com.lonx.lyrico.domain.ttmlstudio

import com.lonx.lyrico.data.lyrics.LyricsResult
import com.lonx.lyrico.data.song.search.SearchSource
import com.lonx.lyrico.data.song.search.SongSearchResult
import kotlinx.coroutines.*
import com.lonx.lyrico.data.lyrics.LyricsCandidateResult
import com.lonx.lyrico.domain.ttmlstudio.StudioAssembly.Track

/** Per-song cache. A successful original lookup does not prove this version includes a translation. */
internal class NoLyrics : IllegalStateException("该版本无歌词")

internal class FusionSession(sources: List<SearchSource>) {
    private val plugins = sources.associateBy { it.id }
    private val candidates = StudioCache<SongSearchResult, List<LyricsCandidateResult>>(16)

    suspend fun load(hit: FusionHit, donor: Boolean, unique: Boolean = false): LyricsResult {
        val song = hit.song
        val source = plugins[song.pluginId] ?: error("来源已停用")
        val supplied = hit.payload
        if (supplied != null && (!donor || StudioWork.compute { FusionCandidates.hasTranslation(supplied) }))
            return supplied
        val raw = candidates.get(song, { it.isNotEmpty() || song.pluginId == com.lonx.lyrico.plugin.source.APPLE }) {
            StudioWork.request {
                withTimeout(18000L) { source.getLyricsCandidates(song).toList() }
            }
        }
        if (raw.isEmpty() && song.pluginId == com.lonx.lyrico.plugin.source.APPLE) throw NoLyrics()
        // Cache full source responses. Track policy and uniqueness are per caller.
        return StudioWork.compute {
            val choices = raw.filter { option ->
                val other = option.song
                // A JP catalog ID can come back with localized Latin metadata.
                if ((song.pluginId == com.lonx.lyrico.plugin.source.APPLE || song.pluginId == FusionCandidates.QQ) && song.id.isNotBlank() &&
                    other.id.isNotBlank()) return@filter (other.id == song.id || other.id.startsWith("${song.id}:lyrics:")) &&
                    (!donor || FusionCandidates.hasTranslation(option.lyrics))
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
            if ((song.pluginId == FusionCandidates.QQ || matching.isNotEmpty()) && options.size > 1)
                (options.firstOrNull { FusionCandidates.hasTranslation(it.lyrics) } ?: options.firstOrNull())?.lyrics
            else options.firstOrNull()?.lyrics
        } ?: error(if (donor) "此版本没有译文，请更换版本或来源" else "该版本没有可用歌词")
    }

    /** Search only. Raw plugin responses are shared with load(); changing the
     * visible side does not issue another request or align a song with itself. */
    internal class Version(
        val song: SongSearchResult?,
        val original: LyricFusion.Plan,
        val full: LyricFusion.Plan,
    ) {
        val translated = full.lines.any { LyricFusion.isTranslation(it.translation.orEmpty()) }
        val translation by lazy {
            require(translated) { "这个版本没有译文" }
            val xml = StudioTracks(false, true, true).translatedRowsOnly(full.xml)
            val rows = StudioDraft.displayLines(xml)
            require(rows.isNotEmpty()) { "没有可用的译文" }
            full.copy(xml = xml, lines = rows, notice = "")
        }
    }

    private data class VersionKey(val hit: FusionHit?, val local: String, val roman: Boolean,
                                  val title: String, val artist: String)
    private val versions = StudioCache<VersionKey, Version>(6)

    suspend fun version(hit: FusionHit?, local: String, title: String, artist: String, roman: Boolean): Version {
        val key = VersionKey(hit, if (hit == null) local else "", roman, title, artist)
        return versions.get(key, { true }) {
            val payload = hit?.let { load(it, donor = false) }
            StudioWork.compute {
                val plan = if (payload == null || hit == null) {
                    require(local.isNotBlank()) { "没有本地歌词" }
                    val input = if (local.trimStart().removePrefix("\uFEFF").trimStart().startsWith("<"))
                        StudioDraft.normalizeDonor(StudioTracks(roman, true, false).output(local)) else local
                    LyricFusion.prepare(input, null, title, artist)
                } else {
                    fun render(bilingual: Boolean) = LyricFusion.prepare(
                        StudioAssembly.render(hit.song.pluginId, payload, bilingual, roman).xml, null, title, artist)
                    try {
                        render(true)
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                        render(false).copy(notice = "该版本的译文无法读取")
                    }
                }
                val primary = if (plan.lines.none { !it.translation.isNullOrBlank() } &&
                    !plan.xml.contains("translation", ignoreCase = true)) plan else plan.copy(
                    xml = StudioTracks(roman, false, false).output(plan.xml),
                    lines = plan.lines.map { it.copy(translation = null) })
                Version(hit?.song, primary, plan)
            }
        }
    }

    private data class PairKey(val left: Version, val right: Version, val credits: Boolean)
    private val pairs = StudioCache<PairKey, LyricFusion.Plan>(4)

    suspend fun combine(left: Version, right: Version, title: String, artist: String, keepCredits: Boolean): LyricFusion.Plan =
        pairs.get(PairKey(left, right, keepCredits), { true }) {
            StudioWork.compute {
                val original = left.song
                val donor = requireNotNull(right.song)
                // Both versions were explicitly selected. Artist aliases and localized
                // titles must not silently override the user's credit switch.
                val credits = keepCredits && donor.pluginId == FusionCandidates.QQ
                // Local translations are user edits. Let the aligner surface conflicts.
                val base = if (original == null) left.full.xml else left.original.xml
                StudioAssembly.plan(Track(original?.pluginId.orEmpty(), base),
                    Track(donor.pluginId, right.full.xml), base, title, artist, credits)
            }
        }
}
