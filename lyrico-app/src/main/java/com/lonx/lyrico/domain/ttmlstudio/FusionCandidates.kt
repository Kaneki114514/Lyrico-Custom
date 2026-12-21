package com.lonx.lyrico.domain.ttmlstudio

import com.lonx.lyrico.data.lyrics.LyricsResult
import com.lonx.lyrico.data.song.search.SearchSource
import com.lonx.lyrico.data.song.search.SongSearchResult
import com.lonx.lyrico.plugin.source.findVersions
import kotlinx.coroutines.*
import java.text.Normalizer

internal data class FusionHit(val song: SongSearchResult, val payload: LyricsResult? = null)

/** Stateless query planner. Keep explicit edits, retry title-only and shorter forms, never
 * automatically adopt a fuzzy match. Plugin selection remains the user's choice. */
internal object FusionCandidates {
    const val QQ = "com.qqmusic.source"

    fun sameVersion(a: FusionHit, b: FusionHit): Boolean {
        val x = a.song
        val y = b.song
        if (x.pluginId != y.pluginId) return false
        if (x.id.isBlank() || y.id.isBlank()) return a === b || a == b
        return x.id == y.id && x.internal[com.lonx.lyrico.plugin.source.REGION_KEY] == y.internal[com.lonx.lyrico.plugin.source.REGION_KEY] &&
            (x.duration <= 0 || y.duration <= 0 || kotlin.math.abs(x.duration - y.duration) <= 1500)
    }

    fun queries(keyword: String, title: String, artist: String): List<String> {
        val q = keyword.trim()
        val name = title.trim()
        val singer = artist.trim()
        if (q.isBlank()) return emptyList()
        if (name.isBlank()) return listOf(q)
        if (q != name && q != "$name $singer".trim()) return listOf(q)
        val plain = Normalizer.normalize(name, Normalizer.Form.NFKC)
            .replace(Regex("""\s*[（(][^()（）]*[）)]\s*$"""), "").trim()
        return listOf(q, name, "$name $singer", plain, plain.take(8), "$singer ${plain.take(6)}")
            .map(String::trim).filter(String::isNotBlank).distinct()
    }

    fun sameSong(song: SongSearchResult, title: String, artist: String) =
        title.isNotBlank() && artist.isNotBlank() &&
            UtaTenFurigana.sameArtist(artist, song.artist) &&
            songKey(title).isNotEmpty() && songKey(title) == songKey(song.title)

    fun select(hits: List<FusionHit>, title: String, artist: String, album: String? = null): FusionHit? {
        val matching = hits.filter { sameSong(it.song, title, artist) }
        return matching.singleOrNull() ?: matching.singleOrNull {
            !album.isNullOrBlank() && it.song.album.trim() == album.trim()
        }
    }

    suspend fun search(source: SearchSource, keyword: String, title: String, artist: String,
        region: String?, page: Int, bySong: Boolean, translation: Boolean, verifyTranslations: Boolean = false): List<FusionHit> {
        // Search QQ exactly as for originals. Fetch full lyrics only after version selection.
        val probe = translation && source.id != QQ
        val variants = if (page == 1) queries(keyword, title, artist) else listOf(keyword)
        val apple = source.id == com.lonx.lyrico.plugin.source.APPLE
        val jp = apple && com.lonx.lyrico.plugin.source.preferJapan(keyword, region)
        // findVersions owns Japanese variants. Never wrap a multi-region request
        // in the shorter per-variant timeout and lose already completed hits.
        val requests = if (jp) listOf(keyword) else variants
        val found = linkedMapOf<List<String>, FusionHit>()
        var failed: Exception? = null
        val checked = mutableSetOf<SongSearchResult>()
        val session = FusionSession(listOf(source))
        val began = System.nanoTime()
        for (query in requests) {
            currentCoroutineContext().ensureActive()
            val left = 23500L - (System.nanoTime() - began) / 1000000L
            if (left < 500L) break
            val hits = try {
                withTimeoutOrNull(minOf(left, if (jp) 23000L else if (apple && region == null) 18000L else if (variants.size > 1) 6000L else 25000L)) {
                    StudioWork.request {
                        if (bySong || apple) source.findVersions(query, title, artist, region, page).map { FusionHit(it) }
                        else {
                            val combined = "$title $artist".trim()
                            val seed = SongSearchResult("", source.id, source.name,
                                if (query == combined && title.isNotBlank()) title else query,
                                if (query == title && query != combined) "" else artist)
                            source.getLyricsCandidates(seed, page = page).map { FusionHit(it.song, it.lyrics) }
                        }
                    }
                } ?: run { failed = IllegalStateException("搜索超时"); emptyList() }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                failed = e
                continue
            }
            for (hit in hits.sortedByDescending { sameSong(it.song, title, artist) }) {
                val song = hit.song
                if (probe && hit.payload != null && !StudioWork.compute { hasTranslation(hit.payload) }) continue
                val exact = sameSong(song, title, artist)
                val candidate = if (verifyTranslations && probe && exact && hit.payload == null) {
                    if (song in checked || checked.size >= 4) continue
                    checked += song
                    val payload = try {
                        withTimeoutOrNull(4000L) { session.load(hit, donor = true) }
                            ?: run { failed = IllegalStateException("译文请求超时"); null }
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                        if (e !is IllegalStateException) failed = e
                        null
                    } ?: continue
                    hit.copy(payload = payload)
                } else hit
                found.putIfAbsent(listOf(song.id, song.title, song.artist, song.album, song.duration.toString()), candidate)
            }
            if (found.values.any { sameSong(it.song, title, artist) } ||
                (title.isBlank() || artist.isBlank()) && found.isNotEmpty()) break
        }
        if (found.isEmpty()) failed?.let { throw it }
        return found.values.sortedByDescending { sameSong(it.song, title, artist) }
    }

    fun hasTranslation(payload: LyricsResult): Boolean {
        if (payload.rawTtml.isNotBlank()) return runCatching {
            StudioDraft.translationTexts(LyricFusion.render(payload, true)).any(LyricFusion::isTranslation)
        }.getOrDefault(false)
        if (LyricFusion.translationRows(payload).any { row ->
                LyricFusion.isTranslation(row.words.joinToString("") { it.text })
            }) return true
        return runCatching { StudioDraft.translationTexts(LyricFusion.render(payload, true)).any(LyricFusion::isTranslation) }
            .getOrDefault(false)
    }
}

