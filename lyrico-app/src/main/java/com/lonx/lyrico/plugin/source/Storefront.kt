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

internal suspend fun SearchSource.findVersions(keyword: String, title: String, artist: String,
    region: String? = null, page: Int = 1): List<SongSearchResult> {
    if (id != APPLE) return searchSongs(keyword, page = page)
    val regions = storefronts()
    if (regions.isEmpty()) return searchSongs(keyword, page = page)
    val japanese = keyword.any { it in 'ぁ'..'ヿ' }
    val sequence = if (region in regions) listOf(region) else
        (listOf("jp".takeIf { japanese && it in regions }, null) + regions.take(3)).distinct()
    fun key(value: String) = java.text.Normalizer.normalize(value, java.text.Normalizer.Form.NFKC)
        .lowercase().filter(Char::isLetterOrDigit)
    val name = key(title)
    val singer = key(artist)
    val hits = linkedMapOf<String, SongSearchResult>()
    var failure: Exception? = null
    for (code in sequence) {
        currentCoroutineContext().ensureActive()
        val results = try {
            withTimeoutOrNull(if (code == "jp") 9000L else 4500L) {
                if (code == null) searchSongs(keyword, page = page)
                else withContext(Storefront(code)) { searchSongs(keyword, page = page) }
            } ?: emptyList()
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            failure = e
            continue
        }
        for (song in results) {
            val result = if (code == null) song else song.copy(internal = song.internal + (REGION_KEY to code))
            hits.putIfAbsent(song.id.ifBlank { "${song.title}/${song.artist}/${song.album}" }, result)
        }
        if (results.any { (name.isBlank() || key(it.title) == name) &&
                (singer.isBlank() || key(it.artist) == singer) }) break
    }
    if (hits.isEmpty()) failure?.let { throw it }
    return hits.values.sortedByDescending { (if (key(it.title) == name) 2 else 0) +
        (if (key(it.artist) == singer) 1 else 0) }
}
