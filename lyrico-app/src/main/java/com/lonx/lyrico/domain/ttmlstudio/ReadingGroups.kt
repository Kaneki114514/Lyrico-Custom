package com.lonx.lyrico.domain.ttmlstudio

import org.w3c.dom.Element
import org.w3c.dom.Node

/** Ranges are UTF-16 offsets in the displayed line, independent of timed-leaf ordinals. */
internal object ReadingGroups {
    private val digits = Regex("[0-9０-９]{3,}")
    private val alternatives = Regex("(?:奇跡[／/⁄∕⧸]軌跡|軌跡[／/⁄∕⧸]奇跡)")
    private val slashWords = Regex("""([一-鿿々]+)[／/⁄∕⧸]([一-鿿々]+)""")
    fun supports(text: String) = digits.containsMatchIn(text) || alternatives.containsMatchIn(text)
    fun id(key: String, start: Int, end: Int) = "$key:g$start:$end"
    private fun Element.role() = getAttributeNS(StudioNames.TTS, "ruby")
    private fun Node.children() = List(childNodes.length) { childNodes.item(it) }

    // Unpack previously exported groups for editing without flattening their timed children.
    fun open(p: Element, key: String): Map<String, String> {
        val saved = mutableMapOf<String, String>()
        var at = -TtmlDomEditor.surfaceText(p).takeWhile(Char::isWhitespace).length
        fun visit(n: Node) {
            if (n is Element && n.role() == "container") {
                val parts = n.children().filterIsInstance<Element>()
                val base = parts.firstOrNull { it.role() == "base" } ?: return
                val note = parts.firstOrNull { it.role() == "text" }
                if (base.children().any { it is Element } && note != null && !base.hasAttribute("begin")) {
                    val length = base.textContent.length
                    saved[id(key, at, at + length)] = note.textContent
                    base.children().forEach { n.parentNode.insertBefore(it, n) }
                    n.parentNode.removeChild(n)
                    at += length
                } else at += base.textContent.length
            } else if (n is Element) n.children().forEach(::visit)
            else if (n.nodeType == Node.TEXT_NODE || n.nodeType == Node.CDATA_SECTION_NODE) at += n.nodeValue.length
        }
        visit(p)
        return saved
    }

    private fun idLength(id: String) = id.substringAfterLast(':').toInt() -
        id.substringBeforeLast(':').substringAfterLast(":g").toInt()

    fun group(key: String, text: String, row: List<TtmlReadingCandidate>, edits: Map<String, String>,
              saved: Map<String, String>, online: Map<Int, JapaneseReadingEntry>): List<TtmlReadingCandidate> {
        val ranges = linkedMapOf<String, String?>()
        for (k in edits.keys) if (k.startsWith("$key:g") && k.substringAfterLast(':').toIntOrNull() != null)
            ranges[k] = edits[k]?.takeIf(JapaneseScript::isReading)
        saved.forEach { (k, v) -> if (k !in ranges) ranges[k] = v }
        for (match in digits.findAll(text) + alternatives.findAll(text)) {
            val start = match.range.first
            val k = id(key, start, match.range.last + 1)
            if (k !in ranges) ranges[k] = online[start]?.takeIf { it.surface == match.value }?.reading
                ?: when (java.text.Normalizer.normalize(match.value, java.text.Normalizer.Form.NFKC)) {
                    "100" -> "ひゃく"
                    "1000" -> "せん"
                    else -> if (match.value.first().isDigit()) null else "きせき"
                }
        }
        // Only join other alternate spellings with affirmative, matching pronunciation evidence.
        for (match in slashWords.findAll(text)) {
            fun sound(index: Int): String? {
                val part = requireNotNull(match.groups[index])
                val chars = row.filter { it.position in part.range }
                if (chars.joinToString("") { it.base } != part.value ||
                    chars.any { !it.resolved || it.bestEffortGuess || it.manual }) return null
                return chars.joinToString("") { it.reading.orEmpty() }.map(JapaneseScript::hiragana).joinToString("")
            }
            val left = sound(1) ?: continue
            val k = id(key, match.range.first, match.range.last + 1)
            if (k !in ranges && left == sound(2)) ranges[k] = left
        }
        if (ranges.isEmpty()) return row
        val result = row.toMutableList()
        val used = mutableListOf<IntRange>()
        for ((id, hint) in ranges.entries.sortedByDescending { idLength(it.key) }) {
            val end = id.substringAfterLast(':').toInt()
            val start = end - idLength(id)
            if (start < 0 || end > text.length || start >= end || id + "Off" in edits ||
                used.any { it.first < end && it.last >= start }) continue
            val members = result.filter { it.position in start until end }
            if (members.isEmpty() || members.first().position != start ||
                members.last().let { it.position + it.base.length != end }) continue
            if (id !in edits && members.any { it.manual }) continue
            val note = hint ?: if (members.all { it.resolved }) members.joinToString("") { it.reading.orEmpty() } else null
            val manual = edits[id]?.let(JapaneseScript::isReading) == true
            result.removeAll(members.toSet())
            result += members.first().copy(id = id, base = text.substring(start, end), reading = note,
                resolved = note != null, manual = manual, review = !manual && id !in saved,
                wordStart = -1, word = null, reason = null, evidence = if (manual) "手动合读" else "整组校对")
            used += start until end
        }
        return result.sortedBy { it.position }
    }

    /** Move intact clocks under a single base. Never approximate clocks for reading edits. */
    fun write(p: Element, start: Int, end: Int, note: String) {
        val doc = p.ownerDocument
        fun span(role: String) = doc.createElementNS(StudioNames.TTML, "span").apply {
            setAttributeNS(StudioNames.TTS, "tts:ruby", role)
        }
        fun wrap(parent: Element, from: Int, to: Int) {
            var at = 0
            val selected = mutableListOf<Node>()
            for (node in parent.children()) {
                val left = at
                at += TtmlDomEditor.visibleText(node, true).length
                if (at <= from || left >= to) continue
                if (left < from || at > to) {
                    require(node is Element && node.role().isEmpty() && from >= left && to <= at) {
                        "合读跨越部分声部或复杂时间段，请先拆开"
                    }
                    return wrap(node, from - left, to - left)
                }
                selected += node
            }
            val container = span("container")
            val base = span("base")
            parent.insertBefore(container, selected.first())
            for (node in selected) {
                if (node is Element && node.role() == "container") {
                    val old = node.children().filterIsInstance<Element>().first { it.role() == "base" }
                    old.removeAttributeNS(StudioNames.TTS, "ruby")
                    base.appendChild(old)
                    parent.removeChild(node)
                } else base.appendChild(node)
            }
            container.appendChild(base)
            container.appendChild(span("text").apply {
                setAttribute("style", StudioNames.RUBY_STYLE_ID)
                textContent = note
            })
        }
        wrap(p, start, end)
    }
}
