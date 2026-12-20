package com.lonx.lyrico.domain.ttmlstudio

import kotlinx.coroutines.*
import okhttp3.OkHttpClient

/** Apply one policy to the merged document, keeping diagnostics separate from the draft. */
internal object FusionPipeline {
    data class Result(val xml: String, val pending: List<TtmlPreviewLine>, val message: String?)
    class Resources {
        private var cover: CoverImage? = null
        fun artwork(decode: () -> CoverImage?) = cover ?: decode()?.also { cover = it }
        private val mutex = kotlinx.coroutines.sync.Mutex()
        private var cached: Pair<List<String>, UtaTenLookup>? = null
        suspend fun lookup(lines: List<String>, load: () -> UtaTenLookup): UtaTenLookup {
            mutex.lock()
            try {
                cached?.takeIf { it.first == lines }?.let { return it.second }
                val result = try { load() } catch (e: Exception) {
                    currentCoroutineContext().ensureActive()
                    UtaTenLookup(error = "假名来源暂不可用")
                }
                if (result.successful) cached = lines to result
                return result
            } finally { mutex.unlock() }
        }
    }
    suspend fun finish(preview: LyricFusion.Preview, title: String, artist: String, client: OkHttpClient,
        cover: CoverImage?, tracks: StudioTracks, resources: Resources = Resources()): Result {
        val all = preview.lines.map { it.original }
        val sung = all.filterIndexed { i, line -> !TtmlDomEditor.isNonSungLine(line, title, artist, i) }
        val japanese = TtmlDomEditor.hasJapaneseVocals(all, title, artist) && sung.any(JapaneseScript::hasRubyBase)
        val lookup = if (japanese && !tracks.translationOnly) withContext(Dispatchers.IO) {
            resources.lookup(all) { ReadingSources.lookup(title, artist, client, sung, all) }
        } else null
        currentCoroutineContext().ensureActive()
        val annotated = TtmlStudioEngine.convert(TtmlStudioRequest(preview.xml, title, artist, cover,
            onlineReadings = lookup?.entries.orEmpty(), applyColors = cover != null))
        require(annotated.report.canExport) { annotated.report.blockers.firstOrNull()?.title ?: "歌词校验失败" }
        val missing = annotated.readings.filter { !it.resolved }.map { it.lineKey }.toSet()
        val pending = if (lookup?.successful == true) annotated.previewLines.filter { it.lineKey in missing } else emptyList()
        return Result(tracks.output(annotated.outputTtml), pending, lookup?.error)
    }
}
