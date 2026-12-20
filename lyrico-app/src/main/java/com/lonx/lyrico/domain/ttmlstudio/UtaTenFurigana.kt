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
        if (!lookup.successful || lines.isEmpty()) return lookup
        val page = lookup.entries as? UtaTenPageReadings
        val percent = page?.coverage(lines) ?: 0
        return if (percent >= 60) lookup.copy(matchedPercent = percent)
        else UtaTenLookup(error = "候选网页歌词匹配度 $percent%，未采用", attemptedUrl = lookup.sourceUrl, matchedPercent = percent)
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
            if (expired()) break
            val html = runCatching { fetchHtml(reader, search) }.getOrNull() ?: continue
            val urls = lyricUrlsFromSearchHtml(html, t, a).take(3)
            for (url in urls.drop(1)) deferred.putIfAbsent(url, search)
            if (urls.firstOrNull()?.let { consider(it, search) } == true) return requireNotNull(best)
        }
        for ((url, from) in deferred) {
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
        return if (rows.isNotEmpty()) rows.filter { it.third }.sortedByDescending { it.second }
            .map { it.first }.distinct().take(20)
        else doc.select("a[href]").mapNotNull { url(it) }.distinct().take(5)
    }

    private fun artistKey(value: String): String =
        java.text.Normalizer.normalize(value, java.text.Normalizer.Form.NFKC)
            .filterNot(Char::isWhitespace).lowercase(java.util.Locale.ROOT)

    internal fun sameArtist(expected: String, found: String): Boolean =
        artistKey(expected).isNotEmpty() && artistKey(expected) == artistKey(found)

    internal fun sameTitle(expected: String, found: String): Boolean =
        songKey(found).isNotEmpty() && searchQueries(expected, "artist").any { songKey(it.first) == songKey(found) }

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
        if (artist.isNotBlank() && !sameArtist(artist, actualArtist)) {
            return UtaTenLookup(attemptedUrl = url,
                error = "歌手不匹配：本地 $artist，网页 ${actualArtist.ifBlank { "未确认" }}，未采用")
        }
        if (title.isNotBlank() && !sameTitle(title, actualTitle)) {
            return UtaTenLookup(attemptedUrl = url,
                error = "歌名不匹配：本地 $title，网页 ${actualTitle.ifBlank { "未确认" }}，未采用")
        }
        val entries = entriesFromHtml(html)
        return if (entries.isNotEmpty()) UtaTenLookup(entries, url, from)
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
        if (!path.startsWith("/lyric/") && !path.startsWith("/search")) {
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
    fun entriesFromHtml(html: String): List<JapaneseReadingEntry> {
        val doc = Jsoup.parse(html)
        val body = doc.selectFirst(".lyricBody .hiragana") ?: doc.selectFirst(".lyricBody")
            ?: doc.selectFirst(".hiragana") ?: return emptyList()
        val counts = linkedMapOf<JapaneseReadingEntry, Int>()
        val plain = StringBuilder()
        val positions = mutableMapOf<Int, JapaneseReadingEntry>()
        fun record(rawSurface: String, rawReading: String) {
            val surface = rawSurface.filterNot { it.isWhitespace() || it == '\u200B' }
            val reading = java.text.Normalizer.normalize(rawReading, java.text.Normalizer.Form.NFKC)
                .filterNot { it.isWhitespace() || it == '\u200B' }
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
        walk(body)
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

/** Maintain the ordinary unique entry list for callers and preserve its occurrences for alignment. */
internal class UtaTenPageReadings(
    private val unique: List<JapaneseReadingEntry>,
    private val text: String,
    private val positions: Map<Int, JapaneseReadingEntry>,
    val sourceName: String = "UtaTen",
) : AbstractList<JapaneseReadingEntry>() {
    fun fromSource(name: String) = UtaTenPageReadings(unique, text, positions, name)
    override val size get() = unique.size
    override fun get(index: Int) = unique[index]

    private val byStart by lazy { positions.entries.groupBy { text[it.key] } }

    fun evidenceAt(line: String, offset: Int): String? {
        val ch = songKey(line.substring(offset, offset + Character.charCount(line.codePointAt(offset)))).firstOrNull()
            ?: return null
        val words = byStart[ch].orEmpty().asSequence().map { it.value }
            .filter { line.startsWith(it.surface, offset) }
            .map { "${it.surface}（${it.reading}）" }.distinct().take(3).toList()
        return if (words.isEmpty()) null else "网页有标注，位置待核对 · " + words.joinToString(" / ")
    }

    // Compare locally. Search may use an opening lyric fragment when metadata is insufficient.
    private val windows by lazy { if (text.length <= 40000) text.windowed(5).toHashSet() else null }
    fun coverage(lines: List<String>): Int {
        val keys = lines.filter(JapaneseScript::hasRubyBase).map(::songKey).filter { it.isNotEmpty() }.distinct()
        val samples = keys.flatMap { it.windowed(minOf(5, it.length)) }.distinct()
        if (samples.isEmpty()) return 0
        return samples.count { if (it.length == 5) windows?.contains(it) ?: text.contains(it) else text.contains(it) } * 100 / samples.size
    }

    /** Known alternate lyric spelling, accepted only at a uniquely anchored occurrence.
     * This is not an offline pronunciation dictionary: the actual reading still comes from the page.
     */
    fun alternateSpelling(line: String, offset: Int): JapaneseReadingEntry? {
        if (!line.startsWith("宇宙", offset)) return null
        val key = songKey(line)
        val i = songKey(line.substring(0, offset)).length
        if (!key.startsWith("宇宙", i) || text.contains(key)) return null
        val left = key.substring(maxOf(0, i - 6), i)
        val right = key.substring(i + 2).take(10)
        if (right.length < 5 || (left.length < 3 && i != 0)) return null
        val options = byStart['宙'].orEmpty().filter { (at, entry) ->
            entry.surface == "宙" && entry.reading == "そら" &&
                (at == 0 || text[at - 1] != '宇') &&
                (left.isEmpty() || at >= left.length && text.substring(at - left.length, at) == left) &&
                text.startsWith(right, at + 1)
        }
        // Conflicting readings at the same context must not be silently selected.
        val contextual = byStart['宙'].orEmpty().filter { (at, entry) ->
            entry.surface == "宙" &&
                (at == 0 || text[at - 1] != '宇') &&
                (left.isEmpty() || at >= left.length && text.substring(at - left.length, at) == left) &&
                text.startsWith(right, at + 1)
        }
        return options.firstOrNull()?.value?.takeIf { contextual.isNotEmpty() && contextual.all { it.value.reading == "そら" } }
    }

    /** Resolve by position, never by the first occurrence of a character in the song. */
    fun locateLines(lines: List<String>) = SongReadingAlignment.locate(text, lines)

    fun lineMatches(line: String, sourceStart: Int? = null): Map<Int, JapaneseReadingEntry> {
        val offsets = line.indices.filter { line[it].isLetterOrDigit() || line[it].isSurrogate() }
        val key = songKey(line)
        if (key.isEmpty() || key.length != offsets.size) return emptyMap()
        val starts = if (sourceStart != null && text.startsWith(key, sourceStart)) listOf(sourceStart)
            else generateSequence(text.indexOf(key)) { text.indexOf(key, it + 1) }
            .takeWhile { it >= 0 }.toList()
        val result = mutableMapOf<Int, JapaneseReadingEntry>()
        for ((i, offset) in offsets.withIndex()) {
            if (i > 0 && result[offsets[i - 1]]?.surface == "宇宙") continue
            val alternate = alternateSpelling(line, offset)
            if (alternate != null) {
                result[offset] = JapaneseReadingEntry("宇宙", alternate.reading)
                continue
            }
            if (!JapaneseScript.isRubyBase(line[offset]) && !JapaneseScript.isSupplementaryHan(line, offset) &&
                !line[offset].isDigit()) continue
            if (starts.isNotEmpty()) {
                val options = starts.mapNotNull { positions[it + i] }.distinct()
                if (options.size > 1) continue
                val entry = options.singleOrNull()
                if (entry != null && key.startsWith(songKey(entry.surface), i)) {
                    result[offset] = entry
                    continue
                }
            }
            // Different punctuation, ad libs and line breaks: require matching neighbouring
            // characters. Reject ties with different readings instead of choosing by frequency.
            val scores = mutableMapOf<JapaneseReadingEntry, Int>()
            for ((at, entry) in byStart[key[i]].orEmpty()) {
                val word = songKey(entry.surface)
                if (word.isEmpty() || !key.startsWith(word, i)) continue
                // Do not attach a shorter source spelling to only the tail of 宇宙.
                if (word == "宙" && i > 0 && key[i - 1] == '宇' && (at == 0 || text[at - 1] != '宇')) continue
                val size = word.length
                var left = 0
                while (left < minOf(10, i, at) && key[i-left-1] == text[at-left-1]) left++
                var right = 0
                while (right < 10 && i+size+right < key.length && at+size+right < text.length &&
                    key[i+size+right] == text[at+size+right]) right++
                if (left + right < 2 && !(size >= 2 && left + right >= 1)) continue
                val score = left + right + size
                scores[entry] = maxOf(score, scores[entry] ?: 0)
            }
            // A page may print kana where the timed file uses kanji. Require a unique
            // kana interval anchored on both sides, never a reading from another 何.
            if (starts.isEmpty() && (i == 0 || !JapaneseScript.isRubyBase(key[i - 1]))) {
                var end = i
                while (end < key.length && JapaneseScript.isRubyBase(key[end])) end++
                val leftKey = key.substring(maxOf(0, i - 5), i)
                val rightKey = key.substring(end, minOf(key.length, end + 5))
                if (end - i in 2..6 && leftKey.length >= 3 && rightKey.length >= 3 &&
                    offsets[end] - offset == end - i && scores.keys.none { it.surface.length >= end - i }) {
                    val readings = mutableSetOf<String>()
                    var hit = text.indexOf(leftKey)
                    while (hit >= 0) {
                        val begin = hit + leftKey.length
                        for (stop in begin + 1..minOf(text.length, begin + (end - i) * 5)) {
                            if (!JapaneseScript.isKana(text[stop - 1])) break
                            if (text.startsWith(rightKey, stop)) readings += text.substring(begin, stop)
                        }
                        hit = text.indexOf(leftKey, hit + 1)
                    }
                    if (readings.size == 1) {
                        result[offset] = JapaneseReadingEntry(line.substring(offset, offsets[end]), readings.single())
                        continue
                    }
                }
            }
            val top = scores.values.maxOrNull() ?: continue
            scores.filterValues { it == top }.keys.singleOrNull()?.let { result[offset] = it }
        }
        return result
    }
}

internal fun songKey(value: String): String = buildString {
    for (ch in value) if (ch.isLetterOrDigit() || ch.isSurrogate()) {
        val normalized = if (ch.code in 0xF900..0xFAFF)
            java.text.Normalizer.normalize(ch.toString(), java.text.Normalizer.Form.NFKC).singleOrNull() ?: ch
            else ch
        val digit = "〇一二三四五六七八九".indexOf(normalized)
        if (digit >= 0) append(('0'.code + digit).toChar())
        else append((if (ch in '！'..'～') (ch.code - 0xFEE0).toChar() else normalized).lowercaseChar())
    }
}
