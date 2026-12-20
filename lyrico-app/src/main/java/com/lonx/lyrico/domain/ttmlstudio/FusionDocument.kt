package com.lonx.lyrico.domain.ttmlstudio

import com.lonx.lyrico.domain.lyrics.LyricsTimestamp
import com.lonx.lyrico.domain.lyrics.document.TtmlTime
import com.lonx.lyrico.domain.lyrics.document.TtmlXml
import com.lonx.lyrico.plugin.source.APPLE
import org.w3c.dom.Element

/** Source-specific edits happen once, before the editor establishes its protected baseline. */
internal object FusionDocument {
    private fun Element.nodes(tag: String): List<Element> {
        val list = getElementsByTagNameNS("*", tag)
        return List(list.length) { list.item(it) as Element }
    }

    private val section = Regex("""(?i)(intro|outro|verse|pre[- ]?chorus|chorus|post[- ]?chorus|bridge|interlude|instrumental|refrain|hook|solo|breakdown)(?:\s+\d+)?""")
    private fun isMarker(p: Element): Boolean {
        val text = TtmlDomEditor.surfaceText(p).trim()
        if (!section.matches(text.trim('[', ']', '【', '】', '(', ')', ' ', ':', '：'))) return false
        // Keep e.g. a word-timed sung "Solo".
        return p.nodes("span").none { it.hasAttribute("begin") || it.hasAttribute("end") } &&
            (text.startsWith("[") || text.startsWith("【") ||
                !text.equals("solo", true) && !text.equals("bridge", true) && !text.equals("hook", true))
    }

    private fun Element.lineId() = with(TtmlDomEditor) { this@lineId.attributeLocal(StudioNames.ITUNES, "key") }
    private fun bindImplicitIds(rows: List<Element>) {
        rows.forEachIndexed { i, p ->
            if (p.lineId().isNullOrBlank()) p.setAttributeNS(StudioNames.ITUNES, "itunes:key", "L${i+1}")
        }
    }

    fun clean(xml: String, plugin: String): String {
        if (plugin != APPLE || !xml.trimStart().removePrefix("\uFEFF").trimStart().startsWith("<")) return xml
        val doc = TtmlXml.parse(xml)
        val root = doc.documentElement
        val body = root.nodes("body").firstOrNull() ?: return xml
        var changed = false
        for (el in body.nodes("div") + body.nodes("p") + body) {
            for (i in el.attributes.length - 1 downTo 0) {
                val attr = el.attributes.item(i)
                if (attr.localName in setOf("songPart", "song-part")) {
                    el.removeAttributeNode(attr as org.w3c.dom.Attr)
                    changed = true
                }
            }
        }
        val rows = body.nodes("p")
        val markers = rows.filter(::isMarker)
        if (markers.isNotEmpty() && markers.size < rows.size) {
            bindImplicitIds(rows)
            val ids = markers.mapNotNull { it.lineId() }.toSet()
            root.nodes("text").filter { it.getAttribute("for") in ids &&
                it.parentNode.localName in setOf("translation", "transliteration") }.forEach { it.parentNode.removeChild(it) }
            markers.forEach { it.parentNode.removeChild(it) }
            changed = true
        }
        return if (changed) TtmlXml.write(doc) else xml
    }

    fun withCredits(base: String, donor: String, title: String, artist: String): String {
        val source = StudioDraft.displayLines(donor)
        val header = source.take(16).withIndex().takeWhile { (index, line) ->
            TtmlDomEditor.isNonSungLine(line.original, title, artist, index)
        }.map { it.value }.distinctBy { songKey(it.original) }
        if (header.isEmpty() || header.size == source.size) return base
        val doc = TtmlXml.parse(base)
        val body = doc.documentElement.nodes("body").firstOrNull() ?: return base
        val rows = body.nodes("p")
        val first = rows.firstOrNull() ?: return base
        if (rows.any { it.getAttribute("begin").isNotBlank() &&
                TtmlTime.parseMsOrNull(it.getAttribute("begin")) == null }) return base
        val existing = rows.take(16).map { TtmlDomEditor.surfaceText(it).trim() }
            .withIndex().takeWhile { (i, line) -> TtmlDomEditor.isNonSungLine(line, title, artist, i) }
            .map { songKey(it.value) }.toSet()
        val credits = header.filterNot { songKey(it.original) in existing }
        if (credits.isEmpty()) return base
        val end = (listOf(first) + first.nodes("span")).mapNotNull {
            TtmlTime.parseMsOrNull(it.getAttribute("begin"))
        }.minOrNull() ?: return base
        val bodyStart = TtmlTime.parseMsOrNull(body.getAttribute("begin")) ?: 0L
        val begin = if (end - bodyStart >= credits.size * 200L) bodyStart else 0L
        if (rows.drop(1).any { (TtmlTime.parseMsOrNull(it.getAttribute("begin")) ?: end) < end }) return base
        if (end - begin < credits.size.toLong()) return base
        bindImplicitIds(rows)
        val used = rows.mapNotNull { it.lineId() }.toMutableSet()
        if (used.size != rows.size) return base
        val intro = doc.createElementNS(StudioNames.TTML, "div")
        val proposed = credits.map { it.startMs ?: -1L }
        val fits = proposed.first() >= begin && proposed.last() < end &&
            proposed.zipWithNext().all { (a, b) -> a < b }
        val times = if (fits) proposed else credits.indices.map { begin + (end - begin) * it / credits.size }
        credits.forEachIndexed { index, row ->
            val p = doc.createElementNS(StudioNames.TTML, "p")
            var id = "QQCredit${index + 1}"
            while (!used.add(id)) id += "_"
            p.setAttributeNS(StudioNames.ITUNES, "itunes:key", id)
            p.setAttribute("begin", LyricsTimestamp.formatTtml(times[index]))
            p.setAttribute("end", LyricsTimestamp.formatTtml(times.getOrNull(index + 1) ?: end))
            p.textContent = row.original
            intro.appendChild(p)
        }
        if (begin < bodyStart) body.setAttribute("begin", LyricsTimestamp.formatTtml(begin))
        body.insertBefore(intro, body.firstChild)
        return TtmlXml.write(doc)
    }
}
