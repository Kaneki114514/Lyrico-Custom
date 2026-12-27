package com.lonx.lyrico.domain.ttmlstudio

import com.lonx.lyrico.data.lyrics.LyricsResult
import com.lonx.lyrico.domain.lyrics.document.TtmlTime
import com.lonx.lyrico.domain.lyrics.document.TtmlXml
import org.w3c.dom.Element

internal fun LyricsResult.timingLabel(): String {
    val lines = original.filter { line -> line.words.any { it.text.isNotBlank() } }
    if (lines.any { line -> line.isWordByWord && line.words.any {
            it.text.isNotBlank() && it.start >= 0 && it.end > it.start
        } }) return "逐字"
    if (lines.any { it.start > 0 || it.end > it.start }) return "逐行"
    if (rawTtml.isNotBlank()) return runCatching { xmlTiming(rawTtml) }.getOrDefault("未确认")
    val lrc = listOf(rawVerbatimLrc, rawEnhancedLrc, rawMultiPersonEnhancedLrc, rawPlainLrc)
        .firstOrNull { it.isNotBlank() }.orEmpty()
    return when {
        Regex("""<\d+:\d{2}[.:]\d+>|\(\d+,[1-9]\d*(?:,\d+)?\)""").containsMatchIn(lrc) -> "逐字"
        Regex("""\[\d+:\d{2}(?:[.:]\d+)?]""").containsMatchIn(lrc) -> "逐行"
        lines.isNotEmpty() || lrc.isNotBlank() -> "纯文本"
        else -> "未确认"
    }
}

private fun xmlTiming(xml: String): String {
    val body = TtmlXml.parse(xml).getElementsByTagNameNS("*", "body").item(0) as? Element ?: return "未确认"
    val rows = body.getElementsByTagNameNS("*", "p")
    var result = "未确认"
    for (i in 0 until rows.length) {
        val row = rows.item(i) as Element
        if (row.textContent.isBlank()) continue
        val begin = TtmlTime.parseMsOrNull(row.getAttribute("begin"))
        val end = TtmlTime.parseMsOrNull(row.getAttribute("end"))
        if (result == "未确认") result = "纯文本"
        if (begin != null) result = "逐行"
        val spans = row.getElementsByTagNameNS("*", "span")
        var first: Long? = null
        for (j in 0 until spans.length) {
            val span = spans.item(j) as Element
            if (span.textContent.isBlank() || span.getElementsByTagNameNS("*", "span").length > 0) continue
            val start = TtmlTime.parseMsOrNull(span.getAttribute("begin")) ?: continue
            val stop = TtmlTime.parseMsOrNull(span.getAttribute("end")) ?: continue
            if (stop <= start) continue
            if ((first != null && first != start) || (begin != null && start > begin) ||
                (end != null && stop < end)) return "逐字"
            first = start
            result = "逐行"
        }
    }
    return result
}
