package com.lonx.lyrico.domain.ttmlstudio

import java.text.Normalizer
import java.util.Locale

/** Timing and text scoring belong to translation; kana folding preserves offsets for ruby. */
internal object LyricAlignment {
    fun foldKana(value: String): String = buildString(value.length) {
        for (c in value) append(JapaneseScript.hiragana(c))
    }

    fun normalize(s: String) = Normalizer.normalize(s, Normalizer.Form.NFKC)
        .lowercase(Locale.ROOT).filter { it.isLetterOrDigit() || it.isSurrogate() }
        .let(::foldKana).replace("っている", "ってる").replace("ている", "てる")

    private fun similarity(a: String, b: String, row: IntArray): Int {
        for (i in 0..b.length) row[i] = i
        for (i in a.indices) {
            var diag = row[0]
            row[0] = i + 1
            for (j in b.indices) {
                val old = row[j+1]
                row[j+1] = minOf(old + 1, row[j] + 1, diag + if (a[i] == b[j]) 0 else 1)
                diag = old
            }
        }
        return 100 - row[b.length] * 100 / maxOf(a.length, b.length)
    }

    // Keep single destinations and review sentinels compatible with existing callers.
    const val STRIDE = 32768
    private fun span(first: Int, count: Int): Int =
        if (first in 0..65534 && count in 2 until STRIDE) -2 - first * STRIDE - count else -1

    // Identical vocal streams can be aligned in linear time, regardless of line breaks.
    private fun exactRows(a: List<String>, b: List<String>): IntArray? {
        if (a.joinToString("") != b.joinToString("")) return null
        val result = IntArray(b.size) { -1 }
        var i = 0
        var used = 0
        for ((j, text) in b.withIndex()) {
            if (text.isEmpty()) continue
            while (i < a.size && used == a[i].length) { i++; used = 0 }
            val first = i
            val startsAtBoundary = used == 0
            var remaining = text.length
            var middle = (remaining - 1) / 2
            while (remaining > 0) {
                val n = minOf(remaining, a[i].length - used)
                if (middle in 0 until n) result[j] = i
                middle -= n
                used += n
                remaining -= n
                if (remaining > 0) { i++; used = 0 }
            }
            if (first < i && startsAtBoundary && used == a[i].length &&
                (first..i).none { a[it].isEmpty() }) result[j] = span(first, i - first + 1)
        }
        return result
    }

    // Monotone alignment of both ORIGINAL tracks. A translation is never split by character count.
    // Reject ambiguous repeated passages by comparing earliest and latest optimal paths.
    fun align(target: List<String>, donor: List<String>, ta: List<Long?> = emptyList(),
              tb: List<Long?> = emptyList()): IntArray {
        val a = target.map(::normalize)
        val b = donor.map(::normalize)
        if (a == b) return IntArray(b.size) { it }
        if (a.isEmpty() || b.isEmpty()) return IntArray(b.size) { -1 }
        exactRows(a, b)?.let { return it }
        if (maxOf(a.size, b.size) > 500) {
            val result = IntArray(b.size) { -1 }
            val left = a.withIndex().groupBy({ it.value }, { it.index })
            val right = b.withIndex().groupBy({ it.value }, { it.index })
            val anchor = left.asSequence().mapNotNull { (key, ids) ->
                if (key.length < 3) return@mapNotNull null
                val i = ids.singleOrNull() ?: return@mapNotNull null
                val j = right[key]?.singleOrNull() ?: return@mapNotNull null
                if (i !in a.size/4..3*a.size/4 || j !in b.size/4..3*b.size/4) null else i to j
            }.minByOrNull { (i,j) -> kotlin.math.abs(i-a.size/2) + kotlin.math.abs(j-b.size/2) }
            val (x, y) = anchor ?: (a.size / 2 to b.size / 2)
            fun section(i: Int, end: Int, j: Int, stop: Int) {
                if (i >= end || j >= stop) return
                val part = align(target.subList(i, end), donor.subList(j, stop),
                    if (ta.size >= end) ta.subList(i, end) else emptyList(),
                    if (tb.size >= stop) tb.subList(j, stop) else emptyList())
                part.forEachIndexed { k, dest ->
                    result[j+k] = when {
                        dest >= 0 -> i + dest
                        dest < -2 -> span(i + (-2-dest)/STRIDE, (-2-dest)%STRIDE)
                        else -> -1
                    }
                }
            }
            section(0, x, 0, y)
            val skip = if (anchor != null) 1 else 0
            if (skip == 1) result[y] = x
            section(x+skip, a.size, y+skip, b.size)
            return result
        }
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
        val scratch = IntArray(181)
        val grid = OrderedAlignment.blocks(a.size, b.size) { i, j, cell ->
            if (j == 0) StudioWork.checkpoint()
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
                val similarity = if (exact) 100 else similarity(l, r, scratch)
                if (!exact && similarity < when {
                    dt == null -> 78
                    dt <= 900 && u == 0 && v == 0 && shifts.size >= 2 -> 30
                    dt <= 1600 -> 48
                    else -> 70
                }) continue
                val endDelta = delta(i + u + 1, j + v + 1)
                val edge = if (endDelta != null && endDelta <= 850) 9 else 0
                val score = (minOf(l.length, r.length) * similarity / 8) + bonus + edge + 10 - (u + v) * 5
                cell.offer(u + 1, v + 1, score)
            }
        }
        fun trace(latest: Boolean): IntArray {
            val result = IntArray(b.size) { -1 }
            grid.trace(latest) { i, j, targets, sources ->
                if (sources == 1 && targets > 1) {
                    // Encode the entire matched span. Keep an indivisible translation intact.
                    result[j] = span(i, targets)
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
            }
            return result
        }
        val earliest = trace(false)
        val latest = trace(true)
        return IntArray(b.size) { if (earliest[it] == latest[it]) earliest[it] else -1 }
    }
}
