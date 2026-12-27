package com.lonx.lyrico.domain.ttmlstudio

import com.lonx.lyrico.domain.lyrics.document.TtmlXml
import com.lonx.lyrico.domain.lyrics.document.TtmlTime
import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.Node

/** Only explicit text edits may change the source used for subsequent validation. */
internal object StudioDraft {
    private fun Node.elements(name: String): List<Element> {
        val nodes = when (this) {
            is Document -> getElementsByTagNameNS("*", name)
            is Element -> getElementsByTagNameNS("*", name)
            else -> return emptyList()
        }
        return List(nodes.length) { nodes.item(it) as Element }
    }

    private fun Element.child(ns: String, name: String): Element =
        elements(name).firstOrNull { it.parentNode == this && it.namespaceURI == ns }
            ?: ownerDocument.createElementNS(ns, name).also { appendChild(it) }

    private fun paragraphs(doc: Document) = doc.elements("body").flatMap { it.elements("p") }

    private fun key(p: Element, index: Int) = with(TtmlDomEditor) {
        p.attributeLocal(StudioNames.ITUNES, StudioNames.KEY)?.takeIf { it.isNotBlank() } ?: "L${index + 1}"
    }

    // Read-only preview avoids the export pipeline, validation and Ruby segmentation.
    fun displayLines(raw: String): List<TtmlPreviewLine> {
        if (raw.isBlank()) return emptyList()
        if (raw.trimStart().removePrefix("\uFEFF").trimStart().startsWith("<")) {
            val doc = TtmlXml.parse(runCatching { normalizeDonor(raw) }.getOrDefault(raw))
            val translations = doc.elements("text").filter {
                (it.parentNode as? Element)?.localName == "translation"
            }.associate { it.getAttribute("for") to it.textContent.trim() }
            return paragraphs(doc).mapIndexed { i, p ->
                val id = key(p, i)
                DraftLineReader.read(p, id, translations[id]?.takeIf(LyricFusion::isTranslation))
            }.filter { it.original.isNotBlank() }
        }
        val stamp = Regex("""[<\[]\d{1,3}:\d{2}(?:[.:]\d+)?[>\]]|\[\d+,\d+\]|\(\d+,\d+(?:,\d+)?\)""")
        return raw.lineSequence().map { stamp.replace(it, "").trim() }
            .filter { it.isNotBlank() && !it.startsWith("[") }
            .mapIndexed { i, line -> TtmlPreviewLine("L$i", line, null, emptyList()) }.toList()
    }

    fun originalOnly(xml: String): String {
        val doc = TtmlXml.parse(xml)
        doc.elements("translations").filter { (it.parentNode as? Element)?.localName == "iTunesMetadata" }
            .forEach { it.parentNode.removeChild(it) }
        return TtmlXml.write(doc)
    }

    // Some plugins send inline translations, others use iTunes sidecar tracks.
    // Match explicit spans or a unique same-time paragraph; never infer by row number.
    fun normalizeDonor(xml: String): String {
        if (!xml.contains("x-translation")) return xml
        val doc = TtmlXml.parse(xml)
        fun role(e: Element) = with(TtmlDomEditor) { e.attributeLocal(StudioNames.TTM, "role") }.orEmpty()
        val pp = paragraphs(doc)
        val originals = pp.filter { role(it) != "x-translation" }
        val rows = mutableMapOf<Int, String>()
        val translations = (doc.elements("span") + pp).filter { role(it) == "x-translation" }
        for (node in translations) {
            val dest = if (node.localName == "span") {
                generateSequence(node.parentNode) { it.parentNode }.filterIsInstance<Element>()
                    .firstOrNull { it.localName == "p" }
            } else {
                val time = node.getAttribute("begin")
                originals.singleOrNull { time.isNotBlank() && it.getAttribute("begin") == time && role(it) != "x-bg" }
            }
            val at = if (dest == null) -1 else originals.indexOf(dest)
            val value = node.textContent.trim()
            if (LyricFusion.isTranslation(value)) {
                require(at >= 0) { "译文时间与原文无法唯一对应" }
                rows[at] = listOfNotNull(rows[at], value).joinToString(" ")
            }
            node.parentNode.removeChild(node)
        }
        val existing = doc.elements("text").filter { (it.parentNode as? Element)?.localName == "translation" }
            .associate { it.getAttribute("for") to it.textContent.trim() }
        val newRows = rows.filter { (index, value) ->
            val prev = existing[key(originals[index], index)]
            require(prev == null || value == prev) { "存在冲突的翻译轨，请更换版本" }
            prev == null
        }
        if (newRows.isNotEmpty() && existing.isNotEmpty()) {
            val track = doc.elements("translation").singleOrNull() ?: error("存在多条译轨，请更换版本")
            newRows.forEach { (index, value) ->
                val id = key(originals[index], index)
                originals[index].setAttributeNS(StudioNames.ITUNES, "itunes:key", id)
                val t = doc.createElementNS(StudioNames.ITUNES, "text")
                t.setAttribute("for", id)
                t.textContent = value
                track.appendChild(t)
            }
        } else appendTranslations(doc, newRows)
        return TtmlXml.write(doc)
    }

