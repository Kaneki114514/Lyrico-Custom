package com.lonx.lyrico.ui.screens.ttmlstudio

import android.content.Context
import com.lonx.lyrico.domain.ttmlstudio.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient
import org.koin.core.context.GlobalContext

/** Owned by one editor composition. All work runs in the caller's job. */
internal class EditorSession(
    private val context: Context,
    private val title: String?,
    private val artist: String?,
    private val bytes: ByteArray?,
    private val customLookup: (suspend (List<String>) -> UtaTenLookup)?,
) {
    private val client by lazy { runCatching { GlobalContext.get().get<OkHttpClient>() }.getOrNull() ?: OkHttpClient() }
    private val memo = StudioMemo()
    private val lock = Mutex()
    private val covers = FusionPipeline.Resources()
    private val lookups = StudioCache<Query, UtaTenLookup>(2)
    private data class Query(val title: String, val artist: String, val lines: List<String>, val url: String?)
    private var last: Pair<TtmlStudioRequest, TtmlStudioResult>? = null
    private var base: Pair<String, TtmlStudioResult>? = null

    suspend fun convert(request: TtmlStudioRequest): TtmlStudioResult = lock.withLock {
        last?.let { (key, value) ->
            if (key.onlineReadings === request.onlineReadings && key == request) return@withLock value
        }
        val value = StudioWork.compute { TtmlStudioEngine.convert(request, memo) }
        if (value.report.canExport) last = request to value
        value
    }

    suspend fun initial(raw: String): TtmlStudioResult {
        base?.takeIf { it.first == raw }?.let { return it.second }
        val parsed = convert(TtmlStudioRequest(raw, title, artist, applyColors = false))
        val runs = parsed.previewLines.asSequence().flatMap { it.runs.asSequence() }
        val foreground = runs.firstNotNullOfOrNull { normalizeHex(it.color) }
        val glow = runs.firstNotNullOfOrNull { normalizeHex(it.noteColor) }
        val result = if (foreground == null) parsed else parsed.copy(palette = parsed.palette.copy(
            foregroundHex = foreground, glowHex = glow ?: foreground, source = TtmlColorSource.MANUAL))
        if (result.report.canExport) base = raw to result
        return result
    }

    suspend fun edit(raw: String, row: TtmlPreviewLine, original: String, translation: String): String {
        val baseline = initial(raw)
        require(baseline.report.canExport) { "原文件检查未通过" }
        return StudioWork.compute { StudioDraft.edit(baseline.outputTtml, row, original, translation) }
    }

    suspend fun artwork() = StudioWork.compute { covers.artwork { runCatching { decodeCoverForTtmlStudio(bytes) }.getOrNull() } }
    suspend fun palette(cover: CoverImage?) = lock.withLock {
        StudioWork.compute { memo.palette(TtmlStudioRequest("", cover = cover)).first }
    }

    suspend fun lookup(rows: List<TtmlPreviewLine>, name: String, singer: String,
                       refresh: Boolean, url: String? = null): UtaTenLookup {
        val song = StudioSong(title, artist, rows)
        if (!song.needsReadings && url == null) return UtaTenLookup()
        val key = Query(name, singer, song.original, url)
        return try {
            lookups.get(key, { it.successful }, refresh) {
                val primary = when {
                    url != null -> StudioWork.request { UtaTenFurigana.lookupUrl(url, client, name, singer) }
                    customLookup != null -> return@get customLookup.invoke(song.sung)
                    else -> StudioWork.request { UtaTenFurigana.lookup(name, singer, client, song.sung, song.original) }
                }
                currentCoroutineContext().ensureActive()
                var found = primary
                if (!found.successful && url != null) {
                    found = lookupUtaTenFromUrlWithWebView(context, url, name, singer) ?: primary
                } else if (!found.successful && name.isNotBlank() && singer.isNotBlank()) {
                    found = lookupUtaTenWithWebView(context, name, singer, song.sung, song.original) ?: primary
                }
                if (url != null) UtaTenFurigana.verify(found, song.sung)
                else found
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            UtaTenLookup(error = "读音搜索失败，可稍后重试")
        }
    }

    fun overrides(drafts: Map<String, String>, automatic: Map<String, String>) =
        drafts.filter { (id, text) -> text.isNotBlank() && text.trim() != automatic[id].orEmpty() }
            .mapValues { it.value.trim() }

    suspend fun output(result: TtmlStudioResult, tracks: StudioTracks) =
        StudioWork.compute { result.copy(outputTtml = tracks.output(result.outputTtml)) }
}


// Kept by the parent editing screen, never shared across songs or written to the audio file.
internal class StudioResume {
    var saved: Snapshot? = null
    data class Snapshot(
        val input: String, val working: String, val result: TtmlStudioResult,
        val lookup: UtaTenLookup?, val cover: CoverImage?, val colored: Boolean,
        val originalPalette: LyricColorPalette?, val foreground: String, val glow: String,
        val drafts: Map<String, String>, val automatic: Map<String, String>,
        val offline: Boolean, val selected: String?, val original: String, val translation: String,
    )
}
