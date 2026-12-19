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
        kanaLine: String? = null,
    ): RubyResolution {
        val automaticByPosition = mutableMapOf<Int, String>()
        val reference = kanaLine?.let { alignKanaLine(lineText, it) }.orEmpty()
        val wordAt = mutableMapOf<Int, Pair<Int, JapaneseReadingEntry>>()
        val boundaries = mutableMapOf<Int, String>()
        val entries = onlineEntries.filter { it.surface.isNotEmpty() }.groupBy { it.surface.first() }
        val local = (onlineEntries as? UtaTenPageReadings)?.lineMatches(lineText).orEmpty()
        val ambiguous = onlineEntries.groupBy { it.surface }
            .filterValues { options -> options.map { it.reading }.distinct().size > 1 }.keys
        var cursor = 0
        while (cursor < lineText.length) {
            val matches = if (onlineEntries is UtaTenPageReadings) listOfNotNull(local[cursor])
                else entries[lineText[cursor]].orEmpty()
                .filterNot { it.surface in ambiguous }
                .filter { lineText.startsWith(it.surface, cursor) }
                .sortedByDescending { it.surface.length }
            var advance = 1
            for (entry in matches) {
                val exact = alignEntry(entry)
                val parts = exact ?: partitionForDisplay(entry.surface, entry.reading) ?: continue
                parts.forEachIndexed { offset, reading ->
                    if (reading != null && JapaneseScript.isHan(entry.surface[offset])) {
                        automaticByPosition[cursor + offset] = reading
                        wordAt[cursor + offset] = cursor to entry
                        if (exact == null) boundaries[cursor + offset] = "${entry.surface}（${entry.reading}）"
                    }
                }
                advance = entry.surface.length
                break
            }
            cursor += advance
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
                    ?: partitionForDisplay(leaf.text, leaf.existingReading)
            } else null

            leaf.text.forEachIndexed { charIndex, ch ->
                when {
                    JapaneseScript.isHan(ch) -> {
                        val id = "$leafId:k$charIndex"
                        val pos = leaf.offset + charIndex
                        val online = automaticByPosition[pos]
                        val original = existingSegments?.getOrNull(charIndex)
                            ?: if (leaf.alreadyAnnotated && leaf.text.length == 1)
                                leaf.existingReading?.takeIf(JapaneseScript::isReading) else null
                        val sidecar = reference[pos]
                        val automatic = online ?: sidecar ?: original
                        val conflict = listOfNotNull(online, sidecar, original)
                            .map { it.map(JapaneseScript::hiragana) }.distinct().size > 1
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
                            position = pos,
                            originalReading = original,
                            wordStart = wordAt[pos]?.first ?: -1,
                            word = wordAt[pos]?.second?.surface,
                            review = manual == null && (conflict || online == null && sidecar == null || pos in boundaries),
                            evidence = when {
                                manual != null -> "人工指定"
                                online != null && sidecar != null && !conflict -> "网页与音译一致"
                                online != null -> "UtaTen"
                                sidecar != null -> "文件音译"
                                original != null -> "原有注音 · 未核对"
                                else -> "缺少可靠读音"
                            } + if (manual == null && conflict) listOfNotNull(
                                original?.let { "原注 $it" }, sidecar?.let { "音译 $it" }
                            ).joinToString(" · ", prefix = " · ") else "",

                            displaySplit = if (override == null) boundaries[leaf.offset + charIndex] else null,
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

    // Only trust a kana sidecar when it can be aligned to the entire original line
    // in exactly one way. Literal kana on either side are anchors, never predictions.
    private fun alignKanaLine(line: String, kana: String): Map<Int, String> {
        val letters = line.indices.filter { line[it].isLetterOrDigit() || line[it] == 'ー' }
        val sound = kana.filter { it.isLetterOrDigit() || it == 'ー' }.map(JapaneseScript::hiragana).joinToString("")
        if (!JapaneseScript.isReading(sound) || letters.isEmpty() || letters.size > 160 || sound.length > 320) return emptyMap()
        if (letters.any { !JapaneseScript.isHan(line[it]) && !JapaneseScript.isKana(line[it]) }) return emptyMap()
        val results = mutableListOf<Map<Int, String>>()
        var budget = 4000
        fun walk(i: Int, j: Int, readings: Map<Int, String>) {
            if (--budget < 0 || results.size > 1) return
            if (i == letters.size) {
                if (j == sound.length) results.add(readings)
                return
            }
            val ch = line[letters[i]]
            if (JapaneseScript.isKana(ch)) {
                if (sound.getOrNull(j) == JapaneseScript.hiragana(ch)) walk(i + 1, j + 1, readings)
                return
            }
            var end = i + 1
            while (end < letters.size && JapaneseScript.isHan(line[letters[end]])) end++
            val word = (i until end).map { line[letters[it]] }.joinToString("")
            for (stop in j+1..minOf(sound.length, j+word.length*6)) {
                if (end == letters.size && stop != sound.length) continue
                if (end < letters.size && sound.getOrNull(stop) != JapaneseScript.hiragana(line[letters[end]])) continue
                val value = sound.substring(j, stop)
                val pieces = if (word.length == 1) listOf(value) else KanjiFallbackReading.segmentWord(word, value) ?: continue
                walk(end, stop, readings + pieces.indices.associate { letters[i+it] to pieces[it] })
            }
        }
        walk(0, 0, emptyMap())
        return if (budget > 0) results.singleOrNull().orEmpty() else emptyMap()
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
                    val anchor = surface.substring(index).takeWhile(JapaneseScript::isKana)
                    val found = (readingOffset + 1..reading.length - anchor.length).firstOrNull { pos ->
                        anchor.indices.all { JapaneseScript.hiragana(reading[pos + it]) == JapaneseScript.hiragana(anchor[it]) }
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
                if (readingOffset >= reading.length || JapaneseScript.hiragana(reading[readingOffset]) != anchor) return null
                readingOffset++
                index++
            } else {
                return null
            }
        }
        return result.takeIf { readingOffset == reading.length }
    }

    // A jukujikun has no authoritative per-character split. Only distribute the supplied
    // kana for timed display. Never synthesize, drop or repeat a sound.
    private fun partitionForDisplay(surface: String, reading: String): List<String>? {
        if (surface.length < 2 || !surface.all(JapaneseScript::isHan) ||
            !JapaneseScript.isReading(reading)) return null
        val cuts = reading.indices.filter { it == 0 || reading[it] !in "ゃゅょぁぃぅぇぉゎャュョァィゥェォヮー" }
        if (cuts.size < surface.length) return null
        val edges = (0 until surface.length).map { cuts[it * cuts.size / surface.length] } + reading.length
        return edges.zipWithNext { start, end -> reading.substring(start, end) }
    }
}