    fun translationTexts(xml: String): List<String> {
        val doc = TtmlXml.parse(xml)
        return doc.elements("text").filter { (it.parentNode as? Element)?.localName == "translation" }
            .map { it.textContent.trim() }.filter { it.isNotEmpty() }
    }

    fun edit(xml: String, line: TtmlPreviewLine, original: String, translation: String,
             inspect: ((String) -> Unit)? = null): String {
        val doc = TtmlXml.parse(xml)
        val index = paragraphs(doc).withIndex().single { key(it.value, it.index) == line.lineKey }
        val p = index.value
        require(TtmlDomEditor.surfaceText(p).trim() == line.original) { "原句已变化，请重新选择" }
        if (original != line.original) replaceText(p, original)
        if (inspect != null) {
            val times = p.elements("span").filter { it.hasAttribute("begin") && it.hasAttribute("end") &&
                it.elements("span").none { child -> child.hasAttribute("begin") } }
            inspect(times.joinToString("  ·  ") {
                "${TtmlDomEditor.surfaceText(it)}  ${it.getAttribute("begin")}–${it.getAttribute("end")}"
            }.ifBlank { "逐行时间保持不变" })
        }
        if (translation != line.translation.orEmpty()) {
            val existing = doc.elements("text").filter {
                (it.parentNode as? Element)?.localName == "translation" && it.getAttribute("for") == line.lineKey
            }
            require(existing.size <= 1) { "此句有多轨翻译，请先选择单一译轨" }
            val text = existing.firstOrNull()
            if (text == null) appendTranslations(doc, mapOf(index.index to translation))
            else {
                require(text.elements("*").isEmpty()) { "译文包含逐字时间，已保留原轨" }
                if (translation.isEmpty()) text.parentNode.removeChild(text) else text.textContent = translation
            }
        }
        return TtmlXml.write(doc)
    }

    fun merge(xml: String, rows: Map<Int, String>): String {
        val doc = TtmlXml.parse(xml)
        appendTranslations(doc, rows)
        return TtmlXml.write(doc)
    }

    private fun appendTranslations(doc: Document, rows: Map<Int, String>) {
        if (rows.isEmpty()) return
        val lines = paragraphs(doc)
        val keys = lines.mapIndexed { i, p -> key(p, i) }
        require(keys.distinct().size == keys.size) { "行标识重复，无法关联译文" }
        val ns = StudioNames.ITUNES
        val tracks = doc.elements("translation")
        require(tracks.size <= 1) { "存在多条译轨，请先选择要编辑的译轨" }
        val track = tracks.singleOrNull() ?: run {
            val root = doc.documentElement
            val head = root.elements("head").firstOrNull() ?: doc.createElementNS(StudioNames.TTML, "head").also {
                root.insertBefore(it, root.firstChild)
            }
            val group = head.elements("iTunesMetadata").firstOrNull()
                ?: head.child(StudioNames.TTML, "metadata").child(ns, "iTunesMetadata")
            val translations = group.child(ns, "translations")
            val track = doc.createElementNS(ns, "translation")
            track.setAttribute("type", "subtitle")
            track.setAttributeNS(StudioNames.XML, "xml:lang", "zh-Hans")
            translations.insertBefore(track, translations.firstChild)
            track
        }
        val existing = track.elements("text").groupBy { it.getAttribute("for") }
        for ((i, value) in rows.toSortedMap()) {
            val p = lines[i]
            if (!p.hasAttributeNS(ns, "key") && !p.hasAttributeNS(StudioNames.ITUNES_LEGACY, "key")) {
                p.setAttributeNS(ns, "itunes:key", keys[i])
            }
            val matches = existing[keys[i]].orEmpty()
            require(matches.size <= 1) { "同一行存在多条译文" }
            val old = matches.singleOrNull()
            if (value.isEmpty()) {
                if (old != null) {
                    require(old.elements("*").isEmpty()) { "不能清空带有逐字标记的译文" }
                    track.removeChild(old)
                }
                continue
            }
            if (old != null) {
                if (old.textContent == value) continue
                require(old.elements("*").isEmpty()) { "不能覆盖带有逐字标记的译文" }
                old.textContent = value
                continue
            }
            val text = doc.createElementNS(ns, "text")
            text.setAttribute("for", keys[i])
            text.textContent = value
            track.appendChild(text)
        }
    }

