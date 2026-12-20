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

    fun render(result: LyricsResult, includeTranslation: Boolean, roman: Boolean = false): String {
        if (result.rawTtml.isNotBlank()) {
            val selected = StudioTracks(roman, includeTranslation, false).output(result.rawTtml)
            return if (includeTranslation) StudioDraft.normalizeDonor(selected) else selected
        }
        val xml = LyricsRenderer.render(result, LyricsRenderConfig(
            format = LyricsFormat.TTML, showRomanization = roman, showTranslation = includeTranslation,
            onlyTranslationIfAvailable = false, removeEmptyLines = false,
        ))
        if (includeTranslation && !result.translated.isNullOrEmpty()) {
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
                    val vocals: List<String>, val mapping: IntArray) {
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
        val mapping = align(target.previewLines.map { it.original }, vocals)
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
            if (dest in target.indices) {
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
            (listOfNotNull(previous) + incoming.map { it.trim() }).distinct().joinToString(" ")
        }
        val lines = target.mapIndexed { i, line ->
            merged[i]?.let { line.copy(translation = it) } ?: line
        }
        return Preview(if (merged.isEmpty()) xml else StudioDraft.merge(xml, merged), lines, issues)
    }

    private fun normalize(s: String) = Normalizer.normalize(s, Normalizer.Form.NFKC)
        .lowercase(Locale.ROOT).filter { it.isLetterOrDigit() || it.isSurrogate() }

    // Monotone alignment of both ORIGINAL tracks. A translation is never split by character count.
    // Reject ambiguous repeated passages by comparing earliest and latest optimal paths.
    fun align(target: List<String>, donor: List<String>): IntArray {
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
            for (u in x[i].indices) for (v in y[j].indices) {
                if (x[i][u] != y[j][v]) continue
                val score = x[i][u].length * 16 + 8 - u - v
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
                        if (targets == 1) repeat(sources) { result[j + it] = i }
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
