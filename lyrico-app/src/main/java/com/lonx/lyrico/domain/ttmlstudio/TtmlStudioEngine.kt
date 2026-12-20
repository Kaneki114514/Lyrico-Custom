package com.lonx.lyrico.domain.ttmlstudio

import com.lonx.lyrico.data.lyrics.LyricsFormat
import com.lonx.lyrico.domain.lyrics.LyricsFormatConverter
import com.lonx.lyrico.domain.lyrics.LyricsParser
import com.lonx.lyrico.domain.lyrics.LyricsProcessingResult
import com.lonx.lyrico.domain.lyrics.document.TtmlXml
import kotlinx.coroutines.CancellationException
import com.lonx.lyrico.domain.ttmlstudio.StudioReview.sortChecks

/**
 * One-stop conversion pipeline. TTML is edited in place on a DOM; other supported formats first
 * use Lyrico's existing format converter and then enter the same loss-aware DOM stage.
 */
object TtmlStudioEngine {
    fun convert(request: TtmlStudioRequest): TtmlStudioResult = convert(request, null)

    internal fun convert(request: TtmlStudioRequest, memo: StudioMemo?): TtmlStudioResult {
        val (palette, paletteChecks) = memo?.palette(request) ?: StudioPalette.resolvePalette(request)
        if (request.rawLyrics.isBlank()) {
            return failure(
                palette,
                "raw 歌词为空，无法解析或转换",
                TtmlTimePrecision.UNKNOWN,
            ).let { it.copy(report = TtmlStudioReport(sortChecks(paletteChecks + it.report.checks))) }
        }
        val sourceFormat = LyricsParser.detectFormat(request.rawLyrics)
            ?: return failure(palette, "无法识别歌词格式；支持普通/增强/逐字 LRC 与 TTML", TtmlTimePrecision.UNKNOWN)
                .let { it.copy(report = TtmlStudioReport(sortChecks(paletteChecks + it.report.checks))) }
        return try {
            convertDetected(request, sourceFormat, palette, paletteChecks, memo)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            failure(palette, "转换失败：${error.javaClass.simpleName}: ${error.message.orEmpty().take(240)}", TtmlTimePrecision.UNKNOWN)
                .let { it.copy(report = TtmlStudioReport(sortChecks(paletteChecks + it.report.checks))) }
        }
    }

    private fun convertDetected(
        request: TtmlStudioRequest,
        sourceFormat: LyricsFormat,
        palette: LyricColorPalette,
        paletteChecks: List<TtmlQualityCheck>,
        memo: StudioMemo?,
    ): TtmlStudioResult {
        val formatNote: String
        val baseTtml: String
        when (sourceFormat) {
            LyricsFormat.TTML -> {
                baseTtml = request.rawLyrics
                formatNote = "直接编辑原始 TTML DOM，保留原有节点、属性与时间字符串"
            }
            LyricsFormat.PLAIN_LRC,
            LyricsFormat.VERBATIM_LRC,
            LyricsFormat.ENHANCED_LRC,
            -> {
                val converted = LyricsFormatConverter.convert(request.rawLyrics, LyricsFormat.TTML)
                baseTtml = when (converted) {
                    is LyricsProcessingResult.Changed -> converted.text
                    LyricsProcessingResult.Unchanged -> request.rawLyrics
                    else -> return failure(
                        palette,
                        "现有转换器无法把 ${sourceFormat.name} 转为 TTML（$converted）",
                        TtmlTimePrecision.UNKNOWN,
                    ).let { it.copy(report = TtmlStudioReport(sortChecks(paletteChecks + it.report.checks))) }
                }
                formatNote = buildString {
                    append("由现有 LyricsFormatConverter 转为 TTML，再仅做 Ruby/颜色/样式 DOM 编辑")
                    if (sourceFormat == LyricsFormat.PLAIN_LRC) {
                        append("；源仅逐行时间，未伪造逐字时间轴")
                    }
                }
            }
        }
        val editedDocument = TtmlXml.parse(baseTtml)
        val guard = memo?.guard(baseTtml, editedDocument) ?: TtmlStudioValidator.capture(editedDocument)
        val isStrictTtml = sourceFormat == LyricsFormat.TTML
        val precision = if (TtmlStudioValidator.hasWordLevelTiming(editedDocument)) {
            TtmlTimePrecision.WORD_LEVEL
        } else {
            TtmlTimePrecision.LINE_LEVEL
        }
        val outcome = TtmlDomEditor.upgradeAndColor(
            document = editedDocument,
            strictTtmlSource = isStrictTtml,
            title = request.title,
            artist = request.artist,
            palette = palette,
            readingOverrides = request.readingOverrides,
            onlineReadings = request.onlineReadings,
            bestEffortReadings = request.bestEffortReadings,
            offlineReadingsEnabled = request.offlineReadingsEnabled,
            applyColors = request.applyColors,
            memo = memo,
        )
        StudioWork.checkpoint()
        val output = TtmlXml.write(editedDocument)
        return StudioReview.finish(request, sourceFormat, formatNote, precision, palette,
            paletteChecks, guard, outcome, output)
    }

    private fun failure(palette: LyricColorPalette, message: String, precision: TtmlTimePrecision): TtmlStudioResult {
        val check = TtmlQualityCheck(TtmlQaCategory.XML_SYNTAX, TtmlQaStatus.FAIL, "STUDIO_ERROR", "无法生成 TTML", message)
        return TtmlStudioResult(
            sourceFormat = null,
            outputTtml = "",
            palette = palette,
            readings = emptyList(),
            previewLines = emptyList(),
            report = TtmlStudioReport(listOf(check, StudioPalette.contrastCheck(palette))),
            timePrecision = precision,
            rubyCount = 0,
            unresolvedCount = 0,
            explicitColorNodeCount = 0,
            sourceFormatNote = "转换未完成",
        )
    }
}
