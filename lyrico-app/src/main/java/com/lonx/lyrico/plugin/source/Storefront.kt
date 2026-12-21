package com.lonx.lyrico.plugin.source

import com.lonx.lyrico.data.song.search.SearchSource
import com.lonx.lyrico.data.song.search.SongSearchResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

// Storefront overrides belong to one coroutine. Never mutate shared plugin settings.
internal class Storefront(val code: String) : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<Storefront>
}

internal const val APPLE = "com.applemusic.source"
internal const val REGION_KEY = "_lyrico_storefront"

internal fun SearchSource.storefronts(): List<String> {
    if (id != APPLE) return emptyList()
    val allowed = configFields.firstOrNull { it.key == "region" }?.options?.map { it.value }.orEmpty()
    return listOf("jp", "cn", "us", "tw", "hk", "kr", "tr").filter { it in allowed }
}

internal fun preferJapan(keyword: String, region: String?): Boolean =
    region == "jp" || region == null && (hasKana(keyword) ||
        keyword.any { it in '一'..'鿿' } && keyword.none { it in '가'..'힣' })

private fun hasKana(value: String) = value.any { it in 'ぁ'..'ヿ' || it in 'ｦ'..'ﾝ' }

private fun canonical(value: String) = java.text.Normalizer.normalize(value, java.text.Normalizer.Form.NFKC)
    .lowercase().filter(Char::isLetterOrDigit)

private fun normalized(value: String) = java.text.Normalizer.normalize(value, java.text.Normalizer.Form.NFKC)
    .trim().replace(Regex("""[\s\p{Z}]+"""), " ")

internal suspend fun SearchSource.findVersions(keyword: String, title: String, artist: String,
    region: String? = null, page: Int = 1): List<SongSearchResult> {
    if (id != APPLE) return searchSongs(keyword, page = page)
    val regions = storefronts()
    val japanese = preferJapan(keyword, region)
    if (regions.isEmpty() && !japanese) return searchSongs(keyword, page = page)
    val name = canonical(title)
    val singer = canonical(artist)
    val hits = linkedMapOf<String, SongSearchResult>()
    fun score(song: SongSearchResult) =
        (if (name.isEmpty() || canonical(song.title) == name) 2 else 0) +
        (if (singer.isEmpty() || canonical(song.artist) == singer) 1 else 0)
    fun matched() = hits.values.any { score(it) == 3 }
    fun add(song: SongSearchResult, code: String?) {
        val result = if (code == null) song else song.copy(internal = song.internal + (REGION_KEY to code))
        val key = song.id.ifBlank { "${song.title}/${song.artist}/${song.album}" }
        val old = hits[key]
        if (old == null || score(result) > score(old)) hits[key] = result
    }
    var failure: Exception? = null
    suspend fun request(code: String?, term: String, timeout: Long) {
        currentCoroutineContext().ensureActive()
        try {
            val found = withTimeoutOrNull(timeout) {
                if (code == null) searchSongs(term, page = page)
                else withContext(Storefront(code)) { searchSongs(term, page = page) }
            }
            if (found == null) failure = IllegalStateException("搜索超时")
            else found.forEach { add(it, code) }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            failure = e
        }
    }
    if (japanese) {
        // Title-only retry helps when an artist has different Japanese and Latin names.
        val query = normalized(keyword)
        val songName = normalized(title)
        // Han-only text can be Chinese. Keep the configured catalog first in that case.
        val configuredFirst = region == null && !hasKana(query)
        if (configuredFirst) request(null, query, 3200L)
        if (!matched()) request("jp", query, 5500L)
        if (page == 1 && !matched() && songName.isNotEmpty() && songName != query)
            request("jp", songName, 3500L)
        if (page == 1 && !matched()) {
            val term = if (hits.isEmpty() && songName.isNotBlank()) songName else query
            try {
                JapanCatalog.search(term, name = this.name).forEach { add(it, "jp") }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                failure = e
            }
        }
        if (region == null && !matched()) {
            if (!configuredFirst) request(null, query, 3200L)
            if (!matched() && "us" in regions) request("us", query, 3000L)
        }
    } else {
        val sequence = if (region in regions) listOf(region) else listOf(null) + regions.take(3)
        for (code in sequence) {
            request(code, keyword, 4200L)
            if (matched()) break
        }
    }
    if (hits.isEmpty()) failure?.let { throw it }
    return hits.values.sortedByDescending { score(it) }
}

// The public Japan iTunes search endpoint supplies catalog metadata only.
// A selected ID always goes back to the installed Apple plugin for lyrics.
private object JapanCatalog {
    private val client by lazy {
        val base = runCatching { org.koin.core.context.GlobalContext.get().get<okhttp3.OkHttpClient>() }
            .getOrElse { okhttp3.OkHttpClient() }
        base.newBuilder().callTimeout(4, java.util.concurrent.TimeUnit.SECONDS).build()
    }
    suspend fun search(term: String, name: String): List<SongSearchResult> =
        withContext(kotlinx.coroutines.Dispatchers.IO) {
            val url = okhttp3.HttpUrl.Builder().scheme("https").host("itunes.apple.com")
                .addPathSegment("search").addQueryParameter("country", "JP")
                .addQueryParameter("lang", "ja_jp").addQueryParameter("media", "music")
                .addQueryParameter("entity", "song").addQueryParameter("limit", "40")
                .addQueryParameter("term", term).build()
            client.newCall(okhttp3.Request.Builder().url(url).build()).execute().use { response ->
                if (!response.isSuccessful) return@use emptyList<SongSearchResult>()
                val rows = org.json.JSONObject(response.body?.string().orEmpty()).getJSONArray("results")
                (0 until rows.length()).mapNotNull { i ->
                    val item = rows.optJSONObject(i) ?: return@mapNotNull null
                    val id = item.optLong("trackId", 0)
                    val title = item.optString("trackName").trim()
                    if (id <= 0 || title.isEmpty()) return@mapNotNull null
                    SongSearchResult(id = id.toString(), pluginId = APPLE, pluginName = name,
                        title = title, artist = item.optString("artistName"), album = item.optString("collectionName"),
                        duration = item.optLong("trackTimeMillis", 0), date = item.optString("releaseDate").take(10),
                        trackNumber = item.optString("trackNumber"), picUrl = item.optString("artworkUrl100"),
                        fields = mapOf("genre" to item.optString("primaryGenreName"), "disc_number" to item.optString("discNumber")),
                        internal = mapOf("apple_id" to id.toString(), REGION_KEY to "jp"))
                }
            }
        }
}
