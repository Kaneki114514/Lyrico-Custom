package com.lonx.lyrico.domain.ttmlstudio

import com.lonx.lyrico.data.lyrics.LyricsFormat

/** Opaque sRGB pixels (packed ARGB, alpha in the high byte) supplied by the Android image adapter. */
class CoverImage(
    val width: Int,
    val height: Int,
    val pixels: IntArray,
) {
    init {
        require(width > 0 && height > 0) { "Cover dimensions must be positive" }
        require(pixels.size == width * height) { "Cover pixel count does not match its dimensions" }
    }
}

enum class TtmlColorSource { AMLL_COVER, MANUAL, FALLBACK_NO_COVER }

/**
 * Artwork-derived text colours. This is the cover-art mode of the AMLL logic only; it does not
 * claim that a live player backdrop was sampled.
 */
data class LyricColorPalette(
    val foregroundHex: String,
    val glowHex: String,
    val source: TtmlColorSource,
    val dominantHex: String? = null,
    val previewBackgroundHex: String = DEFAULT_PREVIEW_BACKGROUND,
    val foregroundContrast: Double? = null,
    val glowContrast: Double? = null,
) {
    companion object {
        const val DEFAULT_PREVIEW_BACKGROUND = "#242128"
    }
}

data class TtmlReadingCandidate(
    /** Stable within one conversion: line key, timed-leaf ordinal, and kanji offset. */
    val id: String,
    val lineKey: String,
    val leafIndex: Int,
    val base: String,
    val reading: String?,
    val resolved: Boolean,
    val manual: Boolean = false,
    val bestEffortGuess: Boolean = false,
    val reason: String? = null,
    /** Original timed leaf that receives the concatenated per-kanji Ruby reading. */
    val sourceLeafId: String? = null,
    val displaySplit: String? = null,
    val position: Int = -1,
    val evidence: String = "",
    val review: Boolean = false,
    val originalReading: String? = null,
    val word: String? = null,
    val wordStart: Int = -1,
    val coversWholeLeaf: Boolean = false,

)

data class TtmlPreviewRuby(
    val base: String,
    val reading: String,
)

data class PreviewRun(val text: String, val note: String?, val color: String?, val noteColor: String?)

data class TtmlPreviewLine(
    val lineKey: String,
    val original: String,
    val translation: String?,
    val rubies: List<TtmlPreviewRuby>,
    val runs: List<PreviewRun> = emptyList(),
    val startMs: Long? = null,
)

enum class TtmlTimePrecision { WORD_LEVEL, LINE_LEVEL, UNKNOWN }

enum class TtmlQaStatus { PASS, REVIEW, FAIL }

enum class TtmlQaCategory {
    XML_SYNTAX,
    SOURCE_PROTECTION,
    TIMELINE,
    RUBY,
    COLOR,
    PLAYER_COMPATIBILITY,
}

data class TtmlQualityCheck(
    val category: TtmlQaCategory,
    val status: TtmlQaStatus,
    val code: String,
    val title: String,
    val detail: String,
    val locator: String? = null,
)

data class TtmlStudioReport(
    val checks: List<TtmlQualityCheck>,
) {
    val blockers: List<TtmlQualityCheck> get() = checks.filter { it.status == TtmlQaStatus.FAIL }
    val reviews: List<TtmlQualityCheck> get() = checks.filter { it.status == TtmlQaStatus.REVIEW }
    val passes: List<TtmlQualityCheck> get() = checks.filter { it.status == TtmlQaStatus.PASS }
    val canExport: Boolean get() = blockers.isEmpty()
}

data class TtmlStudioResult(
    val sourceFormat: LyricsFormat?,
    val outputTtml: String,
    val palette: LyricColorPalette,
    val readings: List<TtmlReadingCandidate>,
    val previewLines: List<TtmlPreviewLine>,
    val report: TtmlStudioReport,
    val timePrecision: TtmlTimePrecision,
    val rubyCount: Int,
    val unresolvedCount: Int,
    val guessedCount: Int = 0,
    val onlineReadingCount: Int = 0,
    val explicitColorNodeCount: Int,
    val sourceFormatNote: String,
)

data class TtmlStudioRequest(
    val rawLyrics: String,
    val title: String? = null,
    val artist: String? = null,
    val cover: CoverImage? = null,
    val readingOverrides: Map<String, String> = emptyMap(),
    val manualForegroundHex: String? = null,
    val manualGlowHex: String? = null,
    val previewBackgroundHex: String = LyricColorPalette.DEFAULT_PREVIEW_BACKGROUND,
    val onlineReadings: List<JapaneseReadingEntry> = emptyList(),
    val bestEffortReadings: Boolean = false,
    val offlineReadingsEnabled: Boolean = false,
    val applyColors: Boolean = true,
)
