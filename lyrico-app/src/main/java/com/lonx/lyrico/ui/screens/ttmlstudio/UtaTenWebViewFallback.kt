package com.lonx.lyrico.ui.screens.ttmlstudio

import android.annotation.SuppressLint
import android.content.Context
import com.lonx.lyrico.domain.ttmlstudio.StudioWork
import android.webkit.WebView
import android.webkit.WebViewClient
import com.lonx.lyrico.domain.ttmlstudio.UtaTenFurigana
import com.lonx.lyrico.domain.ttmlstudio.UtaTenLookup
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONTokener
import kotlin.coroutines.resume

/**
 * Last-resort Android fallback when OkHttp is rejected by a carrier/WAF but the system browser can
 * open UtaTen (the user's screenshot proved Chrome could). Loads the same public page in an
 * unattached, sandboxed WebView, reads its rendered HTML, and destroys it immediately. No JS bridge
 * or credential is exposed.
 */
internal suspend fun lookupUtaTenWithWebView(
    context: Context,
    title: String,
    artist: String,
    lines: List<String> = emptyList(),
    metadataLines: List<String> = emptyList(),
): UtaTenLookup? = withTimeoutOrNull(24_000) {
    val visited = mutableSetOf<String>()
    for (url in UtaTenFurigana.firstPages(title, artist)) {
        if (!visited.add(url)) continue
        val page = withTimeoutOrNull(6_000) { loadPublicHtml(context, url) } ?: continue
        val found = StudioWork.compute { UtaTenFurigana.verify(UtaTenFurigana.pageLookup(page, url, url, title, artist), lines) }
        if (found.successful) return@withTimeoutOrNull found
    }
    for (search in UtaTenFurigana.advancedSearchUrls(title, artist, lines, metadataLines).take(5)) {
        val html = withTimeoutOrNull(6_000) { loadPublicHtml(context, search) } ?: continue
        for (url in StudioWork.compute { UtaTenFurigana.lyricUrlsFromSearchHtml(html, title, artist).take(2) }) {
            if (!visited.add(url)) continue
            val page = withTimeoutOrNull(6_000) { loadPublicHtml(context, url) } ?: continue
            val found = StudioWork.compute { UtaTenFurigana.verify(UtaTenFurigana.pageLookup(page, url, search, title, artist), lines) }
            if (found.successful) return@withTimeoutOrNull found
        }
    }
    null
}

internal suspend fun lookupUtaTenFromUrlWithWebView(context: Context, url: String, title: String = "", artist: String = ""): UtaTenLookup? {
    val uri = runCatching { java.net.URI(url) }.getOrNull() ?: return null
    if (uri.scheme != "https" || uri.host !in setOf("utaten.com", "happy.utaten.com") ||
        uri.userInfo != null || uri.port !in setOf(-1, 443) || !uri.path.orEmpty().matches(Regex("/lyric/[a-zA-Z0-9]+/?"))) return null
    val html = withTimeoutOrNull(9_000) { loadPublicHtml(context, url) } ?: return null
    return StudioWork.compute { UtaTenFurigana.pageLookup(html, url, url, title, artist) }
}

@SuppressLint("SetJavaScriptEnabled")
private suspend fun loadPublicHtml(context: Context, url: String): String? =
    suspendCancellableCoroutine { continuation ->
        val web = WebView(context)
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = false
        web.settings.allowFileAccess = false
        web.settings.allowContentAccess = false
        web.settings.javaScriptCanOpenWindowsAutomatically = false
        var completed = false
        fun finish(value: String?) {
            if (completed) return
            completed = true
            runCatching { web.destroy() }
            if (continuation.isActive) continuation.resume(value)
        }
        web.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, loadedUrl: String) {
                view.evaluateJavascript("document.documentElement.outerHTML") { encoded ->
                    val html = runCatching { (JSONTokener(encoded).nextValue() as? String) }.getOrNull()
                    finish(html)
                }
            }
        }
        continuation.invokeOnCancellation {
            completed = true
            runCatching { web.destroy() }
        }
        runCatching { web.loadUrl(url) }.onFailure { finish(null) }
    }
