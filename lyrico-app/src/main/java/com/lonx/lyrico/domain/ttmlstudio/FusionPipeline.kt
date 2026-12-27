package com.lonx.lyrico.domain.ttmlstudio

import kotlinx.coroutines.*
import okhttp3.OkHttpClient

/** Apply one policy to the merged document, keeping diagnostics separate from the draft. */
internal object FusionPipeline {
    data class Result(val xml: String, val pending: List<TtmlPreviewLine>, val message: String?)
    class Resources {
        private var cover: CoverImage? = null
        @Synchronized
        fun artwork(decode: () -> CoverImage?) = cover ?: decode()?.also { cover = it }
        private data class Key(val title: String, val artist: String, val lines: List<String>)
        private val readings = StudioCache<Key, UtaTenLookup>(1)

        suspend fun lookup(title: String, artist: String, lines: List<String>, load: () -> UtaTenLookup) =
            readings.get(Key(title, artist, lines), { it.successful }) {
                try { load() } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    UtaTenLookup(error = "假名来源暂不可用")
                }
            }
    }

    /** Single and batch work share the lookup and conversion. Batch has a
     * stricter acceptance policy because a user is not reviewing each draft. */
    suspend fun annotate(xml: String, song: StudioSong, client: OkHttpClient, cover: CoverImage?,
                         tracks: StudioTracks, resources: Resources,
                         checkLookup: (UtaTenLookup) -> Unit = {}): Pair<TtmlStudioResult, UtaTenLookup?> {
        val title = song.title.orEmpty()
        val artist = song.artist.orEmpty()
        val lookup = if (song.needsReadings && !tracks.translationOnly) StudioWork.request {
            resources.lookup(title, artist, song.original) {
                UtaTenFurigana.lookup(title, artist, client, song.sung, song.original)
            }
        } else null
        currentCoroutineContext().ensureActive()
        lookup?.let(checkLookup)
        val result = StudioWork.compute {
            TtmlStudioEngine.convert(TtmlStudioRequest(xml, title, artist, cover,
                onlineReadings = lookup?.entries.orEmpty(), offlineReadingsEnabled = lookup?.successful == false, applyColors = cover != null))
        }
        return result to lookup
    }

    suspend fun finish(preview: LyricFusion.Preview, title: String, artist: String, client: OkHttpClient,
        cover: CoverImage?, tracks: StudioTracks, resources: Resources = Resources()): Result {
        val song = StudioSong(title, artist, preview.lines)
        val (annotated, lookup) = annotate(preview.xml, song, client, cover, tracks, resources)
        require(annotated.report.canExport) { annotated.report.blockers.firstOrNull()?.title ?: "歌词校验失败" }
        val missing = annotated.readings.filter { !it.resolved }.map { it.lineKey }.toSet()
        val pending = if (lookup?.successful == true) annotated.previewLines.filter { it.lineKey in missing } else emptyList()
        return Result(StudioWork.compute { tracks.output(annotated.outputTtml) }, pending, lookup?.error)
    }
}
