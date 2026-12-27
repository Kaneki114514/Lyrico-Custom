package com.lonx.lyrico.domain.ttmlstudio

import com.lonx.lyrico.data.lyrics.LyricsResult
import com.lonx.lyrico.data.lyrics.LyricsLine
import com.lonx.lyrico.data.lyrics.LyricsWord
import com.lonx.lyrico.data.song.search.SearchSource
import com.lonx.lyrico.data.song.search.SongSearchResult
import com.lonx.lyrico.plugin.source.APPLE
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class V41Test {
    private val album = "2+0+2+1+3+1+1= 10 years 10 songs"
    private fun hit(id: String, artist: String = "RADWIMPS", record: String = "", title: String = "カイコ") =
        FusionHit(SongSearchResult(id, id, id, title, artist, album = record))

    @Test fun crossSourceRanking() {
        val candidates = listOf(hit("one", "DECO*27 / 初音ミク"), hit("album", "Other", album),
            hit("pair", record = "Other"), hit("three", "ＲＡＤｗｉｍｐｓ", "2021311 10 YEARS 10 SONGS"))
        val result = FusionCandidates.ranked(candidates, "ｶｲｺ", "radwimps", album)
        assertEquals(listOf("three", "pair", "album", "one"), result.map { it.song.id })
        assertTrue(result.last().checkArtist)
        assertNull(FusionCandidates.select(result.takeLast(1), "カイコ", "RADWIMPS"))
    }

    @Test fun singleFieldsAndAliases() {
        val candidates = listOf(hit("other", "Other", "Other", "Other"), hit("right", record = album))
        for ((n, a, b) in listOf(Triple("かいこ", "", ""), Triple("", "radw", ""), Triple("", "", "10 years"))) {
            val result = FusionCandidates.ranked(candidates, n, a, b)
            assertEquals("right", result.first().song.id)
            assertEquals(1, result.first().relevance / 100)
            assertEquals(0, result.last().relevance)
            assertNull(FusionCandidates.select(result, n, a, b))
        }
        assertEquals(2, FusionCandidates.ranked(listOf(hit("pair")), "カイコ", "RADWIMPS", album).single().relevance / 100)
    }

    private val blank = LyricsResult(emptyMap(), emptyList(), null, null)
    @Test fun timingNeedsEvidence() {
        fun xml(body: String) = blank.copy(rawTtml = """<tt><body><p begin="1s" end="3s">$body</p></body></tt>""").timingLabel()
        assertEquals("逐行", xml("""<span begin="1s">A</span>"""))
        assertEquals("逐行", xml("""<span begin="1s" end="3s">AB</span>"""))
        assertEquals("逐字", xml("""<span begin="1s" end="2s">A</span><span begin="2s" end="3s">B</span>"""))
        assertEquals("逐字", blank.copy(original = listOf(LyricsLine(100, 200,
            listOf(LyricsWord(100, 150, "A"), LyricsWord(150, 200, "B"))))).timingLabel())
        assertEquals("纯文本", blank.copy(rawPlainLrc = "ABC").timingLabel())
        assertEquals("逐行", blank.copy(rawPlainLrc = "[00:01.00]A").timingLabel())
        assertEquals("未确认", blank.timingLabel())
    }

    @Test fun hostFiveVersionEvidence() {
        val parser = com.lonx.lyrico.plugin.source.PluginJsonParser(kotlinx.serialization.json.Json)
        val tags = """{"ti":"A","ar":"Artist","al":"Record","date":"2000"}"""
        val versions = parser.parseLyricsCandidates(
            """[{"tags":$tags,"original":[[0,300,"AB"]]},
                {"tags":$tags,"original":[[0,300,[[0,100,"A"],[100,300,"B"]]]],
                "translated":[[0,300,"CD"]]}]""", APPLE, "Fake", hit(APPLE).song, true)
        assertEquals(listOf("逐行", "逐字"), versions.map { it.lyrics.timingLabel() })
        assertTrue(versions.last().lyrics.translated?.isNotEmpty() == true)
        assertTrue(versions.last().song.id.endsWith(":lyrics:1"))
    }

    @Test fun interactiveFallbackDeduplicates() = runBlocking {
        val calls = mutableListOf<String>()
        val source = object : SearchSource {
            override val id = "fake"
            override val name = "Fake"
            override suspend fun searchSongs(keyword: String, page: Int, separator: String, pageSize: Int): List<SongSearchResult> {
                calls += keyword
                val wrong = hit("one", "Other").song
                return if (keyword == "カイコ") listOf(wrong, hit("pair").song) else listOf(wrong)
            }
            override suspend fun getLyrics(song: SongSearchResult): LyricsResult? = null
            override suspend fun searchCovers(keyword: String, page: Int, pageSize: Int) = emptyList<SongSearchResult>()
        }
        val result = FusionCandidates.search(source, "カイコ RADWIMPS", "カイコ", "RADWIMPS", null,
            1, bySong = true, translation = false, interactive = true)
        assertEquals(listOf("カイコ RADWIMPS", "カイコ"), calls)
        assertEquals(listOf("pair", "one"), result.map { it.song.id })
    }

    @Test fun emptyAndFailedLookupsDiffer() = runBlocking {
        var calls = 0
        val source = object : SearchSource {
            override val id = APPLE
            override val name = "Fake"
            override suspend fun searchSongs(keyword: String, page: Int, separator: String, pageSize: Int) =
                emptyList<SongSearchResult>()
            override suspend fun getLyrics(song: SongSearchResult): LyricsResult? {
                calls++
                if (calls == 1) throw java.io.IOException()
                return null
            }
            override suspend fun searchCovers(keyword: String, page: Int, pageSize: Int) = emptyList<SongSearchResult>()
        }
        val session = FusionSession(listOf(source))
        suspend fun check() = runCatching { session.load(hit(APPLE), false) }.exceptionOrNull()
        assertTrue(check() is java.io.IOException)
        repeat(2) { assertTrue(check() is NoLyrics) }
        assertEquals(2, calls)
    }
}