    private fun replaceText(p: Element, replacement: String) {
        require(replacement.isNotBlank()) { "原文不能为空" }
        val nodes = mutableListOf<Node>()
        fun walk(n: Node) {
            if (n is Element && n.getAttributeNS(StudioNames.TTS, "ruby") == "text") return
            if (n.nodeType == Node.TEXT_NODE || n.nodeType == Node.CDATA_SECTION_NODE) nodes += n
            else for (i in 0 until n.childNodes.length) walk(n.childNodes.item(i))
        }
        walk(p)
        val before = nodes.joinToString("") { it.nodeValue }
        val after = before.takeWhile { it.isWhitespace() } + replacement + before.takeLastWhile { it.isWhitespace() }
        // Align Unicode scalars, then assign each edit gap to its local source intervals.
        val old = before.codePoints().toArray()
        val next = after.codePoints().toArray()
        require(old.isNotEmpty() && old.size.toLong() * next.size <= 4_000_000) { "单行过长，请分段校对" }
        val owners = nodes.flatMap { n -> List(n.nodeValue.codePointCount(0, n.nodeValue.length)) { n } }
        val table = Array(old.size + 1) { IntArray(next.size + 1) }
        for (i in old.indices.reversed()) for (j in next.indices.reversed()) {
            table[i][j] = if (old[i] == next[j]) table[i + 1][j + 1] + 1
                else maxOf(table[i + 1][j], table[i][j + 1])
        }
        val output = nodes.associateWith { StringBuilder() }
        var i = 0
        var j = 0
        var a = 0
        var b = 0
        fun gap() {
            for (k in b until j) {
                val slot = if (a == i) maxOf(0, a - 1) else a + (k - b) * (i - a) / (j - b)
                output.getValue(owners[slot]).appendCodePoint(next[k])
            }
        }
        while (i < old.size && j < next.size) {
            if (old[i] == next[j]) {
                gap()
                output.getValue(owners[i]).appendCodePoint(next[j])
                a = ++i
                b = ++j
            } else if (table[i + 1][j] >= table[i][j + 1]) i++ else j++
        }
        i = old.size
        j = next.size
        gap()
        fun clock(e: Element, attr: String) = TtmlTime.parseMsOrNull(e.getAttribute(attr))
        for ((node, builder) in output) {
            val value = builder.toString()
            if (node.nodeValue == value) continue
            val span = node.parentNode as Element
            // Invalidate only a note whose actual base changed.
            generateSequence(span) { it.parentNode as? Element }.takeWhile { it != p }.toList()
                .filter { it.getAttributeNS(StudioNames.TTS, "ruby") == "base" }.forEach { base ->
                    val container = base.parentNode as Element
                    base.removeAttributeNS(StudioNames.TTS, "ruby")
                    container.parentNode.replaceChild(base, container)
                }
            val start = clock(span, "begin")
            val end = clock(span, "end")
            if (span == p || span.childNodes.length != 1 || start == null || end == null) {
                node.nodeValue = value
                continue
            }
            if (value.isEmpty()) {
                val left = span.previousSibling as? Element
                val right = span.nextSibling as? Element
                if (left != null && clock(left, "end") == start) left.setAttribute("end", span.getAttribute("end"))
                else if (right != null && clock(right, "begin") == end) right.setAttribute("begin", span.getAttribute("begin"))
                span.parentNode.removeChild(span)
                continue
            }
            val chars = value.codePoints().toArray()
            if (chars.size <= node.nodeValue.codePointCount(0, node.nodeValue.length)) {
                node.nodeValue = value
                continue
            }
            require(start >= (clock(p, "begin") ?: 0L) && end >= start && end <= (clock(p, "end") ?: Long.MAX_VALUE)) {
                "原时间超出句界，请先校对时间"
            }
            // Preserve the styled voice and any unique identifier on the original parent.
            span.textContent = ""
            span.removeAttribute("begin")
            span.removeAttribute("end")
            fun boundary(k: Int) = (start + (end - start) * k / chars.size).toString() + "ms"
            chars.forEachIndexed { k, point ->
                val child = p.ownerDocument.createElementNS(StudioNames.TTML, "span")
                child.setAttribute("begin", boundary(k))
                child.setAttribute("end", boundary(k + 1))
                child.textContent = String(Character.toChars(point))
                span.appendChild(child)
            }
        }
        require(TtmlDomEditor.surfaceText(p) == after) { "文本核对失败，已保留原句" }
    }
}
