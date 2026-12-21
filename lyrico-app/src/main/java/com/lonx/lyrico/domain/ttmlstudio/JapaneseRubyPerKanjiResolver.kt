package com.lonx.lyrico.domain.ttmlstudio

/**
 * Creates one editable candidate for every kanji in each timed leaf. KANJIDIC2 is used only to
 * partition a reading already supplied by UtaTen (or already present in source TTML).
 */
internal object JapaneseRubyPerKanjiResolver {
    const val SPLIT_LEAF = ":splitLeaf"

    // Pair IDs retain the line and leaf prefix used by StudioMemo.
    private val compounds = mapOf("一人" to "ひとり", "二人" to "ふたり",
        "１人" to "ひとり", "２人" to "ふたり", "1人" to "ひとり", "2人" to "ふたり",
        "今日" to "きょう", "明日" to "あした", "昨日" to "きのう", "大人" to "おとな",
        "今年" to "ことし",
        "梅雨" to "つゆ", "七夕" to "たなばた", "紅葉" to "もみじ")
    fun pairNote(base: String, note: String) = compounds[base] == note && note.isNotEmpty()
    fun resolve(
        lineKey: String,
        lineText: String,
        leaves: List<RubyLeaf>,
        overrides: Map<String, String>,
        onlineEntries: List<JapaneseReadingEntry> = emptyList(),
        bestEffortFallback: Boolean = false,
        useOfflineLexicon: Boolean = false,
        kanaLine: String? = null,
        sourceStart: Int? = null,
    ): RubyResolution {
        val source = (onlineEntries as? UtaTenPageReadings)?.sourceName ?: "UtaTen"
        val automaticByPosition = mutableMapOf<Int, String>()
        val reference = if (kanaLine != null) alignKanaLine(lineText, kanaLine) else emptyMap()
        val offline = mutableMapOf<Int, String>()
        val wordAt = mutableMapOf<Int, Pair<Int, JapaneseReadingEntry>>()
        val timedWords = mutableMapOf<Int, Pair<Int, JapaneseReadingEntry>>()
        val boundaries = mutableMapOf<Int, String>()
        val spellingDifferences = mutableMapOf<Int, String>()
        val flat = if (onlineEntries is UtaTenPageReadings) emptyList() else onlineEntries
        val entries = flat.filter { it.surface.isNotEmpty() }.groupBy { it.surface.first() }
        val local = (onlineEntries as? UtaTenPageReadings)?.lineMatches(lineText, sourceStart).orEmpty()
        val ambiguous = flat.groupBy { it.surface }
            .filterValues { options -> options.map { it.reading }.distinct().size > 1 }.keys
        if (useOfflineLexicon) {
            for ((at, word) in OfflineJapanese.words(lineText)) {
                val parts = alignEntry(word) ?: partitionForDisplay(word.surface, word.reading) ?: continue
                parts.forEachIndexed { i, value -> if (value != null) offline[at + i] = value }
            }
        }
        var cursor = 0
        while (cursor < lineText.length) {
            val matches = if (onlineEntries is UtaTenPageReadings) listOfNotNull(local[cursor])
                else entries[lineText[cursor]].orEmpty()
                .filterNot { it.surface in ambiguous }
                .filter { lineText.startsWith(it.surface, cursor) }
                .sortedByDescending { it.surface.length }
            var advance = 1
            for (entry in matches) {
                // Keep original UTF-16 offsets even when a normalized match spans spaces or punctuation.
                if (onlineEntries is UtaTenPageReadings && entry.surface.any {
                        !it.isLetterOrDigit() && !it.isSurrogate()
                    }) continue
                val indices = if (onlineEntries is UtaTenPageReadings) {
                    (cursor until lineText.length).asSequence().filter {
                        lineText[it].isLetterOrDigit() || lineText[it].isSurrogate()
                    }.take(entry.surface.length).toList()
                } else entry.surface.indices.map { cursor + it }
                if (indices.size != entry.surface.length) continue
                val exact = alignEntry(entry) ?: if (entry.surface.any { it in "ヶヵケ" }) {
                    listOf('か', 'が', 'け').mapNotNull { marker ->
                        alignEntry(entry.copy(surface = entry.surface.map { if (it in "ヶヵケ") marker else it }.joinToString("")))
                    }.distinct().singleOrNull()
                } else null
                val alternate = (onlineEntries as? UtaTenPageReadings)?.alternateSpelling(lineText, cursor)
                if (alternate != null) indices.forEach { spellingDifferences[it] =
                    "网页写作 ${alternate.surface}（${alternate.reading}），本地写作 ${entry.surface} · 请核对整词" }
                val mixed = if (exact == null) SongReadingAlignment.mixedParts(entry) else null
                val parts = exact ?: mixed ?: partitionForDisplay(entry.surface, entry.reading) ?: run {
                    // A reading may have fewer morae than characters but still align
                    // to the actual timed leaves. Never rewrite a timestamp or repeat kana.
                    val stop = cursor + entry.surface.length
                    val group = leaves.filter { it.offset in cursor until stop }
                    val notes = if (group.size >= 2 && entry.surface.all(JapaneseScript::isRubyBase) &&
                        group.joinToString("") { it.text } == entry.surface &&
                        group.first().offset == cursor && group.last().offset + group.last().text.length == stop &&
                        group.all { it.text.isNotEmpty() })
                        partitionForDisplay(entry.surface.take(group.size), entry.reading) else null
                    if (notes != null) {
                        group.forEach { timedWords[it.offset] = cursor to entry }
                        group.forEachIndexed { k, leaf -> automaticByPosition[leaf.offset] = notes[k] }
                        advance = entry.surface.length
                    }
                    indices.forEach { boundaries[it] = "${entry.surface}（${entry.reading}）" }
                    null
                } ?: if (advance > 1) break else continue
                parts.forEachIndexed { offset, reading ->
                    val at = indices[offset]
                    if (reading != null && JapaneseScript.isRubyBase(lineText[at])) {
                        automaticByPosition[at] = reading
                        wordAt[at] = cursor to entry
                        if ((exact == null && !entry.surface.all(JapaneseScript::isRubyBase)) || lineText[at] != entry.surface[offset] || at in spellingDifferences) boundaries[at] = "${entry.surface}（${entry.reading}）"
                    }
                }
                advance = indices.last() - cursor + 1
                break
            }
            if (useOfflineLexicon && cursor !in automaticByPosition && cursor !in boundaries) {
                JapaneseReadingLexicon.findLongestAt(lineText, cursor)?.let { word ->
                    alignEntry(word)?.forEachIndexed { index, part ->
                        if (part != null) offline.putIfAbsent(cursor + index, part)
                    }
                }
            }
            cursor += advance
        }

        val candidates = mutableListOf<TtmlReadingCandidate>()
        val readingByLeaf = linkedMapOf<String, String>()
        leaves.forEachIndexed { leafIndex, leaf ->
            if (!JapaneseScript.hasRubyBase(leaf.text)) return@forEachIndexed
            val leafId = "$lineKey:$leafIndex"
            val hasIndividualEdit = leaf.text.indices.any { "$leafId:k$it" in overrides } ||
                leafId + SPLIT_LEAF in overrides
            val timed = timedWords[leaf.offset]
            if (timed != null && !hasIndividualEdit) {
                val id = "$leafId:word"
                val manual = overrides[id]?.trim()
                val note = manual ?: automaticByPosition.getValue(leaf.offset)
                val valid = JapaneseScript.isReading(note)
                candidates += TtmlReadingCandidate(id, lineKey, leafIndex, leaf.text, note.takeIf { valid },
                    valid, manual = manual != null && valid, sourceLeafId = leafId, position = leaf.offset,
                    wordStart = timed.first, word = timed.second.surface, review = manual == null && source != "UtaTen",
                    evidence = if (manual != null) "人工指定" else source, reason = boundaries[leaf.offset])
                if (valid) readingByLeaf[leafId] = note
                return@forEachIndexed
            }
            // Preserve an authoritative whole-word reading when the original timed leaf
            // already spans the entire word. No invented per-character boundaries.
            val grouped = leaf.text.indices.all { i ->
                val ch = leaf.text[i]
                JapaneseScript.isRubyBase(ch) || JapaneseScript.isSupplementaryHan(leaf.text, i) ||
                    ch.isLowSurrogate() && i > 0 && JapaneseScript.isSupplementaryHan(leaf.text, i - 1) ||
                    ch in "ヶヵケカがか" && i > 0 && i < leaf.text.lastIndex &&
                        JapaneseScript.isRubyBase(leaf.text[i - 1]) && JapaneseScript.isRubyBase(leaf.text[i + 1])
            }
            val stored = leaf.existingReading?.takeIf(JapaneseScript::isReading)
            val mapped = leaf.text.indices.any { leaf.offset + it in automaticByPosition }
            val restoreWord = grouped && !mapped && stored != null && leaf.text.length > 1 &&
                leaf.text.all(JapaneseScript::isRubyBase) && local[leaf.offset] == null &&
                entries[leaf.text.first()].orEmpty().none { it.surface == leaf.text }
            val whole = if (grouped && leaf.text.length > 1 && leaf.text.all(JapaneseScript::isRubyBase) &&
                "$leafId:word" in overrides) JapaneseReadingEntry(leaf.text, overrides.getValue("$leafId:word"))
            else if (restoreWord) JapaneseReadingEntry(leaf.text, requireNotNull(stored))
            else if (grouped) {
                if (onlineEntries is UtaTenPageReadings) local[leaf.offset]?.takeIf { it.surface.length == leaf.text.length }
                else onlineEntries.filter { it.surface == leaf.text }.distinctBy { it.reading }.singleOrNull()
            } else null
            // Preserve per-character editing when the parts reconstruct the supplied word.
            // A word without a reliable split still has one timed base and one complete note.
            val needsWhole = whole != null && ("$leafId:word" in overrides ||
                leaf.text.length > 1 && partitionForDisplay(leaf.text, whole.reading) == null &&
                leaf.text.indices.any { leaf.offset + it !in automaticByPosition })
            if (whole != null && needsWhole && !hasIndividualEdit && JapaneseScript.isReading(whole.reading)) {
                val id = "$leafId:word"
                val override = overrides[id]?.trim()
                val reading = override ?: whole.reading
                val valid = JapaneseScript.isReading(reading)
                candidates += TtmlReadingCandidate(id, lineKey, leafIndex, leaf.text,
                    reading.takeIf { valid }, valid, manual = override != null && valid,
                    sourceLeafId = leafId, position = leaf.offset, evidence = if (override != null) "人工指定" else if (restoreWord) "已保存注音" else source,
                    review = override == null && !restoreWord && (source != "UtaTen" || leaf.offset in spellingDifferences),
                    reason = spellingDifferences[leaf.offset].takeIf { override == null },
                    word = leaf.text, wordStart = leaf.offset)
                if (valid) readingByLeaf[leafId] = reading
                return@forEachIndexed
            }
            val outputReading = StringBuilder()
            var complete = true
            // Saved TTML frequently times a kanji and its okurigana as one base.
            // Extract only the Han portion for editing and keep the original note on reopen.
            val savedEntry = stored?.let { JapaneseReadingEntry(leaf.text, it) }
            val existingSegments = savedEntry?.let { entry ->
                alignEntry(entry) ?: partitionForDisplay(entry.surface, entry.reading)
                    ?: SongReadingAlignment.mixedParts(entry)
            }

            leaf.text.forEachIndexed { charIndex, ch ->
                when {
                    JapaneseScript.isRubyBase(ch) || JapaneseScript.isSupplementaryHan(leaf.text, charIndex) -> {
                        val id = "$leafId:k$charIndex"
                        val pos = leaf.offset + charIndex
                        val online = if (timed != null) null else automaticByPosition[pos]
                        val original = existingSegments?.getOrNull(charIndex)
                            ?: if (leaf.alreadyAnnotated && leaf.text.length == 1)
                                leaf.existingReading?.takeIf(JapaneseScript::isReading) else null
                        val sidecar = reference[pos]
                        val blocked = overrides["${id}Off"] != null
                        val automatic = online ?: original ?: if (blocked) null else sidecar ?: offline[pos]
                        val authoritative = online != null && source == "UtaTen"
                        val conflict = !authoritative && listOfNotNull(online, sidecar, original)
                            .map { it.map(JapaneseScript::hiragana) }.distinct().size > 1
                        val override = overrides[id]?.trim()
                        val manual = override?.takeIf(JapaneseScript::isReading)
                        val reading = if (override != null) manual else automatic
                        candidates += TtmlReadingCandidate(
                            id = id,
                            lineKey = lineKey,
                            leafIndex = leafIndex,
                            base = String(Character.toChars(leaf.text.codePointAt(charIndex))),
                            reading = reading,
                            resolved = reading != null,
                            manual = manual != null,
                            bestEffortGuess = manual == null && online == null && original == null && automatic != null,
                            reason = when {
                                override != null && manual == null -> "手动读音必须仅包含假名"
                                pos in spellingDifferences -> spellingDifferences[pos]
                                pos in boundaries && !authoritative -> "网页整词 ${boundaries[pos]} · 请核对逐字分配"
                                reading == null -> (onlineEntries as? UtaTenPageReadings)?.evidenceAt(lineText, pos)
                                    ?: "未能定位可靠读音，请核对来源或手动填写"
                                else -> null
                            },
                            sourceLeafId = leafId,
                            coversWholeLeaf = leaf.text.all(JapaneseScript::isRubyBase),
                            position = pos,
                            originalReading = original,
                            wordStart = if (hasIndividualEdit) -1 else wordAt[pos]?.first ?: -1,
                            word = if (hasIndividualEdit) null else wordAt[pos]?.second?.surface,
                            review = manual == null && (conflict || pos in spellingDifferences ||
                                !authoritative && (original == null || online != null || onlineEntries.isNotEmpty())),
                            evidence = when {
                                manual != null -> "人工指定"
                                online != null && sidecar != null && !conflict -> "网页与音译一致"
                                online != null -> source
                                blocked && automatic == null -> "此字已停用离线补全"
                                original == null && sidecar != null -> "文件音译 · 待核对"
                                original == null && offline[pos] != null -> "离线词典 · 待核对"
                                original != null -> "已保存注音"
                                else -> "缺少可靠读音"
                            } + if (manual == null && conflict) listOfNotNull(
                                original?.let { "原注 $it" }, sidecar?.let { "音译 $it" }
                            ).joinToString(" · ", prefix = " · ") else "",

                            displaySplit = if (override == null) boundaries[leaf.offset + charIndex] else null,
                        )
                        if (reading == null) complete = false else outputReading.append(reading)
                    }
                    JapaneseScript.isKana(ch) -> Unit
                    else -> Unit
                }
            }
            if (!mapped && stored != null && !hasIndividualEdit) {
                readingByLeaf[leafId] = stored
            } else if (complete && outputReading.isNotEmpty() && JapaneseScript.isReading(outputReading.toString())) {
                readingByLeaf[leafId] = outputReading.toString()
            }
        }
        // Merge for editing only after alignment, so a word can cross two independent clocks.
        val result = mutableListOf<TtmlReadingCandidate>()
        var i = 0
        while (i < candidates.size) {
            val a = candidates[i++]
            val b = candidates.getOrNull(i)
            if (b == null || a.base.length != 1 || b.base.length != 1 || a.position + 1 != b.position ||
                a.manual || b.manual || !a.id.contains(":k") || !b.id.contains(":k")) {
                result += a
                continue
            }
            val word = a.base + b.base
            val id = "${a.id}Pair"
            val typed = overrides[id]?.takeIf(JapaneseScript::isReading)
            val complete = a.resolved && b.resolved
            val note = a.reading.orEmpty() + b.reading.orEmpty()
            val solo = word in setOf("一人","1人","１人","二人","2人","２人") &&
                lineText.startsWith("きり", b.position + 1) && a.reading == null && b.reading == null &&
                "${a.id}Off" !in overrides && "${b.id}Off" !in overrides
            val onlineWord = wordAt[a.position]?.second
            val join = typed != null || "${a.id}Join" in overrides || solo ||
                complete && (pairNote(word, note) || onlineWord?.surface == word &&
                    onlineWord.reading == note && KanjiFallbackReading.segmentWord(word, note) == null)
            if (!join || typed == null && "${a.id}Join" !in overrides &&
                (a.sourceLeafId.orEmpty() + SPLIT_LEAF in overrides || b.sourceLeafId.orEmpty() + SPLIT_LEAF in overrides)) {
                result += a
                continue
            }
            val reading = typed ?: if (solo) compounds[word] else note.takeIf { complete }
            if (reading == null && (a.resolved || b.resolved)) {
                // Keep partial notes in the output unless a replacement has been supplied.
                if ("${a.id}Join" !in overrides) {
                    result += a
                    continue
                }
            }
            val left = requireNotNull(a.sourceLeafId)
            val right = requireNotNull(b.sourceLeafId)
            // Never replace a larger clock with just a substring.
            if (leaves[a.leafIndex].text + (if (left == right) "" else leaves[b.leafIndex].text) != word) {
                result += a
                continue
            }
            if (reading != null) {
                if (left == right) readingByLeaf[left] = reading
                else if (typed != null || solo) {
                    val parts = alignEntry(JapaneseReadingEntry(word, reading)) ?: partitionForDisplay(word, reading)
                    if (parts == null || parts.size != 2 || parts.any { it.isNullOrBlank() }) {
                        result += a
                        continue
                    }
                    readingByLeaf[left] = requireNotNull(parts[0])
                    readingByLeaf[right] = requireNotNull(parts[1])
                }
            }
            result += a.copy(id = id, base = word, reading = reading, resolved = reading != null,
                coversWholeLeaf = left == right, manual = typed != null, wordStart = a.position, word = word, displaySplit = null,
                review = typed == null && (solo || a.review || b.review), reason = null,
                evidence = if (typed != null) "手动整词" else if (solo) "按上下文补全 · 请核对" else a.evidence)
            i++
        }
        return RubyResolution(result, readingByLeaf)
    }

