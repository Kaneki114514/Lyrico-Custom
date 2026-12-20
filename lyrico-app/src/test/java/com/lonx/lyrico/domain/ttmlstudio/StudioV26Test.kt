package com.lonx.lyrico.domain.ttmlstudio

import com.lonx.lyrico.data.lyrics.*
import com.lonx.lyrico.data.song.search.*
import com.lonx.lyrico.domain.lyrics.document.TtmlXml
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class StudioV26Test {
    private val sample = """<tt xmlns="http://www.w3.org/ns/ttml" xmlns:tts="http://www.w3.org/ns/ttml#styling"
        xmlns:ttm="http://www.w3.org/ns/ttml#metadata" xmlns:itunes="http://music.apple.com/lyric-ttml-internal">
        <head><metadata><itunes:iTunesMetadata><itunes:translations><itunes:translation>
        <itunes:text for="L1">蓝天</itunes:text></itunes:translation></itunes:translations>
        <itunes:transliterations><itunes:transliteration><itunes:text for="L1">aozora</itunes:text>
        </itunes:transliteration></itunes:transliterations></itunes:iTunesMetadata></metadata></head>
        <body><div><p begin="00:00:01.000" end="00:00:02.000" itunes:key="L1" tts:color="#FFCCBB"><span tts:ruby="container"><span tts:ruby="base" begin="00:00:01.000" end="00:00:02.000">青空</span><span tts:ruby="text" tts:color="#FF9988">あおぞら</span></span><span ttm:role="x-roman">ao zora</span></p>
        <p begin="00:00:03.000" end="00:00:04.000" itunes:key="L2">またね</p></div></body></tt>"""

    @Test fun selectedTracksPreserveRubyAndColorsButRemoveBothRomanFormats() {
        val policy = StudioTracks.from(LyricsRenderConfig(LyricsFormat.TTML, false, true, false))
        val output = policy.output(sample)
        assertFalse(output.contains("aozora"))
        assertFalse(output.contains("ao zora"))
        val line = StudioDraft.displayLines(output).first()
        assertEquals("蓝天", line.translation)
        assertEquals("青空", line.original)
        assertEquals("あおぞら", line.runs.single().note)
        assertEquals("#FFCCBB", line.runs.single().color)
        assertEquals("#FF9988", line.runs.single().noteColor)
        assertEquals(sample, StudioTracks(true, true, false).output(sample))
        assertTrue(StudioTracks(false, false, false).output(sample).contains("あおぞら"))
        assertFalse(StudioTracks(false, false, false).output(sample).contains("蓝天"))
    }

    @Test fun onlyTranslationFallsBackPerLineAndKeepsLineTimes() {
        val out = StudioTracks(true, true, true).output(sample)
        assertEquals(listOf("蓝天", "またね"), StudioDraft.displayLines(out).map { it.original })
        assertTrue(StudioDraft.translationTexts(out).isEmpty())
        assertFalse(out.contains("aozora"))
        assertEquals("00:00:01.000", TtmlXml.parse(out).getElementsByTagNameNS("*","p").item(0)
            .attributes.getNamedItem("begin").nodeValue)
    }

    @Test fun repeatedLineUsesSongOccurrenceAndNeverGuessesAnAmbiguousExcerpt() {
        val a = "騙し騙しで良いの"
        val html = """<div class="hiragana">騙し騙しで<ruby>良<rt>い</rt></ruby>いの
            間奏騙し騙しで<ruby>良<rt>よ</rt></ruby>いの</div>"""
        val page = UtaTenFurigana.entriesFromHtml(html) as UtaTenPageReadings
        val offsets = page.locateLines(listOf(a, "間奏", a))
        val at = a.indexOf('良')
        assertEquals("い", page.lineMatches(a, offsets[0])[at]?.reading)
        assertEquals("よ", page.lineMatches(a, offsets[2])[at]?.reading)
        assertNull(page.locateLines(listOf(a))[0])
        assertNull(page.lineMatches(a)[at])
    }

    @Test fun irregularMixedReadingKeepsSoundsAndOriginalTiming() {
        val entry = JapaneseReadingEntry("武者震い", "はいてんしょん")
        val leaves = entry.surface.mapIndexed { i, ch -> RubyLeaf("L1:$i", ch.toString(), i, false, null) }
        val result = JapaneseRubyPerKanjiResolver.resolve("L1", entry.surface, leaves, emptyMap(), listOf(entry))
        assertEquals(entry.reading, result.readingById.values.joinToString(""))
        assertEquals(3, result.readings.size)
        assertTrue(result.readings.all { it.resolved && it.review })
        assertFalse(result.readingById.containsKey("L1:3"))
        val single = JapaneseRubyPerKanjiResolver.resolve("L1", entry.surface,
            listOf(RubyLeaf("L1:0", entry.surface, 0, false, null)), emptyMap(), listOf(entry))
        assertEquals(entry.reading, single.readingById["L1:0"])
    }

    @Test fun inlineDonorUsesTheCorrectOriginalAndNeverTreatsRomajiAsTranslation() {
        val xml = """<tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
            <body><div><p begin="00:00:01.000" end="00:00:02.000">星<span ttm:role="x-translation">星星</span>
            <span ttm:role="x-roman">hoshi</span></p></div></body></tt>"""
        val payload = LyricsResult(emptyMap(), emptyList(), null, null, rawTtml = xml)
        val out = LyricFusion.render(payload, true)
        assertFalse(out.contains("hoshi"))
        assertEquals("星", StudioDraft.displayLines(out).single().original)
        assertEquals(listOf("星星"), StudioDraft.translationTexts(out))
        assertTrue(FusionCandidates.hasTranslation(payload))
        assertFalse(FusionCandidates.hasTranslation(payload.copy(rawTtml = xml.replace("星星", "//"))))
    }

    @Test fun repairOnlyTouchesChosenTranslation() {
        val lines = StudioDraft.displayLines(StudioTracks.bilingual.output(sample))
        val plan = LyricFusion.Plan(StudioTracks(false, false, false).output(sample), lines,
            listOf(TtmlPreviewLine("D1","相違","待修改", emptyList())), listOf("相違"), intArrayOf(-1))
        assertEquals(1, plan.applyEdits(emptyMap()).review.size)
        val repaired = plan.applyEdits(mapOf(0 to 1), mapOf(0 to "再见"))
        assertTrue(repaired.review.isEmpty())
        assertEquals(listOf("再见"), StudioDraft.translationTexts(repaired.xml))
        assertEquals("またね", StudioDraft.displayLines(repaired.xml).last().original)
    }

    @Test fun translationSearchRetriesShorterTitleWithoutAcceptingAnotherSinger() = runBlocking {
        val title = "愛にできることはまだあるかい"
        val artist = "RADWIMPS"
        val history = mutableListOf<String>()
        val source = object : SearchSource {
            override val id = "fake"
            override val name = "Fake"
            override suspend fun searchSongs(keyword: String, page: Int, separator: String, pageSize: Int): List<SongSearchResult> {
                history += keyword
                return if (keyword == title.take(8)) listOf(SongSearchResult("1", id, name, title, artist))
                    else listOf(SongSearchResult("2", id, name, title, "Other"))
            }
            override suspend fun getLyrics(song: SongSearchResult): LyricsResult? = null
            override suspend fun searchCovers(keyword: String, page: Int, pageSize: Int) = emptyList<SongSearchResult>()
        }
        val hits = FusionCandidates.search(source, title, title, artist, null, 1, true, true)
        assertEquals(artist, hits.first().song.artist)
        assertTrue(title.take(8) in history)
        assertFalse(FusionCandidates.sameSong(hits.last().song, title, artist))
        assertEquals(listOf("custom"), FusionCandidates.queries("custom", title, artist))
    }
}
