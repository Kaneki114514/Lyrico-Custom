package com.lonx.lyrico.domain.ttmlstudio

import org.junit.Assert.*
import org.junit.Test
import com.lonx.lyrico.domain.lyrics.document.TtmlXml

class StudioRoundTripTest {
    @Test fun preservesWordTimingAndManualColorAcrossRoundTrip() {
        val raw = """<tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
            <head><metadata><ttm:agent type="person" xml:id="v1"/></metadata></head>
            <body><div><p ttm:agent="v1" begin="00:00:01.000" end="00:00:03.000"><span begin="00:00:01.000" end="00:00:02.000">一人</span><span begin="00:00:02.000" end="00:00:03.000">です</span></p></div></body></tt>"""
        val result = TtmlStudioEngine.convert(TtmlStudioRequest(raw,
            manualForegroundHex = "#BBDDEE", manualGlowHex = "#AABBFF",
            onlineReadings = listOf(JapaneseReadingEntry("一人", "ひとり"))))
        assertTrue(result.report.canExport)
        assertEquals("一人です", result.previewLines.single().original)
        assertEquals("ひとり", result.readings.single().reading)
        val output = result.outputTtml
        assertTrue(output.contains("#BBDDEE"))
        assertTrue(output.contains("#AABBFF"))
        val doc = TtmlXml.parse(output)
        assertEquals("v1", doc.getElementsByTagNameNS("*", "p").item(0).attributes.getNamedItem("ttm:agent").nodeValue)
        val spans = doc.getElementsByTagNameNS("*", "span")
        val times = (0 until spans.length).map { spans.item(it) }.filter { it.attributes.getNamedItem("begin") != null }
            .map { it.attributes.getNamedItem("begin").nodeValue to it.attributes.getNamedItem("end").nodeValue }
        assertEquals(listOf("00:00:01.000" to "00:00:02.000", "00:00:02.000" to "00:00:03.000"), times)
        assertEquals("一人です", StudioDraft.displayLines(output).single().original)
    }
}
