package com.lonx.lyrico.domain.ttmlstudio

import com.lonx.lyrico.data.lyrics.LyricsResult
import com.lonx.lyrico.data.song.search.SearchSource
import com.lonx.lyrico.data.song.search.SongSearchResult
import com.lonx.lyrico.domain.lyrics.document.TtmlXml
import com.lonx.lyrico.plugin.source.APPLE
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class FusionSourceTest {
    private fun xml(rows: String, extra: String = "") = """<tt xmlns="http://www.w3.org/ns/ttml"
        xmlns:itunes="http://music.apple.com/lyric-ttml-internal" xmlns:tts="http://www.w3.org/ns/ttml#styling">
        <body><div $extra>$rows</div></body></tt>"""

    @Test fun rubyWithoutTimeInheritsLineButChangedTimingStillFails() {
        val raw = xml("""<p begin="1s" end="4s">雨が</p>""")
        val note = """<span tts:ruby="container"><span tts:ruby="base">雨</span><span tts:ruby="text">あめ</span></span>"""
        val edited = raw.replace("雨", note)
        fun failures(after: String) = TtmlStudioValidator.sourceProtection(TtmlXml.parse(raw), TtmlXml.parse(after))
        assertTrue(failures(edited).isEmpty())
        assertTrue(failures(edited.replace("1s", "2s")).isNotEmpty())
        assertTrue(failures(edited.replace("雨", "雪")).isNotEmpty())
        assertTrue(failures(edited.replace("tts:ruby=\"base\"", "tts:ruby=\"base\" begin=\"1s\" end=\"3s\"")).isNotEmpty())
    }

    @Test fun creditsBeforeAppleVocalsDoNotShiftTheWordOrItsTranslation() {
        val original = xml("""<p begin="0s" end="1s">Intro</p>
            <p begin="4s" end="6s" itunes:key="A"><span begin="4s" end="6s">青い雨</span></p>
            <p begin="6s" end="7s">Chorus</p>""", """itunes:song-part="Intro" """)
        val qq = xml("""<p begin="0s" end="1s">AIZO - King Gnu</p><p begin="1s" end="2s">词：甲</p>
            <p begin="2s" end="3s">曲：乙</p><p begin="3s" end="4s">编曲：丙</p>
            <p begin="4s" end="6s">青い雨</p>""")
        val donor = StudioDraft.merge(qq, mapOf(4 to "蓝色的雨"))
        val clean = FusionDocument.clean(original, APPLE)
        val merged = FusionDocument.withCredits(clean, donor, "AIZO", "King Gnu")
        assertFalse(merged.contains("Intro"))
        assertFalse(merged.contains("Chorus"))
        val result = LyricFusion.preview(merged, donor, "AIZO", "King Gnu")
        assertEquals(listOf("AIZO - King Gnu","词：甲","曲：乙","编曲：丙","青い雨"),result.lines.map { it.original })
        assertEquals("蓝色的雨",result.lines.last().translation)
        assertEquals("A",result.lines.last().lineKey)
        val word = TtmlXml.parse(result.xml).getElementsByTagNameNS("*","span").item(0) as org.w3c.dom.Element
        assertEquals("4s",word.getAttribute("begin"))
        assertEquals("6s",word.getAttribute("end"))
        val immediate = clean.replace("4s","0s")
        assertEquals(immediate, FusionDocument.withCredits(immediate, donor, "AIZO", "King Gnu"))
    }

    @Test fun qqSearchKeepsTheRightSingerAndLoadsOneCompleteVersion() = runBlocking {
        val song = SongSearchResult("one", FusionCandidates.QQ, "QQ", "forget-me-not", "ReoNa")
        val full = StudioDraft.merge(xml("""<p begin="1s" end="4s">雨が降る</p>"""), mapOf(0 to "下雨了"))
        var calls = 0
        val source = object : SearchSource {
            override val id = FusionCandidates.QQ
            override val name = "QQ"
            override suspend fun searchSongs(keyword: String, page: Int, separator: String, pageSize: Int) =
                listOf(song.copy(id = "other", artist = "尾崎豊"), song)
            override suspend fun getLyrics(song: SongSearchResult): LyricsResult {
                calls++
                return LyricsResult(emptyMap(), emptyList(), null, null, rawTtml = full)
            }
            override suspend fun searchCovers(keyword: String, page: Int, pageSize: Int) = emptyList<SongSearchResult>()
        }
        val hit = FusionCandidates.search(source, song.title, song.title, song.artist, null, 1, true, true, true).first()
        assertEquals(song, hit.song)
        assertEquals(0, calls)
        val plan = FusionSession(listOf(source)).version(hit, "", song.title, song.artist, false).full
        assertEquals(1, calls)
        assertTrue(plan.rows.isEmpty())
        assertEquals("下雨了", plan.lines.single().translation)
        assertFalse(FusionCandidates.sameVersion(hit, FusionHit(song.copy(id = "live"))))
    }

    @Test fun targetCorrectionsSurviveManualAssignmentAndUndo() {
        val base = xml("""<p begin="1s" end="2s" itunes:key="L1">青空</p>
            <p begin="2s" end="3s" itunes:key="L2">またね</p>""")
        val local = StudioDraft.merge(base, mapOf(0 to "原有译文"))
        val lines = StudioDraft.displayLines(local)
        val plan = LyricFusion.Plan(local, lines,
            listOf(lines[1].copy(translation = "再见")), listOf("またね"), intArrayOf(-1))
        val change = mapOf("L1" to LyricFusion.Correction("手改", emptySet()))
        val matched = plan.applyEdits(mapOf(0 to 1), corrected = change)
        assertEquals(listOf("手改", "再见"), StudioDraft.translationTexts(matched.xml))
        val appended = plan.applyEdits(mapOf(0 to 0), corrected = change)
        assertEquals("手改 再见", appended.lines.first().translation)
        val undone = plan.applyEdits(emptyMap(), corrected = change)
        assertEquals(listOf("手改"), StudioDraft.translationTexts(undone.xml))
        val cleared = plan.applyEdits(mapOf(0 to 1), corrected =
            mapOf("L1" to LyricFusion.Correction("", emptySet())))
        assertEquals(listOf("再见"), StudioDraft.translationTexts(cleared.xml))
        assertNull(cleared.lines.first().translation)
    }
}
