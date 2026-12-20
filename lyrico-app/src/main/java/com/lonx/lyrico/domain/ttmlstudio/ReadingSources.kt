package com.lonx.lyrico.domain.ttmlstudio

import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import java.text.Normalizer
import org.jsoup.Jsoup
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Only title/artist go to fallback sites. Never accept a page without local lyric agreement. */
internal object ReadingSources {
    fun lookup(title: String, artist: String, client: OkHttpClient, lines: List<String>, metadataLines: List<String> = emptyList()): UtaTenLookup {
        val primary = UtaTenFurigana.lookup(title, artist, client, lines, metadataLines)
        if (primary.successful) return primary
        return alternate(title, artist, client, lines) ?: primary
    }

    private fun slug(text: String) = Normalizer.normalize(text, Normalizer.Form.NFKC)
        .lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')

    internal fun links(html: String, base: String, title: String): List<String> {
        val needle = songKey(title)
        if (needle.isBlank()) return emptyList()
        return Jsoup.parse(html, base).select("a[href]").mapNotNull { link ->
            val url = link.absUrl("href").substringBefore('?').substringBefore('#')
            if (!url.matches(Regex("""https://(?:www\.)?marumaru-x\.com/(?:en/|ja/)?japanese-song/play-[a-zA-Z0-9-]+"""))) return@mapNotNull null
            val label = listOf(link.text(), link.attr("title"), link.select("img").attr("alt"),
                link.parent()?.takeIf { it.select("a[href]").size == 1 }?.ownText().orEmpty().take(180)).joinToString(" ")
            url.takeIf { songKey(label).contains(needle) }
        }.distinct().take(3)
    }

    /** Only automatic adoption requires verifiable identity metadata on a secondary page.
     * A URL slug or singer-search result alone is not proof of the recording's artist. */
    internal fun matchesRecording(html: String, title: String, artist: String): Boolean {
        fun string(node: JsonElement?): String = (node as? JsonPrimitive)?.content.orEmpty()
        fun objects(node: JsonElement?): List<JsonObject> = when (node) {
            is JsonObject -> listOf(node) + objects(node["@graph"])
            is JsonArray -> node.flatMap { objects(it) }
            else -> emptyList()
        }
        val doc = Jsoup.parse(html)
        for (script in doc.select("script[type=application/ld+json]")) {
            val parsed = runCatching { Json.parseToJsonElement(script.data()) }.getOrNull()
            for (record in objects(parsed)) {
                val type = record["@type"]
                val types = if (type is JsonArray) type.map { string(it) } else listOf(string(type))
                if (types.none { it.substringAfterLast('/') == "MusicRecording" }) continue
                val performers = objects(record["byArtist"]).map { string(it["name"]) }
                if (performers.size == 1 && UtaTenFurigana.sameArtist(artist, performers.single()) &&
                    UtaTenFurigana.sameTitle(title, string(record["name"]))) return true
            }
        }
        return false
    }

    fun alternate(title: String, artist: String, client: OkHttpClient, lines: List<String>): UtaTenLookup? {
        if (title.isBlank() || artist.isBlank() || lines.none(JapaneseScript::hasRubyBase)) return null
        val start = System.nanoTime()
        fun expired() = System.nanoTime() - start > 12_000_000_000L
        val reader = client.newBuilder().callTimeout(4, TimeUnit.SECONDS).followRedirects(false).build()
        val pairs = UtaTenFurigana.searchQueries(title, artist)
        val titles = pairs.map { it.first }.filter(String::isNotBlank).distinct().take(2)
        val singers = pairs.map { it.second }.filter(String::isNotBlank).distinct().take(2)
        val urls = linkedSetOf<String>()
        for (singer in singers) for (name in titles) {
            if (singer.all { it.code < 128 } && name.all { it.code < 128 } &&
                slug(singer).isNotBlank() && slug(name).isNotBlank()) {
                urls.add("https://utaloid.com/lyrics/${slug(singer)}/${slug(name)}")
            }
        }
        var best: UtaTenLookup? = null
        fun tryPage(url: String): Boolean {
            if (expired()) return false
            val source = if (url.startsWith("https://utaloid.com/")) "歌ロイド" else "marumaru"
            val entries = runCatching {
                val html = UtaTenFurigana.fetchHtml(reader, url)
                if (!matchesRecording(html, title, artist)) emptyList()
                else UtaTenFurigana.secondaryEntries(html, source)
            }.getOrNull() ?: return false
            if (entries.isEmpty()) return false
            val hit = UtaTenFurigana.verify(UtaTenLookup(entries, url, url), lines)
            if ((hit.matchedPercent ?: 0) >= 80 && (hit.matchedPercent ?: 0) > (best?.matchedPercent ?: 0)) best = hit
            return (hit.matchedPercent ?: 0) >= 95
        }
        for (url in urls.take(2)) if (tryPage(url)) return best
        for (singer in singers) {
            if (expired()) break
            val index = HttpUrl.Builder().scheme("https").host("www.marumaru-x.com")
                .addPathSegments("japanese-song/search-singer").addPathSegment(singer).build().toString()
            val page = runCatching { UtaTenFurigana.fetchHtml(reader, index) }.getOrNull() ?: continue
            for (url in titles.flatMap { links(page, index, it) }.distinct().take(3)) {
                if (urls.add(url) && tryPage(url)) return best
            }
        }
        return best
    }
}
