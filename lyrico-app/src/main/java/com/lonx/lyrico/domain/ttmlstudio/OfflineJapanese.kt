package com.lonx.lyrico.domain.ttmlstudio

import com.atilika.kuromoji.ipadic.Tokenizer

/** IPADIC stays out of startup, non-Japanese songs and online-only conversions. */
internal object OfflineJapanese {
    private val tokenizer by lazy { runCatching { Tokenizer() }.getOrNull() }
    private val cache = object : LinkedHashMap<String, Map<Int, JapaneseReadingEntry>>(128, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Map<Int, JapaneseReadingEntry>>?) = size > 256
    }

    @Synchronized
    fun words(line: String): Map<Int, JapaneseReadingEntry> {
        if (line.length !in 1..512 || !JapaneseScript.hasRubyBase(line)) return emptyMap()
        return cache.getOrPut(line) {
            val engine = tokenizer ?: return@getOrPut emptyMap()
            runCatching {
                buildMap<Int, JapaneseReadingEntry> {
                    for (token in engine.tokenize(line)) {
                        val surface = token.surface
                        if (!JapaneseScript.hasRubyBase(surface) || !line.startsWith(surface, token.position)) continue
                        val kana = token.reading.orEmpty().map(JapaneseScript::hiragana).joinToString("")
                        if (JapaneseScript.isReading(kana)) put(token.position, JapaneseReadingEntry(surface, kana))
                    }
                }
            }.getOrDefault(emptyMap())
        }
    }
}
