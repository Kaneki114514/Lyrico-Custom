package com.lonx.lyrico.domain.ttmlstudio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UtaTenFuriganaTest {
    @Test
    fun parsesUtaTenRubySpansLongestFirstAndKeepsOnlyKanaReadings() {
        val html = """
            <html><body>
              <div class="lyricBody ">
                やんちゃな<span class="ruby"><span class="rb">焼</span><span class="rt" data-nosnippet>や</span></span>きだんご<br />
                <span class="ruby"><span class="rb">大家族</span><span class="rt" data-nosnippet>だいかぞく</span></span><br />
                <span class="ruby"><span class="rb">夢見</span><span class="rt">ゆめみ</span></span><br />
                <span class="ruby"><span class="rb">漢字</span><span class="rt">かんじ</span></span>
                <span class="ruby"><span class="rb">漢字</span><span class="rt">かんじ</span></span>
                <span class="ruby"><span class="rb">不可</span><span class="rt">NG</span></span>
              </div>
              <div>other content</div>
            </body></html>
        """.trimIndent()
        val entries = UtaTenFurigana.entriesFromHtml(html)
        assertEquals("大家族", entries.first().surface)
        assertEquals("だいかぞく", entries.first().reading)
        assertTrue(entries.any { it.surface == "焼" && it.reading == "や" })
        assertTrue(entries.any { it.surface == "夢見" && it.reading == "ゆめみ" })
        assertEquals(1, entries.count { it.surface == "漢字" })
        assertTrue(entries.none { it.surface == "不可" })
    }

    @Test
    fun missingOrChangedPageReturnsNoEntriesInsteadOfInventingResults() {
        assertTrue(UtaTenFurigana.entriesFromHtml("<html>blocked</html>").isEmpty())
        assertTrue(UtaTenFurigana.entriesFromHtml("<div class=\"lyricBody\"><p>No ruby</p></div>").isEmpty())
    }
}
