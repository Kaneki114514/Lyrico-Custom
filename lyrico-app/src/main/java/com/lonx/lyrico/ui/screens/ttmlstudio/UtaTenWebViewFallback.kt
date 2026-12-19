package com.lonx.lyrico.ui.screens.ttmlstudio

import android.annotation.SuppressLint
import android.content.Context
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
): UtaTenLookup? {
    for (url in UtaTenFurigana.candidateUrls(title, artist)) {
        val html = withTimeoutOrNull(20_000) { loadPublicHtml(context, url) } ?: continue
        val entries = UtaTenFurigana.entriesFromHtml(html)
        if (entries.isNotEmpty()) return UtaTenLookup(entries, url, url)
    }
    return null
}

internal suspend fun lookupUtaTenFromUrlWithWebView(context: Context, url: String): UtaTenLookup? {
    val html = withTimeoutOrNull(20_000) { loadPublicHtml(context, url) } ?: return null
    val entries = UtaTenFurigana.entriesFromHtml(html)
    return if (entries.isEmpty()) null else UtaTenLookup(entries, url, url)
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
