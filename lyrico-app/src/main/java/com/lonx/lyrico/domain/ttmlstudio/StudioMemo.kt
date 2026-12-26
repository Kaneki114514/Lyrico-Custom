package com.lonx.lyrico.domain.ttmlstudio

/** Mutable only inside one serialized editor session. Never retains a live DOM. */
internal class StudioMemo {
    private var input: String? = null
    private var original: TtmlStudioValidator.SourceGuard? = null

    fun guard(xml: String, document: org.w3c.dom.Document): TtmlStudioValidator.SourceGuard {
        if (input == xml) return requireNotNull(original)
        val next = TtmlStudioValidator.capture(document)
        input = xml
        original = next
        return next
    }

    private var source: List<JapaneseReadingEntry>? = null
    private var vocals: List<String> = emptyList()
    private var page: UtaTenPageReadings? = null
    private var offsets = emptyMap<Int, Int>()
    private var coverRequest: TtmlStudioRequest? = null
    private var colors: Pair<LyricColorPalette, List<TtmlQualityCheck>>? = null

    private data class Row(val text: String, val leaves: List<RubyLeaf>, val kana: String?,
        val offline: Boolean, val bestEffort: Boolean, val overrides: Map<String, String>, val start: Int?)
    private val rows = mutableMapOf<String, Pair<Row, RubyResolution>>()
    private var edits = emptyMap<String, Map<String, String>>()

    fun palette(request: TtmlStudioRequest): Pair<LyricColorPalette, List<TtmlQualityCheck>> {
        val key = TtmlStudioRequest("", cover = request.cover, previewBackgroundHex = request.previewBackgroundHex,
            manualForegroundHex = request.manualForegroundHex, manualGlowHex = request.manualGlowHex)
        if (key == coverRequest) return requireNotNull(colors)
        val value = StudioPalette.resolvePalette(key)
        coverRequest = key
        colors = value
        return value
    }

    fun begin(entries: List<JapaneseReadingEntry>, lines: List<String>, overrides: Map<String, String>):
        Pair<UtaTenPageReadings?, Map<Int, Int>> {
        // Two pages with equal distinct words can have different occurrences.
        if (entries !== source || vocals != lines) {
            val next = (entries as? UtaTenPageReadings)?.project(lines)
            val locations = next?.locateLines(lines).orEmpty()
            rows.clear()
            page = next
            offsets = locations
            source = entries
            vocals = lines
        }
        edits = overrides.entries.groupBy { it.key.substringBeforeLast(':').substringBeforeLast(':') }
            .mapValues { (_, items) -> items.associate { it.key to it.value } }
        return page to offsets
    }

    fun resolve(key: String, text: String, leaves: List<RubyLeaf>, kana: String?, start: Int?,
                offline: Boolean, bestEffort: Boolean, calculate: () -> RubyResolution): RubyResolution {
        val row = Row(text, leaves, kana, offline, bestEffort, edits[key].orEmpty(), start)
        rows[key]?.let { if (it.first == row) return it.second }
        return calculate().also { rows[key] = row to it }
    }
}
