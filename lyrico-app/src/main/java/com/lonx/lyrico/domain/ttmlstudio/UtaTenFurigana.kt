package com.lonx.lyrico.domain.ttmlstudio

import java.net.URI
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

data class UtaTenLookup(
    val entries: List<JapaneseReadingEntry> = emptyList(),
    val sourceUrl: String? = null,
    val attemptedUrl: String? = null,
    val error: String? = null,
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

    fun lookup(title: String, artist: String, client: OkHttpClient = http): UtaTenLookup {
        val cleanTitle = title.trim()
        val cleanArtist = artist.trim()
        if (cleanTitle.isEmpty() && cleanArtist.isEmpty()) {
            return UtaTenLookup(error = "缺少歌名和歌手，无法搜索 UtaTen")
        }

        var lastError: String? = null
        var lastAttempt: String? = null

        // Search UtaTen itself instead of assuming its lyric URL slug format.
        for (searchUrl in searchUrls(cleanTitle, cleanArtist)) {
            lastAttempt = searchUrl
            val result = runCatching {
                val html = fetchHtml(client, searchUrl)
                val lyricUrls = lyricUrlsFromSearchHtml(html, cleanTitle, cleanArtist)
                lyricUrls.firstNotNullOfOrNull { lyricUrl ->
                    runCatching { entriesFromHtml(fetchHtml(client, lyricUrl)) }
                        .getOrNull()
                        ?.takeIf { it.isNotEmpty() }
                        ?.let { it to lyricUrl }
                }
            }
            result.fold(
                onSuccess = { found ->
                    if (found != null) return UtaTenLookup(found.first, found.second, searchUrl)
                    lastError = "UtaTen 搜索页没有找到带注音的匹配歌词"
                },
                onFailure = { error ->
                    lastError = "UtaTen 搜索失败：${error.message ?: error.javaClass.simpleName}"
                },
            )
        }

        // Some titles are not indexed by the search form; try conservative slug candidates too.
        for (url in candidateUrls(cleanTitle, cleanArtist)) {
            lastAttempt = url
            val result = runCatching { entriesFromHtml(fetchHtml(client, url)) }
            result.fold(
                onSuccess = { entries ->
                    if (entries.isNotEmpty()) return UtaTenLookup(entries, url, url)
                    lastError = "歌词页没有可解析的注音"
                },
                onFailure = { error ->
                    lastError = "联网获取失败：${error.message ?: error.javaClass.simpleName}"
                },
            )
        }
        return UtaTenLookup(error = lastError ?: "UtaTen 无搜索结果", attemptedUrl = lastAttempt)
    }

    /** UtaTen's current search form is served by /searchresults.html. Keep legacy
     * endpoints as fallbacks, but try the real results page first. */
    fun searchUrls(title: String, artist: String): List<String> {
        val t = title.trim()
        val a = artist.trim()
        if (t.isEmpty() && a.isEmpty()) return emptyList()
        fun url(path: String, titleKey: String, artistKey: String): String {
            val builder = HttpUrl.Builder().scheme("https").host("utaten.com").addPathSegments(path)
            if (t.isNotEmpty()) builder.addQueryParameter(titleKey, t)
            if (a.isNotEmpty()) builder.addQueryParameter(artistKey, a)
            return builder.build().toString()
        }
        return listOf(
            url("searchresults.html", "title", "artist"),
            url("search", "title", "artist"),
            url("search.html", "title", "artist"),
            url("search", "song", "artist"),
            url("search", "keyword", "keyword"),
        ).distinct()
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

    private fun lyricUrlsFromSearchHtml(html: String, title: String, artist: String): List<String> {
        val anchor = Regex(
            """<a\b[^>]*href\s*=\s*["']([^"'#]+)["'][^>]*>(.*?)</a>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        )
        val candidates = anchor.findAll(html).mapNotNull { match ->
            val href = decodeHtml(match.groupValues[1]).trim()
            val absolute = when {
                href.startsWith("https://utaten.com/lyric/") -> href
                href.startsWith("//utaten.com/lyric/") -> "https:$href"
                href.startsWith("/lyric/") -> "https://utaten.com$href"
                else -> return@mapNotNull null
            }.substringBefore('#')
            // UtaTen places the title and artist in adjacent links in a result row.
            // Inspect the surrounding row instead of only the title anchor's own text.
            val from = (match.range.first - 500).coerceAtLeast(0)
            val to = (match.range.last + 900).coerceAtMost(html.length - 1)
            val context = decodeHtml(html.substring(from, to).replace(Regex("<[^>]+>"), " "))
            val label = decodeHtml(match.groupValues[2].replace(Regex("<[^>]+>"), " ")).trim()
            val normalizedTitle = title.substringBefore(" - ").trim()
            val normalizedArtist = artist.substringBefore(" / ").trim()
            val titleHit = normalizedTitle.isBlank() ||
                context.contains(normalizedTitle, true) || label.contains(normalizedTitle, true)
            val artistHit = normalizedArtist.isBlank() || context.contains(normalizedArtist, true)
            Triple(absolute, titleHit, artistHit)
        }.distinctBy { it.first }.toList()
        return candidates.sortedByDescending { (_, titleHit, artistHit) ->
            (if (titleHit) 4 else 0) + (if (artistHit) 2 else 0)
        }.map { it.first }.take(20)
    }

    /** Parse a UtaTen lyric URL pasted by the user; never accepts arbitrary non-UtaTen hosts. */
    fun lookupUrl(rawUrl: String, client: OkHttpClient = http): UtaTenLookup {
        val cleaned = rawUrl.trim().substringBefore('#')
        val uri = runCatching { URI(cleaned) }.getOrNull()
            ?: return UtaTenLookup(error = "网页链接格式不正确")
        val host = uri.host.orEmpty().lowercase()
        val allowed = host == "utaten.com" || host == "happy.utaten.com"
        if (uri.scheme != "https" || !allowed) {
            return UtaTenLookup(error = "仅支持 https://utaten.com 或 https://happy.utaten.com 的网页")
        }
        val path = uri.path.orEmpty()
        if (!path.startsWith("/lyric/") && !path.startsWith("/search")) {
            return UtaTenLookup(error = "请粘贴 UtaTen 歌词页或搜索结果页链接")
        }
        var target = cleaned
        return runCatching {
            val html = fetchHtml(client, target)
            var entries = entriesFromHtml(html)
            if (entries.isEmpty() && path.startsWith("/search")) {
                val lyricUrl = lyricUrlsFromSearchHtml(html, "", "").firstOrNull()
                if (lyricUrl != null) {
                    target = lyricUrl
                    entries = entriesFromHtml(fetchHtml(client, target))
                }
            }
            if (entries.isNotEmpty()) UtaTenLookup(entries, target, cleaned)
            else UtaTenLookup(error = "该网页没有可解析的注音（可能不是歌词页或 UtaTen 改版）", attemptedUrl = target)
        }.getOrElse { error ->
            UtaTenLookup(error = "打开网页失败：${error.message ?: error.javaClass.simpleName}", attemptedUrl = target)
        }
    }

    private fun fetchHtml(client: OkHttpClient, url: String): String {
        val request = Request.Builder()
            .url(url)
            .header(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 " +
                    "(KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36",
            )
            .header("Accept-Language", "ja,en;q=0.5")
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .header("Referer", "https://utaten.com/")
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IllegalStateException("HTTP ${response.code}")
            return response.body.string()
        }
    }

    /** Extract a balanced div by class. UtaTen's live lyrics are inside .hiragana. */
    private fun divContent(html: String, className: String): String? {
        val opening = Regex(
            """<div\b[^>]*class\s*=\s*["'][^"']*\b${Regex.escape(className)}\b[^"']*["'][^>]*>""",
            RegexOption.IGNORE_CASE,
        ).find(html) ?: return null
        val token = Regex("""</?div\b[^>]*>""", RegexOption.IGNORE_CASE)
        var depth = 0
        val bodyStart = opening.range.last + 1
        for (match in token.findAll(html, opening.range.first)) {
            if (match.value.startsWith("</", true)) depth-- else depth++
            if (depth == 0) return html.substring(bodyStart, match.range.first)
        }
        return null
    }

    private fun lyricBody(html: String): String? =
        divContent(html, "hiragana") ?: divContent(html, "lyricBody")

    /** Pure HTML → (surface, reading) parser. Exposed for deterministic unit tests. */
    fun entriesFromHtml(html: String): List<JapaneseReadingEntry> {
        val body = lyricBody(html) ?: return emptyList()

        // On UtaTen's current page, .hiragana contains direct outer spans whose first
        // child is the base (rb) and second child is the reading (rt). The outer span
        // does not reliably carry a "ruby" class, so do not require one.
        val pairedSpans = Regex(
            """<span\b([^>]*)>\s*<span\b([^>]*)>(.*?)</span>\s*<span\b([^>]*)>(.*?)</span>\s*</span>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        )
        val counts = linkedMapOf<JapaneseReadingEntry, Int>()
        val plain = StringBuilder()
        val positions = mutableMapOf<Int, JapaneseReadingEntry>()
        var previous = 0
        pairedSpans.findAll(body).forEach { match ->
            plain.append(decodeHtml(body.substring(previous, match.range.first)).filter(Char::isLetterOrDigit))
            previous = match.range.last + 1
            val firstAttrs = match.groupValues[2]
            val firstText = match.groupValues[3]
            val secondAttrs = match.groupValues[4]
            val secondText = match.groupValues[5]
            val firstIsRt = Regex("""\brt\b""", RegexOption.IGNORE_CASE).containsMatchIn(firstAttrs)
            val secondIsRb = Regex("""\brb\b""", RegexOption.IGNORE_CASE).containsMatchIn(secondAttrs)
            val (rawSurface, rawReading) = if (firstIsRt && secondIsRb) {
                secondText to firstText
            } else {
                firstText to secondText
            }
            val surface = decodeHtml(rawSurface).trim()
            val reading = decodeHtml(rawReading).trim().filterNot(Char::isWhitespace)
            if (surface.isNotEmpty() && JapaneseScript.containsHan(surface) &&
                surface.none { it == '<' || it == '\n' } && JapaneseScript.isReading(reading)) {
                val entry = JapaneseReadingEntry(surface, reading)
                positions[plain.length] = entry
                counts[entry] = (counts[entry] ?: 0) + 1
            }
            plain.append(surface.filter(Char::isLetterOrDigit))
        }
        plain.append(decodeHtml(body.substring(previous)).filter(Char::isLetterOrDigit))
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
) : AbstractList<JapaneseReadingEntry>() {
    override val size get() = unique.size
    override fun get(index: Int) = unique[index]

    // Use the actual annotation at this position if the lyric line can be located.
    // Repeated lines must agree. A tie must not silently choose a different pronunciation.
    fun lineMatches(line: String): Map<Int, JapaneseReadingEntry> {
        val offsets = line.indices.filter { line[it].isLetterOrDigit() }
        val key = line.filter(Char::isLetterOrDigit)
        if (key.isEmpty()) return emptyMap()
        val starts = generateSequence(text.indexOf(key)) { text.indexOf(key, it + 1) }
            .takeWhile { it >= 0 }.toList()
        if (starts.isEmpty()) return emptyMap()
        return buildMap {
            for ((index, offset) in offsets.withIndex()) {
                val candidate = positions[starts.first() + index] ?: continue
                if (line.startsWith(candidate.surface, offset) &&
                    starts.all { positions[it + index]?.reading == candidate.reading }) {
                    put(offset, candidate)
                }
            }
        }
    }
}
