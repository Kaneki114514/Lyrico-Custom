package com.lonx.lyrico.domain.ttmlstudio

import com.lonx.lyrico.data.lyrics.LyricsResult
import com.lonx.lyrico.domain.ttmlstudio.LyricAlignment.normalize

internal object LyricFusion {
    data class Correction(val value: String, val included: Set<Int>)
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
        fun applyEdits(assigned: Map<Int, Int>, edits: Map<Int, String> = emptyMap(),
                       corrected: Map<String, Correction> = emptyMap()) = merge(this, assigned, edits, corrected)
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

    // Split only inside an already aligned range. Prefer explicit clause breaks,
    // then CJK phrase spacing. Never cut a Chinese word at an arbitrary character.
    private val boundary = Regex("""(?<=[，。！？；、!?;])|(?<=[,.])(?=\s)|(?<=\n)""")
    private val phraseSpace = Regex("""[\s\p{Z}]+""")
    private val connector = Regex("""(?=但是|可是|然而|所以|因为|如果|就算|即使|在我们|在你们|在他们|而我|而你)""")

    private fun clauses(text: String, count: Int): List<String>? {
        if (count < 2) return null
        fun valid(parts: List<String>): Boolean = parts.size == count &&
            parts.all { it.any(Char::isLetterOrDigit) } &&
            parts.joinToString("").filterNot { it.isWhitespace() } == text.filterNot { it.isWhitespace() }
        val parts = text.split(boundary).filter(String::isNotBlank)
        if (valid(parts)) return parts
        if (!JapaneseScript.containsHan(text)) return null
        val phrases = text.trim().split(phraseSpace)
        if (valid(phrases)) return phrases
        val linked = text.split(connector).filter(String::isNotBlank)
        if (valid(linked) && linked.all { it.trim().length >= 2 }) return linked
        return null
    }

    internal fun splitAcross(original: String, text: String, target: List<String>, occupied: Set<Int>,
                             start: Int, end: Int): Map<Int, String>? {
        val key = normalize(original)
        if (key.isEmpty()) return null
        var hit: Map<Int, String>? = null
        for (i in start until end - 1) {
            var length = 0
            for (j in i until end) {
                val part = target[j]
                if (j in occupied || part.isEmpty() || !key.startsWith(part, length)) break
                length += part.length
                if (length == key.length) {
                    val pieces = clauses(text, j - i + 1) ?: break
                    if (hit != null) return null
                    hit = pieces.indices.associate { i + it to pieces[it] }
                    break
                }
            }
        }
        return hit
    }

    // Only infer a boundary when the two sides supply matching phrase evidence.
    private fun splitPair(first: String, second: String, text: String): List<String>? {
        clauses(text, 2)?.let { return it }
        val a = normalize(first)
        val b = normalize(second)
        if (a.isBlank() || b.isBlank()) return null
        val cue = when {
            (a.endsWith("ずっと") || a.endsWith("いつまでも") || a.endsWith("いつも")) &&
                (b.startsWith("愛し") || b.startsWith("好き")) ->
                Regex("""(?:永远|一直|始终|永遠)(?=(?:深|深爱|愛|爱|喜欢|喜歡))""")
            else -> return null
        }
        val edge = cue.findAll(text).singleOrNull()?.range?.last?.plus(1) ?: return null
        return listOf(text.take(edge), text.drop(edge))
    }

    private val lead = Regex("""(?i)^\s*(oh+|ah+|hey|yeah)[,，!！\s]+""")
    private val translatedLead = Regex("""^\s*(?:噢|喔|哦|啊|嘿|耶)[，,！!\s]*""")

    private fun fillRepeats(target: List<TtmlPreviewLine>, merged: MutableMap<Int, String>, excluded: Set<Int>) {
        val forms = target.map { normalize(it.original.replaceFirst(lead, "")) }
        var start = 0
        while (start < forms.size) {
            var end = start + 1
            while (end < forms.size && forms[end] == forms[start]) end++
            if (end - start > 1 && forms[start].isNotBlank()) {
                val known = (start until end).mapNotNull { i ->
                    val translation = merged[i] ?: target[i].translation ?: return@mapNotNull null
                    if (lead.containsMatchIn(target[i].original)) translation.replaceFirst(translatedLead, "")
                    else translation
                }.map { it.trim() }.filter(::isTranslation).distinct().singleOrNull()
                if (known != null) for (i in start until end) {
                    if (i !in excluded && i !in merged && target[i].translation.isNullOrBlank() &&
                        !lead.containsMatchIn(target[i].original)) merged[i] = known
                }
            }
            start = end
        }
    }

    private fun merge(plan: Plan, assigned: Map<Int, Int>, edits: Map<Int, String>, corrected: Map<String, Correction>): Preview {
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
                    val pieces = if (count == 2) splitPair(target[start].original, target[start+1].original, text)
                        else clauses(text, count)
                    if (pieces != null)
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
                // Some QQ versions already split the original but attach both
                // translated phrases to the first timestamp, leaving the second empty.
                val next = index + 1
                val pair = if (index !in assigned && next !in assigned && mapping.getOrNull(next) == dest + 1 &&
                    dest + 1 in target.indices && !isTranslation(rows[next].translation.orEmpty()) &&
                    !isTranslation(target[dest+1].translation.orEmpty()) && previous == null &&
                    normalized[dest].isNotEmpty() && normalized[dest+1].isNotEmpty() &&
                    normalize(vocals[index]) == normalized[dest] && normalize(vocals[next]) == normalized[dest+1] &&
                    mapping.getOrNull(next+1) != dest+1 && dest+1 !in assigned.values &&
                    dest+1 !in additions && dest !in additions && JapaneseScript.containsHan(text) &&
                    (phraseSpace.containsMatchIn(text.trim()) || normalized[dest].endsWith("ずっと")))
                    splitPair(target[dest].original, target[dest+1].original, text) else null
                if (pair == null) additions.getOrPut(dest) { mutableListOf() }.add(text)
                else pair.forEachIndexed { k, part -> additions.getOrPut(dest + k) { mutableListOf() }.add(part) }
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
        val output = merged.toMutableMap()
        fillRepeats(target, output, assigned.filterValues { it == SKIP }.keys.mapNotNull { mapping.getOrNull(it) }.toSet())
        // Target edits, including explicit clears, survive changes to donor assignments.
        val lines = target.mapIndexed { i, line ->
            corrected[line.lineKey]?.let { correction ->
                val additionsAfterEdit = assigned.mapNotNull { (source, dest) ->
                    if (dest == i && source !in correction.included)
                        (edits[source] ?: rows.getOrNull(source)?.translation)?.trim() else null
                }
                output[i] = (listOf(correction.value) + additionsAfterEdit)
                    .filter(String::isNotBlank).distinct().joinToString(" ")
            }
            output[i]?.let { line.copy(translation = it.takeIf(String::isNotBlank)) } ?: line
        }
        return Preview(if (output.isEmpty()) xml else StudioDraft.merge(xml, output), lines, issues)
    }

    fun align(target: List<String>, donor: List<String>, ta: List<Long?> = emptyList(),
              tb: List<Long?> = emptyList()): IntArray = LyricAlignment.align(target, donor, ta, tb)
}
