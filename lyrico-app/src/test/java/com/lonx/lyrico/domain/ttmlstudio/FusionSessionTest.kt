package com.lonx.lyrico.domain.ttmlstudio

import com.lonx.lyrico.data.lyrics.*
import com.lonx.lyrico.data.song.search.*
import com.lonx.lyrico.domain.lyrics.document.TtmlXml
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class FusionSessionTest {
    private val xml = """<tt xmlns="http://www.w3.org/ns/ttml" xmlns:itunes="http://music.apple.com/lyric-ttml-internal">
        <head><metadata><itunes:iTunesMetadata><itunes:translations><itunes:translation>
        <itunes:text for="L1">蓝天</itunes:text></itunes:translation></itunes:translations></itunes:iTunesMetadata></metadata></head>
        <body><div><p begin="00:00:01.000" end="00:00:02.000" itunes:key="L1">青空</p>
        <p begin="00:00:03.000" end="00:00:04.000" itunes:key="L2">またね</p></div></body></tt>"""

    private fun plan(text: String) = LyricFusion.Plan(xml, StudioDraft.displayLines(xml),
        listOf(TtmlPreviewLine("D1", "青空", text, emptyList())), listOf("青空"), intArrayOf(0))

    @Test fun conflictRequiresExplicitChoiceAndKeepsTiming() {
        val p = plan("天空")
        assertEquals(1, p.applyEdits(emptyMap()).review.size)
        assertEquals(xml, p.applyEdits(mapOf(0 to LyricFusion.SKIP)).xml)
        val result = p.applyEdits(mapOf(0 to 0))
        assertTrue(result.review.isEmpty())
        assertEquals(listOf("蓝天 天空"), StudioDraft.translationTexts(result.xml))
        val doc = TtmlXml.parse(result.xml)
        assertEquals(1, doc.getElementsByTagNameNS("*", "translation").length)
        assertEquals("00:00:01.000", doc.getElementsByTagNameNS("*", "p").item(0).attributes.getNamedItem("begin").nodeValue)
    }

    @Test fun repeatedTranslationDoesNotCreateNewTrack() {
        assertEquals(xml, plan("蓝天").applyEdits(emptyMap()).xml)
        val result = plan("再见").applyEdits(mapOf(0 to 1))
        assertEquals(listOf("蓝天", "再见"), StudioDraft.translationTexts(result.xml))
        assertEquals(1, TtmlXml.parse(result.xml).getElementsByTagNameNS("*", "translation").length)
    }

    @Test fun timedTranslationCannotBeFlattened() {
        val timed = xml.replace("蓝天", """<span begin="00:00:01.000">蓝天</span>""")
        assertTrue(runCatching { StudioDraft.merge(timed, mapOf(0 to "天空")) }.exceptionOrNull() is IllegalArgumentException)
    }

    @Test fun exactSongWithoutTranslationDoesNotEndSearch() = runBlocking {
        val title = "愛にできることはまだあるかい"
        val artist = "RADWIMPS"
        val requests = mutableListOf<String>()
        val source = object : SearchSource {
            override val id = "fake"
            override val name = "Fake"
            override suspend fun searchSongs(keyword: String, page: Int, separator: String, pageSize: Int) =
                listOf(SongSearchResult("wrong", id, name, title, "Other"),
                    SongSearchResult(if (keyword == title.take(8)) "translated" else "empty", id, name, title, artist))
            override suspend fun getLyrics(song: SongSearchResult): LyricsResult {
                requests += song.id
                return LyricsResult(emptyMap(), emptyList(), null, null,
                    rawTtml = if (song.id == "empty") StudioTracks(false, false, false).output(xml) else xml)
            }
            override suspend fun searchCovers(keyword: String, page: Int, pageSize: Int) = emptyList<SongSearchResult>()
        }
        val hits = FusionCandidates.search(source, title, title, artist, null, 1, true, true, true)
        assertEquals("translated", hits.first().song.id)
        FusionSession(listOf(source)).load(hits.first(), true)
        assertEquals(listOf("empty", "translated"), requests)
    }
}
