package com.lonx.lyrico.domain.ttmlstudio

import com.lonx.lyrico.data.lyrics.LyricsFormat
import com.lonx.lyrico.data.lyrics.LyricsRenderConfig
import com.lonx.lyrico.data.lyrics.LyricsResult
import com.lonx.lyrico.domain.lyrics.LyricsRenderer
import java.text.Normalizer
import java.util.Locale

internal object LyricFusion {
    data class Unmatched(val index: Int, val description: String)
    data class Preview(val xml: String, val lines: List<TtmlPreviewLine>, val review: List<Unmatched>)

    private val filler = Regex("""[／/\\\s]+""")
    fun isTranslation(text: String) = text.isNotBlank() && !filler.matches(text)
    const val SKIP = -2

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

    fun preview(base: String, donor: String?, title: String?, artist: String?, assigned: Map<Int, Int> = emptyMap()): Preview {
        return prepare(base, donor, title, artist).applyEdits(assigned)
    }

    data class Plan(val xml: String, val lines: List<TtmlPreviewLine>, val rows: List<TtmlPreviewLine>,
                    val vocals: List<String>, val mapping: IntArray, val notice: String = "") {
        fun applyEdits(assigned: Map<Int, Int>, edits: Map<Int, String> = emptyMap()) = merge(this, assigned, edits)
    }

    fun prepare(base: String, donor: String?, title: String?, artist: String?): Plan {
        fun read(raw: String) = TtmlStudioEngine.convert(
            TtmlStudioRequest(raw, title, artist, applyColors = false)
        ).also { require(it.previewLines.isNotEmpty() && it.report.canExport) { "无法安全读取歌词时间轴" } }
        val target = read(base)
        if (donor == null) return Plan(target.outputTtml, target.previewLines, emptyList(), emptyList(), IntArray(0))
        val other = read(donor)
        val rows = other.previewLines
        require(rows.any { isTranslation(it.translation.orEmpty()) }) { "该候选没有可关联的译文" }
        require(StudioDraft.translationTexts(other.outputTtml).filter(::isTranslation).sorted() ==
            rows.mapNotNull { it.translation?.takeIf(::isTranslation) }.sorted()) {
            "存在多轨或无行标识译文，无法完整合并"
        }
        val vocals = rows.mapIndexed { i, row ->
            if (TtmlDomEditor.isNonSungLine(row.original, title, artist, i)) "" else row.original
        }
        val mapping = align(target.previewLines.mapIndexed { i, row ->
            if (TtmlDomEditor.isNonSungLine(row.original, title, artist, i)) "" else row.original
        }, vocals, target.previewLines.map { it.startMs }, rows.map { it.startMs })
        return Plan(target.outputTtml, target.previewLines, rows, vocals, mapping)
    }

    // Split only at punctuation already present in the translation. Keep each character,
    // including the punctuation. One unambiguous contiguous original must match exactly.
    private val boundary = Regex("""(?<=[，。！？；、!?;])|(?<=[,.])(?=\s)|(?<=\n)""")
    internal fun splitAcross(original: String, text: String, target: List<String>, occupied: Set<Int>,
                             start: Int, end: Int): Map<Int, String>? {
        val parts = text.split(boundary).filter { it.isNotBlank() }
        if (parts.size !in 2..4 || parts.joinToString("") != text) return null
        val key = normalize(original)
        if (key.isEmpty()) return null
        val hit = (start..end - parts.size).singleOrNull { i ->
            (i until i + parts.size).all { it !in occupied && target[it].isNotEmpty() } &&
                target.subList(i, i + parts.size).joinToString("") == key
        } ?: return null
        return parts.indices.associate { hit + it to parts[it] }
    }

