package com.lonx.lyrico.domain.ttmlstudio

/** Absolute source offsets for an ordered song. A missing verse may not shift the next chorus. */
internal object SongReadingAlignment {
    fun locate(source: String, lines: List<String>): Map<Int, Int> {
        val keys = lines.map(::songKey)
        val candidates = keys.withIndex().filter { it.value.isNotEmpty() && source.contains(it.value) }
        if (candidates.isEmpty()) return emptyMap()
        val first = mutableMapOf<Int, Int>()
        var cursor = 0
        for ((index, key) in candidates) {
            val at = source.indexOf(key, cursor)
            if (at < 0) continue
            first[index] = at
            cursor = at + key.length
        }
        cursor = source.length
        val certain = mutableMapOf<Int, Int>()
        for ((index, key) in candidates.asReversed()) {
            if (cursor < key.length) continue
            val at = source.lastIndexOf(key, cursor - key.length)
            if (at < 0) continue
            if (first[index] == at) certain[index] = at
            cursor = at
        }
        return certain
    }

    /** Irregular jukujikun: keep all supplied sounds on the Han bases, never predict new sounds.
     * Literal kana are still present in the original timed text. */
    fun mixedParts(entry: JapaneseReadingEntry): List<String?>? {
        val surface = entry.surface
        if (!surface.any(JapaneseScript::isKana) ||
            !surface.all { JapaneseScript.isKana(it) || JapaneseScript.isHan(it) }) return null
        val han = surface.filter(JapaneseScript::isHan)
        if (han.isEmpty() || !JapaneseScript.isReading(entry.reading)) return null
        val start = surface.indexOfFirst(JapaneseScript::isHan)
        val end = surface.indexOfLast(JapaneseScript::isHan) + 1
        val before = LyricAlignment.foldKana(surface.take(start))
        val after = LyricAlignment.foldKana(surface.drop(end))
        val sound = LyricAlignment.foldKana(entry.reading)
        val reading = if (sound.startsWith(before) && sound.endsWith(after) &&
            before.length + after.length < sound.length)
            entry.reading.substring(before.length, sound.length - after.length) else entry.reading
        val parts = if (han.length == 1) listOf(reading)
            else JapaneseRubyPerKanjiResolver.partitionForDisplay(han, reading) ?: return null
        var next = 0
        return surface.map { if (JapaneseScript.isHan(it)) parts[next++] else null }
    }
}
