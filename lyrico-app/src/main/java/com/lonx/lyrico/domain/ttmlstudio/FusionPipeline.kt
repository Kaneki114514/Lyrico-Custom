package com.lonx.lyrico.domain.ttmlstudio

import kotlinx.coroutines.*
import okhttp3.OkHttpClient

/** Apply one policy to the merged document, keeping diagnostics separate from the draft. */
internal object FusionPipeline {
    data class Result(val xml: String, val pending: List<TtmlPreviewLine>, val message: String?)
    suspend fun finish(preview: LyricFusion.Preview, title: String, artist: String, client: OkHttpClient,
        cover: CoverImage?, tracks: StudioTracks): Result {
        val all = preview.lines.map { it.original }
        val sung = all.filterIndexed { i, line -> !TtmlDomEditor.isNonSungLine(line, title, artist, i) }
        val japanese = TtmlDomEditor.hasJapaneseVocals(all, title, artist) && sung.any(JapaneseScript::hasRubyBase)
        val lookup = if (japanese && !tracks.translationOnly) withContext(Dispatchers.IO) {
            ReadingSources.lookup(title, artist, client, sung, all)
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
