package com.lonx.lyrico.domain.ttmlstudio

import com.lonx.lyrico.domain.lyrics.document.TtmlXml
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.system.measureTimeMillis

class V40Test {
    private fun xml(text: String, count: Int = 1, single: Boolean = false): String {
        val spans = if (single) """<span begin="0ms" end="1000ms">$text</span>"""
            else text.mapIndexed { i, c -> """<span begin="${i * 100}ms" end="${(i + 1) * 100}ms">$c</span>""" }.joinToString("")
        val row = """<p begin="0ms" end="2000ms" ttm:agent="v1">$spans</p>"""
        return """<tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata"><head><metadata><ttm:agent type="person" xml:id="v1"/></metadata></head><body><div>${row.repeat(count)}</div></body></tt>"""
    }

    private fun convert(raw: String, overrides: Map<String, String> = emptyMap()): TtmlStudioResult {
        val result = TtmlStudioEngine.convert(TtmlStudioRequest(raw, readingOverrides = overrides, applyColors = false))
        assertTrue(result.report.blockers.toString(), result.report.canExport)
        return result
    }

    @Test fun groupsAndClocks() {
        for (base in listOf("100", "１０００", "12345", "奇跡/軌跡", "軌跡／奇跡", "奇跡∕軌跡")) {
            for (single in listOf(true, false)) {
                val raw = xml(base + "回です", single = single)
                val first = convert(raw)
                val item = first.readings.first()
                assertEquals(base, item.base)
                val note = item.reading ?: "かり"
                val result = convert(raw, mapOf(item.id to note))
                val reread = convert(result.outputTtml)
                assertEquals(base, reread.readings.first().base)
                assertEquals(note, reread.previewLines.first().rubies.first().reading)
                assertTrue(TtmlStudioValidator.sourceProtection(TtmlXml.parse(raw), TtmlXml.parse(reread.outputTtml)).isEmpty())
                assertTrue(convert(raw, mapOf(item.id + "Off" to "1")).readings.size > first.readings.size)
            }
        }
        assertFalse(convert(xml("山/川です")).readings.any { '/' in it.base })
    }

    @Test fun manualGroupSplit() {
        val raw = xml("山川空です")
        val individual = mapOf("L1:0:k0" to "やま", "L1:1:k0" to "かわ")
        val id = ReadingGroups.id("L1", 0, 3)
        val merged = convert(raw, individual + (id to "そら"))
        assertEquals("山川空", merged.previewLines.single().rubies.single().base)
        val split = convert(raw, individual + ((id + "Off") to "1"))
        assertEquals(listOf("やま", "かわ"), split.readings.take(2).map { it.reading })
    }

    @Test fun textEdits() {
        val raw = xml("あB00え", 2)
        val row = StudioDraft.displayLines(raw).first()
        for (next in listOf("あ00え", "あBC00え", "あC00え", "始あB00え", "あB00え終", "あB🟢00え")) {
            val changed = StudioDraft.edit(raw, row, next, "测试翻译")
            val rows = StudioDraft.displayLines(convert(changed).outputTtml)
            assertEquals(next, rows.first().original)
            assertEquals("测试翻译", rows.first().translation)
            assertEquals("あB00え", rows.last().original)
            assertEquals(row.original, StudioDraft.displayLines(raw).first().original)
            assertTrue(changed.contains("ttm:agent=\"v1\""))
        }
    }

    @Test fun syntheticPage() {
        val html = """<h2>別名 歌詞</h2><h3><a href="/artist/lyric/x">A B</a></h3><div class="lyricBody"><div class="hiragana"><ruby>山<rt>やま</rt></ruby>をみるあいうえお</div></div>"""
        val found = UtaTenFurigana.pageLookup(html, "mock", "mock", "原名", "ＡＢ（歌手）")
        assertTrue(found.successful)
        assertTrue(found.artistMatches)
        assertTrue(UtaTenFurigana.verify(found, listOf("山をみるあいうえお")).successful)
        assertFalse(UtaTenFurigana.verify(found, listOf("川をながめている")).successful)
        assertTrue(UtaTenFurigana.sameTitle("Ａ. B (Live)", "ab"))
        assertTrue(UtaTenFurigana.advancedSearchUrl("a&b", "A+B").contains("a%26b"))
    }

    @Test fun largePreview() {
        val raw = xml("あいう山川abc00", 500)
        val preview = measureTimeMillis { assertEquals(500, StudioDraft.displayLines(raw).size) }
        val full = measureTimeMillis { assertEquals(500, convert(raw).previewLines.size) }
        println("Synthetic 500 rows 5000 spans preview=$preview ms full=$full ms")
    }
}
