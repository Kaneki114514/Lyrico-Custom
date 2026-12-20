package com.lonx.lyrico.domain.ttmlstudio

import com.lonx.lyrico.data.lyrics.LyricsResult
import com.lonx.lyrico.domain.ttmlstudio.LyricAlignment.normalize

internal object LyricFusion {
    data class Unmatched(val index: Int, val description: String)
    data class Preview(val xml: String, val lines: List<TtmlPreviewLine>, val review: List<Unmatched>)

    fun isTranslation(text: String): Boolean = FusionRenderer.isTranslation(text)
    const val SKIP = -2

    fun translationRows(payload: LyricsResult) = FusionRenderer.translationRows(payload)

    fun render(payload: LyricsResult, includeTranslation: Boolean, roman: Boolean = false) =
        FusionRenderer.render(payload, includeTranslation, roman)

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
        val vocals = StudioSong(title, artist, rows).vocals
        val mapping = align(StudioSong(title, artist, target.previewLines).vocals,
            vocals, target.previewLines.map { it.startMs }, rows.map { it.startMs })
        return Plan(target.outputTtml, target.previewLines, rows, vocals, mapping)
    }

    // Split only at punctuation already present in the translation. Keep each character,
    // including the punctuation. One unambiguous contiguous original must match exactly.
    private val boundary = Regex("""(?<=[，。！？；、!?;])|(?<=[,.])(?=\s)|(?<=\n)""")
    internal fun splitAcross(original: String, text: String, target: List<String>, occupied: Set<Int>,
                             start: Int, end: Int): Map<Int, String>? {
        val parts = text.split(boundary).filter { it.isNotBlank() }
        if (parts.size !in 2..target.size || parts.joinToString("") != text) return null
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
                val start = (-dest - 2) / LyricAlignment.STRIDE
                val count = (-dest - 2) % LyricAlignment.STRIDE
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

    fun align(target: List<String>, donor: List<String>, ta: List<Long?> = emptyList(),
              tb: List<Long?> = emptyList()): IntArray = LyricAlignment.align(target, donor, ta, tb)
}
