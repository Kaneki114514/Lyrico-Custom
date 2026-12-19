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

    /** UtaTen search form endpoints. Multiple query keys are tried for site-version compatibility. */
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
            val label = decodeHtml(match.groupValues[2].replace(Regex("<[^>]+>"), " ")).trim()
            val titleHit = title.isBlank() || label.contains(title.substringBefore(" - ").trim(), true)
            val artistHit = artist.isBlank() || label.contains(artist.substringBefore(" / ").trim(), true)
            Triple(absolute, titleHit, artistHit)
        }.distinctBy { it.first }.toList()
        return candidates.sortedByDescending { (_, titleHit, artistHit) ->
            (if (titleHit) 2 else 0) + (if (artistHit) 1 else 0)
        }.map { it.first }.take(12)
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

    /** Extract a balanced lyricBody div, including nested divs. */
    private fun lyricBody(html: String): String? {
        val opening = Regex("""<div\b[^>]*class\s*=\s*["'][^"']*\blyricBody\b[^"']*["'][^>]*>""", RegexOption.IGNORE_CASE)
            .find(html) ?: return null
        val token = Regex("""</?div\b[^>]*>""", RegexOption.IGNORE_CASE)
        var depth = 0
        var bodyStart = opening.range.last + 1
        for (match in token.findAll(html, opening.range.first)) {
            val closing = match.value.startsWith("</", true)
            if (closing) depth-- else depth++
            if (depth == 0) return html.substring(bodyStart, match.range.first)
        }
        return null
    }

    /** Pure HTML → (surface, reading) parser. Exposed for deterministic unit tests. */
    fun entriesFromHtml(html: String): List<JapaneseReadingEntry> {
        val body = lyricBody(html) ?: return emptyList()
        val ruby = Regex(
            """<span\b[^>]*class\s*=\s*["'][^"']*\bruby\b[^"']*["'][^>]*>\s*<span\b[^>]*class\s*=\s*["'][^"']*\brb\b[^"']*["'][^>]*>(.*?)</span>\s*<span\b[^>]*class\s*=\s*["'][^"']*\brt\b[^"']*["'][^>]*>(.*?)</span>\s*</span>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        )
        val counts = linkedMapOf<JapaneseReadingEntry, Int>()
        ruby.findAll(body).forEach { match ->
            val surface = decodeHtml(match.groupValues[1]).trim()
            val reading = decodeHtml(match.groupValues[2]).trim().replace(" ", "").replace("　", "")
            if (surface.isNotEmpty() && JapaneseScript.containsHan(surface) &&
                surface.none { it == '<' || it == '\n' } && JapaneseScript.isReading(reading)) {
                val entry = JapaneseReadingEntry(surface, reading)
                counts[entry] = (counts[entry] ?: 0) + 1
            }
        }
        return counts.entries.sortedWith(
            compareByDescending<Map.Entry<JapaneseReadingEntry, Int>> { it.key.surface.length }
                .thenByDescending { it.value }
        ).map { it.key }
    }

    private fun decodeHtml(value: String): String {
        val named = value.replace(Regex("<[^>]+>"), "")
            .replace("&nbsp;", " ").replace("&#39;", "'")
            .replace("&quot;", "\"").replace("&lt;", "<")
            .replace("&gt;", ">").replace("&amp;", "&")
        return Regex("&#(x?[0-9a-fA-F]+);").replace(named) { match ->
            val raw = match.groupValues[1]
            val code = if (raw.startsWith("x", true)) raw.drop(1).toIntOrNull(16) else raw.toIntOrNull()
            code?.let { String(Character.toChars(it)) } ?: match.value
        }
    }
}