    // Recover an annotation produced by older exports without assigning
    // literal kana (e.g. うのだ) to the last kanji of a timed phrase.
    internal fun savedRuns(surface: String, note: String, runs: List<MatchResult>): List<String> {
        if (runs.isEmpty() || !JapaneseScript.isReading(note)) return emptyList()
        val folded = LyricAlignment.foldKana(note)
        if (runs.size == 1) {
            val run = runs.single()
            val prefix = LyricAlignment.foldKana(surface.take(run.range.first).filter(JapaneseScript::isKana))
            val suffix = LyricAlignment.foldKana(surface.drop(run.range.last + 1).filter(JapaneseScript::isKana))
            if (folded.startsWith(prefix) && folded.endsWith(suffix)) {
                if (folded.length <= prefix.length + suffix.length) return emptyList()
                return listOf(note.substring(prefix.length, note.length - suffix.length))
            }
            // A pre-existing note may already contain only the kanji reading.
            return listOf(note)
        }
        val parts = alignEntry(JapaneseReadingEntry(surface, note)) ?: return emptyList()
        return runs.map { run -> run.range.joinToString("") { parts[it].orEmpty() } }
            .takeIf { values -> values.all(JapaneseScript::isReading) }.orEmpty()
    }

    // Only trust a kana sidecar when it can be aligned to the entire original line
    // in exactly one way. Literal kana on either side are anchors, never predictions.
    private fun alignKanaLine(line: String, kana: String): Map<Int, String> {
        val letters = line.indices.filter { line[it].isLetterOrDigit() || line[it] == 'ー' }
        val sound = kana.filter { it.isLetterOrDigit() || it == 'ー' }.map(JapaneseScript::hiragana).joinToString("")
        if (!JapaneseScript.isReading(sound) || letters.isEmpty() || letters.size > 160 || sound.length > 320) return emptyMap()
        if (letters.any { !JapaneseScript.isRubyBase(line[it]) && !JapaneseScript.isKana(line[it]) }) return emptyMap()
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
            while (end < letters.size && JapaneseScript.isRubyBase(line[letters[end]])) end++
            val word = (i until end).map { line[letters[it]] }.joinToString("")
            for (stop in j+1..minOf(sound.length, j+word.length*6)) {
                if (end == letters.size && stop != sound.length) continue
                if (end < letters.size && sound.getOrNull(stop) != JapaneseScript.hiragana(line[letters[end]])) continue
                val value = sound.substring(j, stop)
                val pieces = if (word.length == 1) listOf(value) else alignEntry(JapaneseReadingEntry(word, value))?.filterNotNull() ?: continue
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
            if (JapaneseScript.isRubyBase(surface[index])) {
                val start = index
                while (index < surface.length && JapaneseScript.isRubyBase(surface[index])) index++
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
                    else if (runSurface in setOf("2人", "２人", "二人") && runReading == "ふたり") listOf("ふた", "り")
                    else if (runSurface in setOf("1人", "１人", "一人") && runReading == "ひとり") listOf("ひと", "り")
                    else KanjiFallbackReading.segmentWord(runSurface, runReading)
                        ?: partitionForDisplay(runSurface, runReading) ?: return null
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
    internal fun partitionForDisplay(surface: String, reading: String): List<String>? {
        if (surface.length < 2 || !surface.all(JapaneseScript::isRubyBase) ||
            !JapaneseScript.isReading(reading)) return null
        val cuts = reading.indices.filter { it == 0 || reading[it] !in "ゃゅょぁぃぅぇぉゎャュョァィゥェォヮー" }
        if (cuts.size < surface.length) return null
        val edges = (0 until surface.length).map { cuts[it * cuts.size / surface.length] } + reading.length
        return edges.zipWithNext { start, end -> reading.substring(start, end) }
    }
}
