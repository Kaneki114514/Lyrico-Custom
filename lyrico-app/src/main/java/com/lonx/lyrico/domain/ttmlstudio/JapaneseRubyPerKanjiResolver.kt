package com.lonx.lyrico.domain.ttmlstudio

/**
 * Creates one editable candidate for every kanji in each timed leaf. UtaTen word readings are
 * partitioned with the bundled KANJIDIC2 alignment helper only after UtaTen supplied the word
 * reading; no standalone/offline pronunciation is ever invented here.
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
            val pieces = entry.segments ?: if (entry.surface.all(JapaneseScript::isHan)) {
                KanjiFallbackReading.segmentWord(entry.surface, entry.reading)
            } else {
                null
            }
            if (pieces != null && pieces.size == entry.surface.length &&
                pieces.joinToString("") == entry.reading) {
                pieces.forEachIndexed { offset, reading ->
                    automaticByPosition[cursor + offset] = reading
                }
            } else if (entry.surface.length == 1 && JapaneseScript.isHan(entry.surface[0])) {
                automaticByPosition[cursor] = entry.reading
            }
            cursor += entry.surface.length
        }

        val candidates = mutableListOf<TtmlReadingCandidate>()
        val readingByLeaf = linkedMapOf<String, String>()
        leaves.forEachIndexed { leafIndex, leaf ->
            if (!JapaneseScript.containsHan(leaf.text)) return@forEachIndexed
            val leafId = "$lineKey:$leafIndex"
            val pieces = StringBuilder()
            var complete = true
            val existingSegments = if (leaf.alreadyAnnotated && leaf.existingReading != null &&
                leaf.text.all(JapaneseScript::isHan)) {
                KanjiFallbackReading.segmentWord(leaf.text, leaf.existingReading)
            } else null
            leaf.text.forEachIndexed { charIndex, ch ->
                if (JapaneseScript.isHan(ch)) {
                    val id = "$leafId:k$charIndex"
                    val automatic = automaticByPosition[leaf.offset + charIndex]
                        ?: existingSegments?.getOrNull(charIndex)
                        ?: if (leaf.alreadyAnnotated && leaf.text.count(JapaneseScript::isHan) == 1) {
                            leaf.existingReading?.takeIf(JapaneseScript::isReading)
                        } else null
                    val override = overrides[id]?.trim()
                    val manual = override?.takeIf(JapaneseScript::isReading)
                    val reading = when {
                        override != null -> manual
                        else -> automatic
                    }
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
                    if (reading == null) complete = false else pieces.append(reading)
                } else if (JapaneseScript.isKana(ch)) {
                    pieces.append(JapaneseScript.hiragana(ch))
                } else {
                    // Punctuation/spacing is part of the base, not part of the furigana.
                    Unit
                }
            }
            if (complete && pieces.isNotEmpty() && JapaneseScript.isReading(pieces.toString())) {
                readingByLeaf[leafId] = pieces.toString()
            }
        }
        return RubyResolution(candidates, readingByLeaf)
    }
}