    private fun merge(plan: Plan, assigned: Map<Int, Int>, edits: Map<Int, String>): Preview {
        val (xml, target, rows, vocals, mapping) = plan
        if (rows.isEmpty()) return Preview(xml, target, emptyList())
        val normalized = target.map { normalize(it.original) }
        val occupied = mapping.filter { it >= 0 }.toMutableSet().apply { addAll(assigned.values) }
        occupied.addAll(target.indices.filter { isTranslation(target[it].translation.orEmpty()) })
        val additions = linkedMapOf<Int, MutableList<String>>()
        val issues = mutableListOf<Unmatched>()
        rows.forEachIndexed { index, row ->
            if (vocals[index].isBlank() || assigned[index] == SKIP) return@forEachIndexed
            val text = (edits[index] ?: row.translation)?.takeIf(::isTranslation) ?: return@forEachIndexed
            val dest = assigned[index] ?: mapping[index]
            if (dest < SKIP) {
                val start = (-dest - 2) / 5
                val count = (-dest - 2) % 5
                if ((start until start + count).any { it in occupied }) {
                    issues += Unmatched(index, "${row.original}\n$text")
                } else {
                    val pieces = text.split(boundary).filter(String::isNotBlank)
                    if (pieces.size == count && pieces.joinToString("") == text)
                        pieces.forEachIndexed { k, part -> additions.getOrPut(start + k) { mutableListOf() }.add(part) }
                    else additions.getOrPut(start) { mutableListOf() }.add(text)
                    occupied.addAll(start until start + count)
                }
            } else if (dest in target.indices) {
                val previous = target[dest].translation?.trim()?.takeIf(::isTranslation)
                if (previous == text.trim()) return@forEachIndexed
                if (previous != null && index !in assigned) {
                    issues += Unmatched(index, "${row.original}\n$text")
                    return@forEachIndexed
                }
                additions.getOrPut(dest) { mutableListOf() }.add(text)
            } else {
                val start = (index - 1 downTo 0).firstOrNull { mapping[it] >= 0 }?.let { mapping[it] + 1 } ?: 0
                val end = (index + 1 until rows.size).firstOrNull { mapping[it] >= 0 }?.let { mapping[it] } ?: target.size
                val split = splitAcross(row.original, text, normalized, occupied, start, end)
                if (split == null) issues += Unmatched(index, "${row.original}\n$text")
                else for ((i, part) in split) {
                    occupied += i
                    additions.getOrPut(i) { mutableListOf() }.add(part)
                }
            }
        }
        val merged = additions.mapValues { (i, incoming) ->
            val previous = target[i].translation?.trim()?.takeIf(::isTranslation)
            (listOfNotNull(previous) + incoming.map { it.trim() }).joinToString(" ")
        }
        val lines = target.mapIndexed { i, line ->
            merged[i]?.let { line.copy(translation = it) } ?: line
        }
        return Preview(if (merged.isEmpty()) xml else StudioDraft.merge(xml, merged), lines, issues)
    }

    private fun normalize(s: String) = Normalizer.normalize(s, Normalizer.Form.NFKC)
        .lowercase(Locale.ROOT).filter { it.isLetterOrDigit() || it.isSurrogate() }
        .map(JapaneseScript::hiragana).joinToString("").replace("っている", "ってる").replace("ている", "てる")

    private fun similarity(a: String, b: String): Int {
        val row = IntArray(b.length + 1) { it }
        for (i in a.indices) {
            var diag = row[0]
            row[0] = i + 1
            for (j in b.indices) {
                val old = row[j+1]
                row[j+1] = minOf(old + 1, row[j] + 1, diag + if (a[i] == b[j]) 0 else 1)
                diag = old
            }
        }
        return 100 - row.last() * 100 / maxOf(a.length, b.length)
    }

