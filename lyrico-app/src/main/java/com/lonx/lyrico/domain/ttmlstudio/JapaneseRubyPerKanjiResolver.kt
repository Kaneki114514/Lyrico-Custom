package com.lonx.lyrico.domain.ttmlstudio

/**
 * Creates one editable candidate for every kanji in each timed leaf. KANJIDIC2 is used only to
 * partition a reading already supplied by UtaTen (or already present in source TTML).
 */
internal object JapaneseRubyPerKanjiResolver {
    fun resolve(
        lineKey: String,
        lineText: String,
        leaves: List<RubyLeaf>,
        overrides: Map<String, String>,
        onlineEntries: List<JapaneseReadingEntry> = emptyList(),
        bestEffortFallback: Boolean = false,
        useOfflineLexicon: Boolean = false,
    ): RubyResolution {
        val automaticByPosition = mutableMapOf<Int, String>()
        var cursor = 0
        while (cursor < lineText.length) {
            val entry = onlineEntries
                .filter { it.surface.isNotEmpty() && lineText.startsWith(it.surface, cursor) }
                .maxByOrNull { it.surface.length }
            if (entry == null) {
                cursor++
                continue
            }
            alignEntry(entry)?.forEachIndexed { offset, reading ->
                if (reading != null && JapaneseScript.isHan(entry.surface[offset])) {
                    automaticByPosition[cursor + offset] = reading
                }
            }
            cursor += entry.surface.length
        }

        val candidates = mutableListOf<TtmlReadingCandidate>()
        val readingByLeaf = linkedMapOf<String, String>()
        leaves.forEachIndexed { leafIndex, leaf ->
            if (!JapaneseScript.containsHan(leaf.text)) return@forEachIndexed
            val leafId = "$lineKey:$leafIndex"
            val outputReading = StringBuilder()
            var complete = true
            val existingSegments = if (leaf.alreadyAnnotated && leaf.existingReading != null &&
                leaf.text.all(JapaneseScript::isHan)) {
                KanjiFallbackReading.segmentWord(leaf.text, leaf.existingReading)
            } else null

            leaf.text.forEachIndexed { charIndex, ch ->
                when {
                    JapaneseScript.isHan(ch) -> {
                        val id = "$leafId:k$charIndex"
                        val automatic = automaticByPosition[leaf.offset + charIndex]
                            ?: existingSegments?.getOrNull(charIndex)
                            ?: if (leaf.alreadyAnnotated && leaf.text.count(JapaneseScript::isHan) == 1) {
                                leaf.existingReading?.takeIf(JapaneseScript::isReading)
                            } else null
                        val override = overrides[id]?.trim()
                        val manual = override?.takeIf(JapaneseScript::isReading)
                        val reading = if (override != null) manual else automatic
                        candidates += TtmlReadingCandidate(
                            id = id,
                            lineKey = lineKey,
                            leafIndex = leafIndex,
                            base = ch.toString(),
                            reading = reading,
                            resolved = reading != null,
                            manual = manual != null,
                            bestEffortGuess = false,
                            reason = when {
                                override != null && manual == null -> "手动读音必须仅包含假名"
                                reading == null -> "UtaTen 未提供此汉字的可分配读音，请单独填写"
                                else -> null
                            },
                            sourceLeafId = leafId,
                        )
                        if (reading == null) complete = false else outputReading.append(reading)
                    }
                    JapaneseScript.isKana(ch) -> outputReading.append(JapaneseScript.hiragana(ch))
                    else -> Unit
                }
            }
            if (complete && outputReading.isNotEmpty() && JapaneseScript.isReading(outputReading.toString())) {
                readingByLeaf[leafId] = outputReading.toString()
            }
        }
        return RubyResolution(candidates, readingByLeaf)
    }

    /**
     * Aligns a site-supplied word reading to kanji positions using kana anchors. This never
     * generates a pronunciation; it only partitions the supplied reading into character pieces.
     */
    private fun alignEntry(entry: JapaneseReadingEntry): List<String?>? {
        val surface = entry.surface
        val reading = entry.reading
        if (surface.isEmpty() || !JapaneseScript.isReading(reading)) return null
        entry.segments?.let { segments ->
            if (segments.size == surface.length && segments.joinToString("") == reading &&
                segments.all { JapaneseScript.isReading(it) }) return segments
        }

        val result = MutableList<String?>(surface.length) { null }
        var readingOffset = 0
        var index = 0
        while (index < surface.length) {
            if (JapaneseScript.isHan(surface[index])) {
                val start = index
                while (index < surface.length && JapaneseScript.isHan(surface[index])) index++
                val runSurface = surface.substring(start, index)
                val runReading: String
                if (index < surface.length && JapaneseScript.isKana(surface[index])) {
                    val anchor = JapaneseScript.hiragana(surface[index])
                    val found = (readingOffset until reading.length).firstOrNull {
                        JapaneseScript.hiragana(reading[it]) == anchor
                    } ?: return null
                    runReading = reading.substring(readingOffset, found)
                    readingOffset = found
                } else {
                    runReading = reading.substring(readingOffset)
                    readingOffset = reading.length
                }
                if (runReading.isEmpty()) return null
                val pieces = if (runSurface.length == 1) listOf(runReading)
                    else KanjiFallbackReading.segmentWord(runSurface, runReading) ?: return null
                if (pieces.size != runSurface.length) return null
                pieces.forEachIndexed { offset, piece -> result[start + offset] = piece }
            } else if (JapaneseScript.isKana(surface[index])) {
                val anchor = JapaneseScript.hiragana(surface[index])
                val found = (readingOffset until reading.length).firstOrNull {
                    JapaneseScript.hiragana(reading[it]) == anchor
                } ?: return null
                readingOffset = found + 1
                index++
            } else {
                return null
            }
        }
        return result.takeIf { readingOffset == reading.length }
    }
}
