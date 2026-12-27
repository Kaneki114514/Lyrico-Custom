package com.lonx.lyrico.domain.ttmlstudio

import java.net.URI
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode

data class UtaTenLookup(
    val entries: List<JapaneseReadingEntry> = emptyList(),
    val sourceUrl: String? = null,
    val attemptedUrl: String? = null,
    val error: String? = null,
    val matchedPercent: Int? = null,
    val identity: String = "",
    val titleMatches: Boolean = true,
    val artistMatches: Boolean = true,
) {
    val successful: Boolean get() = entries.isNotEmpty()
}

/**
 * Public UtaTen lookup. Search pages are queried first; guessed direct lyric URLs are only a
 * fallback. No login, private API, captcha bypass, or local pronunciation guessing is used.
 */
object UtaTenFurigana {
    private val http: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .callTimeout(25, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    // Stable public page IDs for ambiguous titles. These are search hints only.
    // A hinted page goes through exactly the same lyric comparison as a search result.
    internal fun firstPages(title: String, artist: String): List<String> {
        val key = songKey(artist) + "/" + songKey(title)
        val slug = when (key) {
            "mobchoir/1" -> "mi25011022"
            "羊文学/1999" -> "qk19115025"
            "結城アイラ/believein" -> "mi18032601"
            "fripside/onlymyrailgun" -> "jb51104074"
            else -> return emptyList()
        }
        return listOf("https://utaten.com/lyric/$slug/")
    }

    internal fun verify(lookup: UtaTenLookup, lines: List<String>): UtaTenLookup {
        if (!lookup.successful) return lookup
        if (lines.isEmpty()) return if (lookup.titleMatches && lookup.artistMatches) lookup
            else UtaTenLookup(error = "歌名或歌手不同，缺少原文供核对", attemptedUrl = lookup.sourceUrl)
        val page = lookup.entries as? UtaTenPageReadings
        val percent = page?.coverage(lines) ?: 0
        val threshold = when {
            !lookup.artistMatches -> 95
            !lookup.titleMatches -> 80
            else -> 60
        }
        val enough = lookup.artistMatches && lookup.titleMatches ||
            lines.sumOf { songKey(it).length } >= if (lookup.artistMatches) 8 else 24
        return if (percent >= threshold && enough) lookup.copy(matchedPercent = percent)
        else UtaTenLookup(error = "候选 ${lookup.identity} 匹配 $percent%，需至少 $threshold% 和足够的歌词，未采用", attemptedUrl = lookup.sourceUrl, matchedPercent = percent)
    }

    fun lookup(title: String, artist: String, client: OkHttpClient = http,
               lines: List<String> = emptyList(), metadataLines: List<String> = emptyList()): UtaTenLookup {
        val t = title.trim()
        val a = artist.trim()
        if (t.isEmpty() && a.isEmpty()) return UtaTenLookup(error = "缺少歌名和歌手")
        val visited = mutableSetOf<String>()
        var best: UtaTenLookup? = null
        var rejected: UtaTenLookup? = null
        val failure = "未找到与这首歌匹配的注音"
        val reader = client.newBuilder().callTimeout(4, TimeUnit.SECONDS).build()
        val start = System.nanoTime()
        fun expired() = System.nanoTime() - start > 24_000_000_000L
        fun consider(url: String, from: String): Boolean {
            StudioWork.checkpoint()
            if (!visited.add(url) || expired()) return false
            val html = runCatching { fetchHtml(reader, url) }.getOrNull() ?: return false
            val candidate = verify(pageLookup(html, url, from, t, a), lines)
            if (!candidate.successful) {
                if (rejected == null || (candidate.matchedPercent ?: 0) > (rejected?.matchedPercent ?: 0)) rejected = candidate
                return false
            }
            if (best == null || (candidate.matchedPercent ?: 0) > (best?.matchedPercent ?: 0)) best = candidate
            return (candidate.matchedPercent ?: 100) >= 90
        }
        // A known public ID is only a hint; verify recording identity and lyrics before adoption.
        for (url in firstPages(t, a)) if (consider(url, url)) return requireNotNull(best)
        val deferred = linkedMapOf<String, String>()
        for (search in advancedSearchUrls(t, a, lines, metadataLines)) {
            StudioWork.checkpoint()
            if (expired()) break
            val html = runCatching { fetchHtml(reader, search) }.getOrNull() ?: continue
            val urls = lyricUrlsFromSearchHtml(html, t, a).take(3)
            for (url in urls.drop(1)) deferred.putIfAbsent(url, search)
            if (urls.firstOrNull()?.let { consider(it, search) } == true) return requireNotNull(best)
        }
        for ((url, from) in deferred) {
            StudioWork.checkpoint()
            if (expired()) break
            if (consider(url, from)) break
        }
        return best ?: rejected ?: UtaTenLookup(error = failure)
    }

    internal fun searchQueries(title: String, artist: String): List<Pair<String, String>> {
        val version = Regex("""\s*[（(][^()（）]*(?:mix|remaster|version|ver\.?|size|live|acoustic|edit)[^()（）]*[）)]\s*$""", RegexOption.IGNORE_CASE)
        val canonical = java.text.Normalizer.normalize(title, java.text.Normalizer.Form.NFKC).trim()
        val normalized = canonical.replace(version, "")
            .replace(Regex("""(?i)\s+[-–—~]\s*[^-–—]*(mix|ver\.?|version|remaster|edit|live|acoustic)\s*[-~]?$"""), "")
            .trim().ifEmpty { title }
        val primary = artist.split(Regex("""(?i)\s+(?:feat\.?|ft\.?|with|&)\s+|[,、;；]""")).first().trim()
        val ellipsis = normalized.replace(Regex("""\.{3,}"""), "…")
        val bare = normalized.replace(Regex("""[.…⋯]+$"""), "").trim()
        return listOf(title to artist, ellipsis to artist, bare to artist, normalized to artist,
            normalized to "", bare to "", normalized to primary, canonical to artist, title to "", "" to artist)
            .filter { (t, a) -> t.isNotBlank() || a.isNotBlank() }.distinct()
    }

    /** Field names and endpoint verified against UtaTen's public advanced search form. */
    internal fun advancedSearchUrl(
        title: String = "", artist: String = "", beginning: String = "", body: String = "",
        lyricist: String = "", composer: String = "", tieIn: String = "", tag: String = "",
    ): String {
        val builder = HttpUrl.Builder().scheme("https").host("utaten.com").addPathSegment("search")
        listOf("title" to title, "artist_name" to artist, "beginning" to beginning,
            "body" to body, "lyricist" to lyricist, "composer" to composer,
            "sub_title" to tieIn, "tag" to tag).forEach { (field, value) ->
            if (value.isNotBlank()) builder.addQueryParameter(field, value.trim())
        }
        return builder.addQueryParameter("sort", "popular_sort_asc")
            .addQueryParameter("show_artists", "1").build().toString()
    }

    fun searchUrls(title: String, artist: String): List<String> =
        if (title.isBlank() && artist.isBlank()) emptyList()
        else listOf(advancedSearchUrl(title = title, artist = artist))

    /** Use short fragments only; no audio, file paths or full lyrics are sent. */
    internal fun advancedSearchUrls(title: String, artist: String, lines: List<String>,
        metadataLines: List<String> = emptyList()): List<String> {
        fun credit(label: String): String = metadataLines.asSequence().mapNotNull {
            Regex("^\\s*(?:$label)\\s*[:：]\\s*(.{1,100})$",
                RegexOption.IGNORE_CASE).matchEntire(it.trim())?.groupValues?.get(1)?.trim()
        }.distinct().toList().singleOrNull().orEmpty()
        val opening = lines.firstOrNull()?.trim().orEmpty().take(8)
        val fragment = lines.drop(1).firstOrNull { JapaneseScript.containsHan(it) && it.trim().length >= 5 }
            ?.trim()?.take(8).orEmpty()
        val variants = searchQueries(title, artist).filter { it.first.isNotBlank() && it.second.isNotBlank() }
            .map { it.first }.distinct()
        return buildList {
            if (title.isNotBlank() || artist.isNotBlank()) add(advancedSearchUrl(title, artist))
            if (opening.isNotBlank()) add(advancedSearchUrl(artist = artist, beginning = opening.take(4)))
            if (fragment.isNotBlank()) add(advancedSearchUrl(artist = artist, body = fragment))
            for (name in variants.drop(1).take(3)) add(advancedSearchUrl(name, artist))
            if (opening.length > 4) add(advancedSearchUrl(artist = artist, beginning = opening))
            val lyricist = credit("作詞|作词|詞|词|lyricist")
            val composer = credit("作曲|曲|composer")
            val tieIn = credit("タイアップ|tie-in|动画|アニメ")
            val tag = credit("ハッシュタグ|hashtag")
            if (lyricist.isNotBlank()) add(advancedSearchUrl(title = title, lyricist = lyricist))
            if (composer.isNotBlank()) add(advancedSearchUrl(title = title, composer = composer))
            if (tieIn.isNotBlank()) add(advancedSearchUrl(title = title, tieIn = tieIn))
            if (tag.isNotBlank()) add(advancedSearchUrl(title = title, tag = tag))
            if (opening.isNotBlank()) add(advancedSearchUrl(beginning = opening))
            if (fragment.isNotBlank()) add(advancedSearchUrl(body = fragment))
            if (title.isNotBlank()) add(advancedSearchUrl(title = variants.lastOrNull() ?: title))
            if (artist.isNotBlank()) add(advancedSearchUrl(artist = artist))
        }.distinct()
    }

    /** Candidate public lyric pages for fallback when UtaTen's search form changes. */
    fun candidateUrls(title: String, artist: String): List<String> {
        val cleanTitle = title.trim()
        val cleanArtist = artist.trim()
        if (cleanTitle.isEmpty() || cleanArtist.isEmpty()) return emptyList()
        val shortTitle = cleanTitle.substringBefore(" - ").trim()
            .removeSuffix(" 歌詞").trim().removeSuffix(" lyrics").trim().ifEmpty { cleanTitle }
        val primaryArtist = cleanArtist.substringBefore(" / ").substringBefore("/").trim().ifEmpty { cleanArtist }
        val hosts = listOf("https://utaten.com", "https://happy.utaten.com")
        return listOf(shortTitle, cleanTitle).distinct().flatMap { t ->
            listOf(primaryArtist, cleanArtist).distinct().flatMap { a ->
                hosts.map { host -> lyricUrl(host, a, t) }
            }
        }.distinct()
    }

    private fun lyricUrl(host: String, artist: String, title: String): String {
        fun encode(value: String): String =
            URLEncoder.encode(value, Charsets.UTF_8.name()).replace("+", "%20")
        return "$host/lyric/${encode(artist)}/${encode(title)}/"
    }

    internal fun lyricUrlsFromSearchHtml(html: String, title: String, artist: String): List<String> {
        val doc = Jsoup.parse(html, "https://utaten.com/")
        val song = songKey(title)
        val singer = songKey(artist)
        fun url(link: Element): String? {
            val uri = runCatching { URI(link.absUrl("href")) }.getOrNull() ?: return null
            if (uri.scheme != "https" || uri.host != "utaten.com" || uri.userInfo != null ||
                uri.port !in setOf(-1,443) || !uri.path.matches(Regex("/lyric/[a-zA-Z0-9]+/?"))) return null
            return "https://utaten.com" + uri.path
        }
        val rows = doc.select("table tr").mapNotNull { row ->
            val cells = row.select("td")
            if (cells.size < 2) return@mapNotNull null
            val titleLink = cells[0].select("a[href]").firstOrNull { url(it) != null } ?: return@mapNotNull null
            val key = songKey(titleLink.text())
            val artistMatches = singer.isEmpty() || sameArtist(artist, cells[1].selectFirst("a[href*=\"/artist/lyric/\"]")?.text() ?: cells[1].text())
            val score = if (song.isNotEmpty() && key == song) 20 else if (song.isNotEmpty() && key.contains(song)) 10 else 0
            Triple(url(titleLink) ?: return@mapNotNull null, score, artistMatches)
        }
        return if (rows.isNotEmpty()) rows.sortedByDescending { it.second + if (it.third) 30 else 0 }
            .map { it.first }.distinct().take(20)
        else doc.select("a[href]").mapNotNull { url(it) }.distinct().take(5)
    }

    private val artistAlias = Regex("""[(【][^()【】]*[)】]""")
    private fun artistKey(value: String): String =
        java.text.Normalizer.normalize(value, java.text.Normalizer.Form.NFKC)
            .replace(artistAlias, "")
            .filter(Char::isLetterOrDigit).lowercase(java.util.Locale.ROOT)

    internal fun sameArtist(expected: String, found: String): Boolean =
        artistKey(expected).isNotEmpty() && artistKey(expected) == artistKey(found)

    internal fun sameTitle(expected: String, found: String): Boolean {
        val key = songKey(expected)
        val actual = songKey(found)
        if (key.isEmpty() || actual.isEmpty()) return false
        if (key == actual) return true
        val variants = searchQueries(expected, "artist").map { songKey(it.first) }.filter(String::isNotEmpty).toSet()
        return actual in variants || searchQueries(found, "artist").any { songKey(it.first) in variants }
    }

    /** Detail-page identity, not a related artist or songwriter elsewhere on the page. */
    internal fun pageLookup(html: String, url: String, from: String, title: String, artist: String): UtaTenLookup {
        val doc = Jsoup.parse(html)
        val headings = doc.select("h2,h3,.lyricBody").toList()
        val headingIndex = headings.indexOfFirst { it.tagName() == "h2" && it.text().contains("歌詞") }
        val heading = headings.getOrNull(headingIndex)
        val actualTitle = heading?.text()?.substringBefore(" 歌詞")?.removeSuffix("歌詞")?.trim().orEmpty()
        val actualArtist = if (headingIndex < 0) "" else headings.drop(headingIndex + 1)
            .takeWhile { !it.hasClass("lyricBody") && it.tagName() != "h2" }
            .firstOrNull { it.tagName() == "h3" }
            ?.selectFirst("a[href*=\"/artist/lyric/\"]")?.text().orEmpty()
        val entries = parseEntries(doc)
        return if (entries.isNotEmpty()) UtaTenLookup(entries, url, from,
            identity = listOf(actualTitle, actualArtist).filter(String::isNotBlank).joinToString(" / "),
            titleMatches = title.isBlank() || sameTitle(title, actualTitle),
            artistMatches = artist.isBlank() || sameArtist(artist, actualArtist))
            else UtaTenLookup(attemptedUrl = url, error = "该网页没有可解析的注音")
    }

    /** Only parse explicitly selected public lyric pages. Never send the local song to these hosts. */
    internal fun secondaryEntries(html: String, source: String): List<JapaneseReadingEntry> {
        val clean = html.replace(Regex("""(?is)<(script|style|rp)[^>]*>.*?</\1>"""), "")
            .replace(Regex("""(?i)</?(?:ruby|rb|rt)\b[^>]*>""")) { it.value.substringBefore(" ").removeSuffix(">") + ">" }
            .replace(Regex("""(?is)<(script|style|rp)\b[^>]*>.*?</\1>"""), "")
            .replace(Regex("""(?is)<(?!/?(?:ruby|rb|rt)\b)[^>]+>"""), " ")
        val parsed = entriesFromHtml("""<div class="hiragana">$clean</div>""")
        return (parsed as? UtaTenPageReadings)?.fromSource(source) ?: emptyList()
    }

    fun lookupUrl(rawUrl: String, client: OkHttpClient = http, title: String = "", artist: String = ""): UtaTenLookup {
        val cleaned = rawUrl.trim().substringBefore('#')
        val uri = runCatching { URI(cleaned) }.getOrNull()
            ?: return UtaTenLookup(error = "网页链接格式不正确")
        val host = uri.host.orEmpty().lowercase()
        val secondary = when (host) {
            "utaloid.com", "www.utaloid.com" -> "歌ロイド".takeIf { uri.path.orEmpty().startsWith("/lyrics/") }
            "www.marumaru-x.com", "marumaru-x.com" -> "marumaru".takeIf {
                uri.path.orEmpty().removePrefix("/en").removePrefix("/ja").startsWith("/japanese-song/play-")
            }
            else -> null
        }
        if (uri.userInfo != null || uri.port !in setOf(-1, 443)) return UtaTenLookup(error = "请使用标准 HTTPS 歌词链接")
        if (secondary != null && uri.scheme == "https") {
            return runCatching {
                val bounded = client.newBuilder().followRedirects(false).callTimeout(9, TimeUnit.SECONDS).build()
                val entries = secondaryEntries(fetchHtml(bounded, cleaned), secondary)
                if (entries.isEmpty()) UtaTenLookup(error = "此页未提取到标准 Ruby，请核对页面或改用离线词典")
                else UtaTenLookup(entries, cleaned, cleaned)
            }.getOrElse { UtaTenLookup(error = "备用来源访问失败 · ${it.message.orEmpty()}") }
        }
        val allowed = host == "utaten.com" || host == "happy.utaten.com"
        if (uri.scheme != "https" || !allowed) {
            return UtaTenLookup(error = "仅支持 UtaTen、歌ロイド和 marumaru 的 HTTPS 歌词页")
        }
        val path = uri.path.orEmpty()
        if (!path.matches(Regex("/lyric/[a-zA-Z0-9]+/?")) && !path.startsWith("/search")) {
            return UtaTenLookup(error = "请粘贴 UtaTen 歌词页或搜索结果页链接")
        }
        var target = cleaned
        return runCatching {
            var html = fetchHtml(client, target)
            if (path.startsWith("/search")) {
                val lyricUrl = lyricUrlsFromSearchHtml(html, title, artist).firstOrNull()
                    ?: return UtaTenLookup(error = "搜索结果没有匹配的歌手", attemptedUrl = target)
                target = lyricUrl
                html = fetchHtml(client, target)
            }
            pageLookup(html, target, cleaned, title, artist)
        }.getOrElse { error ->
            UtaTenLookup(error = "打开网页失败：${error.message ?: error.javaClass.simpleName}", attemptedUrl = target)
        }
    }

    internal fun fetchHtml(client: OkHttpClient, url: String): String {
        val request = Request.Builder()
            .url(url)
            .header(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 " +
                    "(KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36",
            )
            .header("Accept-Language", "ja,en;q=0.5")
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .header("Referer", "https://${URI(url).host}/")
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IllegalStateException("HTTP ${response.code}")
            val stream = response.body.source()
            require(!stream.request(4L * 1024 * 1024 + 1)) { "网页过大" }
            return response.body.string()
        }
    }