    // Monotone alignment of both ORIGINAL tracks. A translation is never split by character count.
    // Reject ambiguous repeated passages by comparing earliest and latest optimal paths.
    fun align(target: List<String>, donor: List<String>, ta: List<Long?> = emptyList(),
              tb: List<Long?> = emptyList()): IntArray {
        require(target.size <= 1000 && donor.size <= 1000) { "行数过多，请分段处理" }
        val a = target.map(::normalize)
        val b = donor.map(::normalize)
        if (a == b) return IntArray(b.size) { it }
        fun groups(rows: List<String>) = rows.indices.map { start ->
            buildList {
                var text = ""
                for (i in start until minOf(start + 4, rows.size)) {
                    if (rows[i].isEmpty()) break
                    text += rows[i]
                    add(text)
                }
            }
        }
        val left = a.withIndex().groupBy({ it.value }, { it.index })
        val right = b.withIndex().groupBy({ it.value }, { it.index })
        val shifts = left.mapNotNull { (key, ids) ->
            if (key.length < 3) return@mapNotNull null
            val i = ids.singleOrNull() ?: return@mapNotNull null
            val j = right[key]?.singleOrNull() ?: return@mapNotNull null
            (ta.getOrNull(i) ?: return@mapNotNull null) - (tb.getOrNull(j) ?: return@mapNotNull null)
        }.sorted()
        val shift = shifts.getOrNull(shifts.size / 2) ?: 0L
        fun delta(i: Int, j: Int): Long? {
            val l = ta.getOrNull(i) ?: return null
            val r = tb.getOrNull(j) ?: return null
            return kotlin.math.abs(l - r - shift)
        }
        val x = groups(a)
        val y = groups(b)
        val best = Array(a.size + 1) { IntArray(b.size + 1) }
        val first = Array(a.size + 1) { IntArray(b.size + 1) { Int.MAX_VALUE } }
        val last = Array(a.size + 1) { IntArray(b.size + 1) { -1 } }
        for (i in a.size downTo 0) for (j in b.size downTo 0) {
            if (i == a.size && j == b.size) continue
            fun offer(score: Int, step: Int) {
                if (score > best[i][j]) {
                    best[i][j] = score
                    first[i][j] = step
                    last[i][j] = step
                } else if (score == best[i][j]) {
                    first[i][j] = minOf(first[i][j], step)
                    last[i][j] = maxOf(last[i][j], step)
                }
            }
            if (i < a.size) offer(best[i + 1][j], 50)
            if (j < b.size) offer(best[i][j + 1], 1)
            if (i == a.size || j == b.size) continue
            val dt = delta(i, j)
            val bonus = if (dt == null) 0 else (24 - (dt / 100).coerceAtMost(48).toInt())
            for (u in x[i].indices) for (v in y[j].indices) {
                val l = x[i][u]
                val r = y[j][v]
                val exact = l == r
                val length = maxOf(l.length, r.length)
                if (!exact && (length > 180 || (dt != null && dt > 4500) ||
                    (dt == null && kotlin.math.abs(i - j) > 12) ||
                    minOf(l.length, r.length) * 2 < length)) continue
                val similarity = if (exact) 100 else similarity(l, r)
                if (!exact && similarity < when {
                    dt == null -> 78
                    dt <= 900 && u == 0 && v == 0 && shifts.size >= 2 -> 30
                    dt <= 1600 -> 48
                    else -> 70
                }) continue
                val endDelta = delta(i + u + 1, j + v + 1)
                val edge = if (endDelta != null && endDelta <= 850) 9 else 0
                val score = (minOf(l.length, r.length) * similarity / 8) + bonus + edge + 10 - (u + v) * 5
                offer(score + best[i + u + 1][j + v + 1], (u + 1) * 10 + v + 1)
            }
        }
        fun trace(path: Array<IntArray>): IntArray {
            val result = IntArray(b.size) { -1 }
            var i = 0
            var j = 0
            while (i < a.size || j < b.size) {
                val step = path[i][j]
                when (step) {
                    1 -> j++
                    50 -> i++
                    else -> {
                        val sources = step % 10
                        val targets = step / 10
                        if (sources == 1 && targets > 1) {
                            // Encode the entire matched span. Keep an indivisible translation intact.
                            result[j] = -2 - i * 5 - targets
                        } else {
                            var prefix = 0
                            val size = y[j][sources - 1].length
                            repeat(sources) { k ->
                                val mid = (2 * prefix + b[j+k].length) * x[i][targets-1].length
                                val dest = (0 until targets).firstOrNull { mid <= 2 * size * x[i][it].length } ?: targets - 1
                                result[j+k] = i + dest
                                prefix += b[j+k].length
                            }
                        }
                        i += targets
                        j += sources
                    }
                }
            }
            return result
        }
        val earliest = trace(first)
        val latest = trace(last)
        return IntArray(b.size) { if (earliest[it] == latest[it]) earliest[it] else -1 }
    }
}
