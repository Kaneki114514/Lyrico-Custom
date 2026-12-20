package com.lonx.lyrico.domain.ttmlstudio

import org.junit.Assert.*
import org.junit.Test

class StudioV25Test {
    @Test fun offlineDictionaryLoadsAndReturnsContextualWords() {
        assertTrue(OfflineJapanese.words("東京へ行きます").values.any { it.surface == "東京" && it.reading == "とうきょう" })
    }

    @Test fun secondaryPagesRequireMatchingTitlesAndTrustedHosts() {
        val html = """<a href="/japanese-song/play-abc123">AIZO</a>
            <a href="https://invalid.example/japanese-song/play-abc">AIZO</a>
            <a href="/japanese-song/play-xyz">別の曲</a>"""
        assertEquals(listOf("https://www.marumaru-x.com/japanese-song/play-abc123"),
            ReadingSources.links(html, "https://www.marumaru-x.com/", "AIZO"))
        val entries = UtaTenFurigana.secondaryEntries("<ruby>2人<rt>ふたり</rt></ruby>", "marumaru")
        assertEquals("ふたり", entries.single().reading)
    }

    @Test fun displayHidesXmlAndNotesAndPairsTranslation() {
        val raw = """<tt xmlns="http://www.w3.org/ns/ttml" xmlns:itunes="http://music.apple.com/lyric-ttml-internal"
            xmlns:tts="http://www.w3.org/ns/ttml#styling"><head><metadata><itunes:translation>
            <itunes:text for="L7">两人</itunes:text></itunes:translation></metadata></head>
            <body><div><p itunes:key="L7"><span tts:ruby="container"><span tts:ruby="base">2人</span><span tts:ruby="text">ふたり</span></span></p></div></body></tt>"""
        val line = StudioDraft.displayLines(raw).single()
        assertEquals("2人", line.original)
        assertEquals("两人", line.translation)
    }

    @Test fun splitOnlyWithUniqueTextAndRealBoundary() {
        fun split(text: String, target: List<String>) =
            LyricFusion.splitAcross("春と秋", text, target, emptySet(), 0, target.size)
        val target = listOf("春と", "秋")
        assertEquals(mapOf(0 to "春天，", 1 to "秋天。"), split("春天，秋天。", target))
        assertNull(split("春天和秋天", target))
        assertNull(split("春天，秋天。", target + target))
        assertArrayEquals(intArrayOf(0, 0), LyricFusion.align(listOf("春と秋"), target))
    }

    @Test fun aliasesInOpeningCreditsAreNotVocals() {
        val header = "灼け落ちない翼 (燃烧未落的羽翼) - 多田葵 (ただ あおい)"
        assertTrue(TtmlDomEditor.isNonSungLine(header, "灼け落ちない翼", null, 0))
        assertFalse(TtmlDomEditor.isNonSungLine("翼を広げて", "灼け落ちない翼", null, 0))
        assertFalse(TtmlDomEditor.hasJapaneseVocals(listOf("Barricades - 澤野弘之", "Walk with me 2"), "Barricades", null))
    }

    @Test fun kanaSpellingRequiresUniqueContextAndKeepsBothTimedLeaves() {
        val line = "時代に何処で息を"
        val other = JapaneseReadingEntry("何", "なに")
        fun page(text: String) = UtaTenPageReadings(listOf(other), text, mapOf(0 to other))
        val source = page("何か時代にどこで息を")
        assertEquals("どこ", source.lineMatches(line)[3]?.reading)
        assertNull(page("何か時代にどこで息を時代にそこで息を").lineMatches(line)[3])
        val result = JapaneseRubyPerKanjiResolver.resolve("L8", line, listOf(
            RubyLeaf("L8:0", "何", 3, false, null), RubyLeaf("L8:1", "処", 4, false, null)
        ), emptyMap(), source)
        assertEquals(listOf("ど", "こ"), result.readingById.values.toList())
    }

    @Test fun manualWholeWordNeedsNoOnlineEntry() {
        val r = JapaneseRubyPerKanjiResolver.resolve("L1", "何処", listOf(
            RubyLeaf("L1:0", "何処", 0, false, null)), mapOf("L1:0:word" to "どこ"))
        assertEquals("どこ", r.readingById["L1:0"])
        assertTrue(r.readings.single().manual)
    }
}