    /** Read DOM nodes instead of pairing arbitrary nested spans with regex.
     * Preserve the base text once, even with mobile wrapper markup or invalid notes.
     */
    fun entriesFromHtml(html: String): List<JapaneseReadingEntry> = parseEntries(Jsoup.parse(html))

    private fun parseEntries(doc: org.jsoup.nodes.Document): List<JapaneseReadingEntry> {
        val body = doc.selectFirst(".lyricBody .hiragana") ?: doc.selectFirst(".lyricBody")
            ?: doc.selectFirst(".hiragana") ?: return emptyList()
        val counts = linkedMapOf<JapaneseReadingEntry, Int>()
        val plain = StringBuilder()
        val positions = mutableMapOf<Int, JapaneseReadingEntry>()
        val alternative = Regex("""^([^()/／（）]+)(?:[(（]([^()（）]+)[)）]|[/／]([^/／]+))$""")
        fun record(rawSurface: String, rawReading: String) {
            val surface = rawSurface.filterNot { it.isWhitespace() || it == '\u200B' }
            val reading = java.text.Normalizer.normalize(rawReading, java.text.Normalizer.Form.NFKC)
                .filterNot { it.isWhitespace() || it == '\u200B' }
            // One printed ruby may cover two interchangeable spellings. Keep
            // both source positions so Apple can use either one, or both.
            val variants = alternative.matchEntire(surface)
            if (variants != null && JapaneseScript.isReading(reading)) {
                val parts = variants.groupValues.drop(1).filter(String::isNotEmpty)
                if (parts.size == 2 && parts.all { JapaneseScript.hasRubyBase(it) }) {
                    for (part in parts) {
                        val suffix = part.takeLastWhile(JapaneseScript::isKana)
                        if (suffix.isNotEmpty() && reading.endsWith(suffix) && reading.length > suffix.length) {
                            record(part.dropLast(suffix.length), reading.dropLast(suffix.length))
                            plain.append(songKey(suffix))
                        } else record(part, reading)
                    }
                    return
                }
            }
            val key = songKey(surface)
            if (key.isNotEmpty() && JapaneseScript.hasRubyBase(surface) && JapaneseScript.isReading(reading)) {
                val entry = JapaneseReadingEntry(surface, reading)
                positions[plain.length] = entry
                counts[entry] = (counts[entry] ?: 0) + 1
            }
            plain.append(key)
        }
        fun walk(node: Node) {
            if (node is TextNode) {
                plain.append(songKey(node.wholeText))
                return
            }
            if (node !is Element) return
            if (node.tagName() in setOf("script", "style", "rp", "rt") || node.hasClass("rt")) return
            if (node.tagName() == "ruby") {
                val notes = node.children().toList().filter { it.tagName() == "rt" }
                if (notes.size > 1) {
                    val bases = node.children().toList().filter { it.tagName() == "rb" }
                    if (bases.size == notes.size) {
                        bases.zip(notes).forEach { (rb, rt) -> record(rb.text(), rt.text()) }
                    } else {
                        val base = StringBuilder()
                        for (part in node.childNodes()) when {
                            part is TextNode -> base.append(part.wholeText)
                            part is Element && part.tagName() == "rt" -> {
                                record(base.toString(), part.text())
                                base.clear()
                            }
                            part is Element && part.tagName() != "rp" -> base.append(part.text())
                        }
                        plain.append(songKey(base.toString()))
                    }
                    return
                }
                val note = node.selectFirst("rt")
                if (note != null) {
                    val base = node.clone()
                    base.select("rt,rp").remove()
                    record(base.text(), note.text())
                    return
                }
            }
            if (node.tagName() == "span") {
                val children = node.children()
                if (children.size == 2 && children.all { it.tagName() == "span" } && node.ownText().isBlank()) {
                    val first = children[0]
                    val second = children[1]
                    val rb = children.singleOrNull { it.hasClass("rb") }
                    val rt = children.singleOrNull { it.hasClass("rt") }
                    if (rb != null && rt != null && rb != rt) {
                        record(rb.text(), rt.text())
                        return
                    }
                    // Current mobile markup can omit class names. Only accept a
                    // direct pair of leaf spans, never a wrapper around other Ruby.
                    if (first.children().isEmpty() && second.children().isEmpty() &&
                        JapaneseScript.hasRubyBase(first.text()) && JapaneseScript.isReading(second.text().trim())) {
                        record(first.text(), second.text())
                        return
                    }
                }
            }
            node.childNodes().forEach(::walk)
        }
        val sections = doc.select(".lyricBody .hiragana")
        if (sections.size > 1) sections.forEach { walk(it) } else walk(body)
        val unique = counts.entries.sortedWith(
            compareByDescending<Map.Entry<JapaneseReadingEntry, Int>> { it.key.surface.length }
                .thenByDescending { it.value }
        ).map { it.key }
        return UtaTenPageReadings(unique, plain.toString(), positions)
    }

    private fun decodeHtml(value: String): String {
        val named = value.replace(Regex("<[^>]+>"), "")
            .replace("&nbsp;", " ").replace("&#39;", "'")
            .replace("&quot;", "\"").replace("&lt;", "<")
            .replace("&gt;", ">").replace("&amp;", "&")
        return Regex("&#(x?[0-9a-fA-F]+);").replace(named) { match ->
            val raw = match.groupValues[1]
            val code = if (raw.startsWith("x", true)) raw.drop(1).toIntOrNull(16) else raw.toIntOrNull()
            code?.takeIf { Character.isValidCodePoint(it) }?.let { String(Character.toChars(it)) } ?: match.value
        }
    }
}
