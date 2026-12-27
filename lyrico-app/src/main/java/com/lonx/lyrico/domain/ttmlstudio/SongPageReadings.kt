package com.lonx.lyrico.domain.ttmlstudio

/** Maintain the ordinary unique entry list for callers and preserve its occurrences for alignment. */
internal class UtaTenPageReadings(
    private val unique: List<JapaneseReadingEntry>,
    private val text: String,
    private val positions: Map<Int, JapaneseReadingEntry>,
    val sourceName: String = "UtaTen",
    private val pageWords: Collection<JapaneseReadingEntry> = positions.values,
) : AbstractList<JapaneseReadingEntry>() {
    fun fromSource(name: String) = UtaTenPageReadings(unique, text, positions, name, pageWords)
    override val size get() = unique.size
    override fun get(index: Int) = unique[index]

    private val byStart by lazy { positions.entries.groupBy { text[it.key] } }

    // Keep every occurrence from the unprojected page. Dropping an ambiguous
    // occurrence during projection must never turn a homograph into a unique hit.
    private val readingsByWord by lazy {
        pageWords.groupBy { it.surface }.mapValues { (_, words) ->
            words.distinctBy { LyricAlignment.foldKana(it.reading) }
        }
    }

    fun evidenceAt(line: String, offset: Int): String? {
        val ch = songKey(line.substring(offset, offset + Character.charCount(line.codePointAt(offset)))).firstOrNull()
            ?: return null
        val words = byStart[ch].orEmpty().asSequence().map { it.value }
            .filter { line.startsWith(it.surface, offset) }
            .map { "${it.surface}（${it.reading}）" }.distinct().take(3).toList()
        return if (words.isEmpty()) null else "网页有标注，位置待核对 · " + words.joinToString(" / ")
    }

    // Compare locally. Search may use an opening lyric fragment when metadata is insufficient.
    private val windows by lazy { if (text.length <= 40000) text.windowed(5).toHashSet() else null }
    fun coverage(lines: List<String>): Int {
        val keys = lines.filter(JapaneseScript::hasRubyBase).map(::songKey).filter { it.isNotEmpty() }.distinct()
        val samples = keys.flatMap { it.windowed(minOf(5, it.length)) }.distinct()
        if (samples.isEmpty()) return 0
        val partial = samples.count { if (it.length == 5) windows?.contains(it) ?: text.contains(it) else text.contains(it) } * 100 / samples.size
        var cursor = 0
        var hits = 0
        val ordered = lines.map(::songKey).filter { it.length >= 4 }
        if (ordered.size < 2) return partial
        for (line in ordered) {
            val anchor = line.take(minOf(6, line.length))
            val index = text.indexOf(anchor, cursor)
            if (index >= 0) {
                cursor = index + anchor.length
                hits++
            }
        }
        return (partial * 2 + hits * 100 / ordered.size) / 3
    }

    /** Known alternate lyric spelling, accepted only at a uniquely anchored occurrence.
     * This is not an offline pronunciation dictionary: the actual reading still comes from the page.
     */
    fun alternateSpelling(line: String, offset: Int): JapaneseReadingEntry? {
        if (!line.startsWith("宇宙", offset)) return null
        val key = songKey(line)
        val i = songKey(line.substring(0, offset)).length
        if (!key.startsWith("宇宙", i) || text.contains(key)) return null
        val left = key.substring(maxOf(0, i - 6), i)
        val right = key.substring(i + 2).take(10)
        if (right.length < 5 || (left.length < 3 && i != 0)) return null
        val options = byStart['宙'].orEmpty().filter { (at, entry) ->
            entry.surface == "宙" && entry.reading == "そら" &&
                (at == 0 || text[at - 1] != '宇') &&
                (left.isEmpty() || at >= left.length && text.substring(at - left.length, at) == left) &&
                text.startsWith(right, at + 1)
        }
        // Conflicting readings at the same context must not be silently selected.
        val contextual = byStart['宙'].orEmpty().filter { (at, entry) ->
            entry.surface == "宙" &&
                (at == 0 || text[at - 1] != '宇') &&
                (left.isEmpty() || at >= left.length && text.substring(at - left.length, at) == left) &&
                text.startsWith(right, at + 1)
        }
        return options.firstOrNull()?.value?.takeIf { contextual.isNotEmpty() && contextual.all { it.value.reading == "そら" } }
    }

    // Re-index the page once for the complete vocal sequence. Exact neighbouring
    // characters delimit alternate spellings even when a site's line breaks differ.
    fun project(lines: List<String>): UtaTenPageReadings {
        val target = lines.joinToString("") { songKey(it) }
        if (target.length < text.length && text.contains(target)) return this
        if (target.isEmpty() || text == target || text.isEmpty()) return this
        val x = LyricAlignment.foldKana(target)
        val y = LyricAlignment.foldKana(text)
        val mapped = OrderedAlignment.characters(x, y) ?: return this
        val result = mutableMapOf<Int, JapaneseReadingEntry>()
        var i = 0
        while (i < x.length) {
            val at = mapped[i]
            if (at >= 0) {
                val entry = positions[at]
                if (entry != null && target.startsWith(songKey(entry.surface), i) &&
                    entry.surface.indices.all { mapped.getOrNull(i+it) == at+it }) result[i] = entry
                i++
                continue
            }
            val start = i
            while (i < x.length && mapped[i] < 0) i++
            val from = if (start == 0) 0 else mapped[start-1] + 1
            val to = mapped.getOrNull(i) ?: text.length
            if (i-start !in 1..6 || to-from !in 1..16) continue
            val word = target.substring(start, i)
            if (!word.all(JapaneseScript::isHan)) continue
            var left = 0
            var right = 0
            while (left < 8 && start > left && mapped[start-left-1] >= 0 && mapped[start-left-1] == from-left-1) left++
            while (right < 8 && i+right < x.length && mapped[i+right] == to+right) right++
            if (left+right < 4 || left == 0 && start > 0 || right == 0 && i < x.length) continue
            val source = text.substring(from, to)
            val note = positions[from]?.takeIf { songKey(it.surface) == source }?.reading
                ?: source.takeIf { it.all(JapaneseScript::isKana) }?.map(JapaneseScript::hiragana)?.joinToString("")
                ?: continue
            if (JapaneseScript.isReading(note)) result[start] = JapaneseReadingEntry(word, note)
        }
        return UtaTenPageReadings(unique, target, result, sourceName, pageWords)
    }

    /** Resolve by position, never by the first occurrence of a character in the song. */
    fun locateLines(lines: List<String>) = SongReadingAlignment.locate(text, lines)

    fun lineMatches(line: String, sourceStart: Int? = null): Map<Int, JapaneseReadingEntry> {
        val offsets = line.indices.filter { line[it].isLetterOrDigit() || line[it].isSurrogate() }
        val key = songKey(line)
        if (key.isEmpty() || key.length != offsets.size) return emptyMap()
        val starts = if (sourceStart != null && text.startsWith(key, sourceStart)) listOf(sourceStart)
            else generateSequence(text.indexOf(key)) { text.indexOf(key, it + 1) }
            .takeWhile { it >= 0 }.toList()
        val result = mutableMapOf<Int, JapaneseReadingEntry>()
        for ((i, offset) in offsets.withIndex()) {
            if (i > 0 && result[offsets[i - 1]]?.surface == "宇宙") continue
            val alternate = alternateSpelling(line, offset)
            if (alternate != null) {
                result[offset] = JapaneseReadingEntry("宇宙", alternate.reading)
                continue
            }
            if (!JapaneseScript.isRubyBase(line[offset]) && !JapaneseScript.isSupplementaryHan(line, offset) &&
                !line[offset].isDigit()) continue
            if (starts.isNotEmpty()) {
                val options = starts.mapNotNull { positions[it + i] }.distinct()
                if (options.size > 1) continue
                val entry = options.singleOrNull()
                if (entry != null && key.startsWith(songKey(entry.surface), i)) {
                    result[offset] = entry
                    continue
                }
            }
            // Different punctuation, ad libs and line breaks: require matching neighbouring
            // characters. Reject ties with different readings instead of choosing by frequency.
            val scores = mutableMapOf<JapaneseReadingEntry, Int>()
            for ((at, entry) in byStart[key[i]].orEmpty()) {
                val word = songKey(entry.surface)
                if (word.isEmpty() || !key.startsWith(word, i)) continue
                // Do not attach a shorter source spelling to only the tail of 宇宙.
                if (word == "宙" && i > 0 && key[i - 1] == '宇' && (at == 0 || text[at - 1] != '宇')) continue
                val size = word.length
                var left = 0
                while (left < minOf(10, i, at) && key[i-left-1] == text[at-left-1]) left++
                var right = 0
                while (right < 10 && i+size+right < key.length && at+size+right < text.length &&
                    key[i+size+right] == text[at+size+right]) right++
                if (left + right < 2 && !(size >= 2 && left + right >= 1)) continue
                val score = left + right + size
                scores[entry] = maxOf(score, scores[entry] ?: 0)
            }
            // A page may print kana where the timed file uses kanji. Require a unique
            // kana interval anchored on both sides, never a reading from another 何.
            if (starts.isEmpty() && (i == 0 || !JapaneseScript.isRubyBase(key[i - 1]))) {
                var end = i
                while (end < key.length && JapaneseScript.isRubyBase(key[end])) end++
                val leftKey = key.substring(maxOf(0, i - 5), i)
                val rightKey = key.substring(end, minOf(key.length, end + 5))
                if (end - i in 2..6 && leftKey.length >= 3 && rightKey.length >= 3 &&
                    offsets[end] - offset == end - i && scores.keys.none { it.surface.length >= end - i }) {
                    val readings = mutableSetOf<String>()
                    var hit = text.indexOf(leftKey)
                    while (hit >= 0) {
                        val begin = hit + leftKey.length
                        for (stop in begin + 1..minOf(text.length, begin + (end - i) * 5)) {
                            if (!JapaneseScript.isKana(text[stop - 1])) break
                            if (text.startsWith(rightKey, stop)) readings += text.substring(begin, stop)
                        }
                        hit = text.indexOf(leftKey, hit + 1)
                    }
                    if (readings.size == 1) {
                        result[offset] = JapaneseReadingEntry(line.substring(offset, offsets[end]), readings.single())
                        continue
                    }
                }
            }
            val top = scores.values.maxOrNull() ?: continue
            scores.filterValues { it == top }.keys.singleOrNull()?.let { result[offset] = it }
        }
        // Carry an anchored word through adjacent repeats omitted by the page.
        // A conflicting reading elsewhere on the page disables propagation.
        for ((at, entry) in result.toMap()) {
            val word = songKey(entry.surface)
            if (word.isEmpty() || !word.all(JapaneseScript::isRubyBase)) continue
            val start = offsets.binarySearch(at)
            if (start < 0 || !key.startsWith(word, start)) continue
            if (readingsByWord[entry.surface]?.size != 1) continue
            for (step in listOf(-word.length, word.length)) {
                var pos = start + step
                while (pos >= 0 && key.startsWith(word, pos)) {
                    if ((pos until pos + word.length).any { offsets[it] in result }) break
                    result[offsets[pos]] = entry
                    pos += step
                }
            }
        }
        // An isolated, independently annotated character can survive punctuation
        // or line-break differences. Never extract one character from a compound.
        if (sourceName == "UtaTen") {
            val covered = BooleanArray(key.length)
            for ((offset, entry) in result) {
                val at = offsets.binarySearch(offset)
                if (at >= 0) for (k in at until minOf(key.length, at + songKey(entry.surface).length))
                    covered[k] = true
            }
            for ((i, offset) in offsets.withIndex()) {
                val ch = line[offset]
                if (covered[i] || !JapaneseScript.isHan(ch) || ch == '々') continue
                val word = readingsByWord[ch.toString()]?.singleOrNull() ?: continue
                if (!JapaneseScript.isReading(word.reading)) continue
                val adjacent = listOf(i-1, i+1).any { other ->
                    other in offsets.indices && !covered[other] &&
                        kotlin.math.abs(offset - offsets[other]) == 1 && JapaneseScript.isHan(line[offsets[other]])
                }
                if (!adjacent) result[offset] = word
            }
        }
        return result
    }
}

internal fun songKey(value: String): String = buildString {
    for (ch in value) if (ch.isLetterOrDigit() || ch.isSurrogate()) {
        val normalized = if (ch.code in 0xF900..0xFAFF)
            java.text.Normalizer.normalize(ch.toString(), java.text.Normalizer.Form.NFKC).singleOrNull() ?: ch
            else ch
        val digit = "〇一二三四五六七八九".indexOf(normalized)
        if (digit >= 0) append(('0'.code + digit).toChar())
        else append((if (ch in '！'..'～') (ch.code - 0xFEE0).toChar() else normalized).lowercaseChar())
    }
}
