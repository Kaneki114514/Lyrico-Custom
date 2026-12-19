package com.lonx.lyrico.domain.ttmlstudio

import java.net.URLEncoder
import java.net.URI
import java.util.concurrent.TimeUnit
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
 * Optional online furigana lookup from UtaTen public lyric pages. No credentials, captcha bypass
 * or hidden API is used; if the site is unreachable/changes its HTML the Studio falls back to
 * clearly-labelled best-effort kana so the user can edit every reading in the app.
 */
object UtaTenFurigana {
    private val http: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .callTimeout(20, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    fun lookup(title: String, artist: String, client: OkHttpClient = http): UtaTenLookup {
        val cleanTitle = title.trim()
        val cleanArtist = artist.trim()
        if (cleanTitle.isEmpty() || cleanArtist.isEmpty()) {
            return UtaTenLookup(error = "缺少歌名或歌手，无法定位 UtaTen 歌词页")
        }
        val candidates = candidateUrls(cleanTitle, cleanArtist)
        var lastError: String? = null
        var lastAttempt: String? = null
        for (url in candidates) {
            lastAttempt = url
            runCatching { fetchHtml(client, url) }.fold(
                onSuccess = { html ->
                    val entries = entriesFromHtml(html)
                    if (entries.isNotEmpty()) return UtaTenLookup(entries, url, url)
                    lastError = "UtaTen 未返回可解析的歌词注音（页面可能改版或不是目标歌曲）"
                },
                onFailure = { error ->
                    lastError = "联网获取失败：${error.message ?: error.javaClass.simpleName}"
                },
            )
        }
        return UtaTenLookup(error = lastError ?: "UtaTen 无结果", attemptedUrl = lastAttempt)
    }

    /** Candidate public lyric pages for the title/artist pair, in shortest/most likely order. */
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
            var html = fetchHtml(client, target)
            var entries = entriesFromHtml(html)
            if (entries.isEmpty() && path.startsWith("/search")) {
                val href = Regex(
                    """<p\s+class="searchResult__title"[^>]*>\s*<a[^>]+href="([^"]+)"""",
                    RegexOption.DOT_MATCHES_ALL,
                ).find(html)?.groupValues?.get(1)?.substringBefore('#')
                if (!href.isNullOrBlank()) {
                    target = if (href.startsWith("https://")) href
                    else if (href.startsWith("//")) "https:$href"
                    else "https://utaten.com/${href.trimStart('/')}"
                    html = fetchHtml(client, target)
                    entries = entriesFromHtml(html)
                }
            }
            if (entries.isNotEmpty()) UtaTenLookup(entries, target, target)
            else UtaTenLookup(error = "该网页没有可解析的注音（可能不是歌词页或 UtaTen 改版）", attemptedUrl = target)
        }.getOrElse { error ->
            UtaTenLookup(error = "打开网页失败：${error.message ?: error.javaClass.simpleName}", attemptedUrl = target)
        }
    }

    private fun fetchHtml(client: OkHttpClient, url: String): String {
        val request = Request.Builder()
            .url(url)
            // Some mobile carriers/WAFs reject app-looking user agents. Use a normal mobile
            // browser identity; the request is still a plain public HTML GET with no login.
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

    /** Pure HTML → (surface, reading) parser. Exposed for deterministic unit tests. */
    fun entriesFromHtml(html: String): List<JapaneseReadingEntry> {
        val bodyStart = html.indexOf("class=\"lyricBody")
        if (bodyStart < 0) return emptyList()
        val tagStart = html.lastIndexOf('<', bodyStart)
        val openEnd = html.indexOf('>', bodyStart)
        if (tagStart < 0 || openEnd < 0) return emptyList()
        val close = html.indexOf("</div>", openEnd)
        if (close < 0) return emptyList()
        val body = html.substring(openEnd + 1, close)
        val ruby = Regex(
            """<span\s+class="ruby">\s*<span\s+class="rb">(.*?)</span>\s*<span\s+class="rt"[^>]*>(.*?)</span>\s*</span>""",
            RegexOption.DOT_MATCHES_ALL,
        )
        val counts = linkedMapOf<JapaneseReadingEntry, Int>()
        ruby.findAll(body).forEach { match ->
            val surface = clean(match.groupValues[1]).trim()
            val reading = clean(match.groupValues[2]).trim().replace(" ", "").replace("　", "")
            if (surface.isNotEmpty() && JapaneseScript.containsHan(surface) &&
                surface.none { it == '<' || it == '\n' } && JapaneseScript.isReading(reading)) {
                val entry = JapaneseReadingEntry(surface, reading)
                counts[entry] = (counts[entry] ?: 0) + 1
            }
        }
        // Longest surface first for greedy matching; common reading wins a tied surface.
        return counts.entries.sortedWith(
            compareByDescending<Map.Entry<JapaneseReadingEntry, Int>> { it.key.surface.length }
                .thenByDescending { it.value }
        ).map { it.key }
    }

    private fun clean(value: String): String {
        val withoutTags = value.replace(Regex("<[^>]+>"), "")
        val named = withoutTags
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
        return Regex("&#(x?[0-9a-fA-F]+);").replace(named) { match ->
            val raw = match.groupValues[1]
            val code = if (raw.startsWith("x", ignoreCase = true)) raw.drop(1).toIntOrNull(16)
            else raw.toIntOrNull()
            code?.let { String(Character.toChars(it)) } ?: match.value
        }
    }
}
