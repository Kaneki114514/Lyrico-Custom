package com.lonx.lyrico.domain.ttmlstudio

import com.lonx.lyrico.data.lyrics.LyricsFormat
import com.lonx.lyrico.data.lyrics.LyricsRenderConfig
import com.lonx.lyrico.data.lyrics.LyricsResult
import com.lonx.lyrico.domain.lyrics.LyricsRenderer
import com.lonx.lyrico.domain.ttmlstudio.LyricAlignment.normalize

/** Plugin payloads are decoded here. Sequence alignment only sees normalized TTML. */
internal object FusionRenderer {
    private val filler = Regex("""[／/\\\s]+""")
    fun isTranslation(text: String) = text.isNotBlank() && !filler.matches(text)

    fun translationRows(payload: LyricsResult): List<com.lonx.lyrico.data.lyrics.LyricsLine> {
        fun key(row: com.lonx.lyrico.data.lyrics.LyricsLine) = normalize(row.words.joinToString("") { it.text })
        if (payload.translatedLang.startsWith("ja-Latn", true)) return emptyList()
        val roman = payload.romanization.orEmpty().map(::key).toSet()
        val originals = payload.original.groupBy { it.start }
        val rows = payload.translated.orEmpty().filter { row ->
            val value = key(row)
            value.isNotEmpty() && value !in roman && originals[row.start].orEmpty().none { key(it) == value }
        }
        return rows.groupBy { it.start }.values.map { options ->
            options.firstOrNull { JapaneseScript.containsHan(key(it)) && !JapaneseScript.containsKana(key(it)) }
                ?: options.first()
        }
    }

    // Some plugin versions supply TTML or LRC for timing and a separate structured
    // translation array. Link by explicit ID or a unique timestamp, never by row number.
    private fun restoreSeparateTrack(xml: String, payload: LyricsResult): String {
        if (payload.translated.isNullOrEmpty()) return xml
        val lines = StudioDraft.displayLines(xml)
        val byTime = lines.indices.groupBy { lines[it].startMs }
        val byKey = lines.indices.groupBy { lines[it].lineKey }
        val additions = mutableMapOf<Int, String>()
        for (row in translationRows(payload)) {
            val i = row.linkKey?.let { byKey[it]?.singleOrNull() } ?: byTime[row.start]?.singleOrNull() ?: continue
            val value = row.words.joinToString("") { it.text }.trim()
            if (lines[i].translation.isNullOrBlank() && isTranslation(value) && normalize(value) != normalize(lines[i].original))
                additions[i] = value
        }
        return if (additions.isEmpty()) xml else StudioDraft.merge(xml, additions)
    }

    fun render(payload: LyricsResult, includeTranslation: Boolean, roman: Boolean = false): String {
        val result = if (includeTranslation && payload.rawTtml.isBlank())
            payload.copy(translated = translationRows(payload), romanization = payload.romanization.takeIf { roman }) else payload
        if (result.rawTtml.isNotBlank()) {
            val selected = StudioTracks(roman, includeTranslation, false).output(result.rawTtml)
            if (!includeTranslation) return selected
            return restoreSeparateTrack(StudioDraft.normalizeDonor(selected), result)
        }
        val content = if (includeTranslation && result.original.isEmpty() && !result.translated.isNullOrEmpty())
            result.copy(original = result.translated.orEmpty()) else result
        val rendered = LyricsRenderer.render(content, LyricsRenderConfig(
            format = LyricsFormat.TTML, showRomanization = roman, showTranslation = includeTranslation,
            onlyTranslationIfAvailable = false, removeEmptyLines = false,
        ))
        val xml = if (includeTranslation) restoreSeparateTrack(StudioDraft.normalizeDonor(rendered), result) else rendered
        if (includeTranslation && !result.translated.isNullOrEmpty() && result.original.isNotEmpty()) {
            val expected = result.translated.orEmpty().map { line -> line.words.joinToString("") { it.text }.trim() }
                .filter(::isTranslation)
            require(StudioDraft.translationTexts(xml).filter(::isTranslation).sorted() == expected.sorted()) {
                "插件转换时译文数量或内容改变，已阻止合并"
            }
        }
        return xml
    }
}
