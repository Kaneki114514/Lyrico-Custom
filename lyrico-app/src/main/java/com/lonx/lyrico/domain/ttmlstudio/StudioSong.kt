package com.lonx.lyrico.domain.ttmlstudio

import com.lonx.lyrico.data.lyrics.LyricsResult
import com.lonx.lyrico.plugin.source.APPLE

/** The same row mask feeds alignment, source verification and reading lookup.
 * Keep the empty entries for alignment so a credit cannot shift a lyric index. */
internal class StudioSong(val title: String?, val artist: String?, lines: List<TtmlPreviewLine>) {
    val original = lines.map { it.original }
    val vocals = original.mapIndexed { i, text ->
        if (lines[i].lineKey.startsWith("QQCredit") || TtmlDomEditor.isNonSungLine(text, title, artist, i)) "" else text
    }
    val sung = vocals.filter(String::isNotBlank)
    val japanese by lazy(LazyThreadSafetyMode.NONE) { TtmlDomEditor.hasJapaneseVocals(original, title, artist) }
    val needsReadings get() = japanese && sung.any(JapaneseScript::hasRubyBase)
    val versionKey by lazy(LazyThreadSafetyMode.NONE) { songKey(sung.joinToString("")) }
}

/** Both entry points materialize plugin results and assemble the protected
 * input before applying the same alignment and editing code. */
internal object StudioAssembly {
    data class Track(val id: String, val xml: String)

    fun render(id: String, payload: LyricsResult, translated: Boolean, roman: Boolean): Track =
        Track(id, FusionDocument.clean(LyricFusion.render(payload, translated, roman), id))

    fun plan(primary: Track?, donor: Track?, fallback: String, title: String, artist: String,
             allowCredits: Boolean, messages: List<String> = emptyList()): LyricFusion.Plan {
        val base = primary?.xml?.takeIf { it.isNotBlank() } ?: fallback
        val combine = allowCredits && primary?.id == APPLE && donor?.id == FusionCandidates.QQ
        val input = if (combine) FusionDocument.withCredits(base, requireNotNull(donor).xml, title, artist) else base
        val usable = donor?.xml?.takeIf { StudioDraft.translationTexts(it).any(LyricFusion::isTranslation) }
        val notices = messages.toMutableList()
        if (donor != null && usable == null) notices += "该版本没有译文"
        if (input != base) notices += if (StudioDraft.displayLines(base).firstOrNull()?.startMs == 0L)
            "已保留 QQ 音乐片头 · 零秒开唱，片头与首句同时开始" else "已保留 QQ 音乐片头"
        else if (combine) notices += "未添加片头，未识别到独立署名或前奏时间不足"
        return LyricFusion.prepare(input, usable, title, artist).copy(notice = notices.joinToString(" · "))
    }
}
