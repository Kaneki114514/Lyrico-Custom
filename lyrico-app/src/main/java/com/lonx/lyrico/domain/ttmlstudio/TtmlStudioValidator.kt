package com.lonx.lyrico.domain.ttmlstudio

import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.Node

/** Independent read-only checks over the original and edited DOM trees. */
internal object TtmlStudioValidator {
    private data class Leaf(val text: String, val begin: String, val end: String)
    private data class Paragraph(
        val key: String,
        val begin: String,
        val end: String,
        val surface: String,
        val leaves: List<Leaf>,
    )
    private data class Translation(val owner: String, val forKey: String, val begin: String, val end: String, val text: String)

    fun hasWordLevelTiming(document: Document): Boolean = document.allElements().any {
        it.localName == "span" && it.getAttribute("begin").isNotBlank() && it.getAttribute("end").isNotBlank()
    }

    fun interface SourceGuard {
        fun check(edited: Document): List<String>
    }

    /** Capture only immutable field values. No source nodes escape into the guard. */
    fun capture(original: Document): SourceGuard {
        val before = paragraphs(original)
        val translationsBefore = translations(original)
        val metadataBefore = metadataSignature(original.documentElement.childElements()
            .firstOrNull { it.localName == "metadata" }, ignoreColor = true)
        return SourceGuard { edited -> compare(before, translationsBefore, metadataBefore, edited) }
    }

    fun sourceProtection(original: Document, edited: Document): List<String> =
        capture(original).check(edited)

    private fun compare(before: List<Paragraph>, translationsBefore: List<Translation>,
                        metadataBefore: String, edited: Document): List<String> {
        val problems = mutableListOf<String>()
        val after = paragraphs(edited)
        if (before.size != after.size) {
            problems += "歌词行数变化：${before.size} → ${after.size}"
            return problems
        }
        before.zip(after).forEachIndexed { index, (a, b) ->
            val name = a.key.ifBlank { "L${index + 1}" }
            if (a.key != b.key) problems += "$name：itunes:key 被修改"
            if (a.begin != b.begin || a.end != b.end) problems += "$name：行 begin/end 被修改"
            if (a.surface != b.surface) problems += "$name：可见原文字符被修改"
            if (a.leaves != b.leaves) {
                problems += "$name：原始逐字文本或时间片被改动（原 ${a.leaves.size}，新 ${b.leaves.size}）"
            }
        }
        val translationsAfter = translations(edited)
        if (translationsBefore != translationsAfter) {
            problems += "翻译文本、for 关联、begin/end 或顺序发生变化"
        }
        val metadataAfter = edited.documentElement.childElements().firstOrNull { it.localName == "metadata" }
        if (metadataBefore != metadataSignature(metadataAfter, ignoreColor = true)) {
            problems += "除译文 tts:color 外，元数据子树发生变化"
        }
        return problems
    }

    fun rubyStructure(document: Document, requireTimedBase: Boolean): List<String> {
        val problems = mutableListOf<String>()
        val containers = document.allElements().filter { it.isRuby("container") }
        containers.forEachIndexed { index, container ->
            val locator = "ruby#${index + 1}"
            val children = container.childElements()
            if (children.size != 2 || container.childNodes.length != 2) {
                problems += "$locator：container 必须恰好直接包含 base、text 两个 span"
                return@forEachIndexed
            }
            val base = children[0]
            val note = children[1]
            if (!base.isRuby("base") || !note.isRuby("text")) {
                problems += "$locator：子节点顺序或角色不是 base → text"
            }
            val grouped = base.childElements().isNotEmpty() && base.childElements().all { it.localName == "span" && !it.hasAttributeNS(StudioNames.TTS, "ruby") }
            if (!grouped && base.childElements().isNotEmpty()) problems += "$locator：base 不是原始叶文本"
            if (note.childElements().isNotEmpty()) problems += "$locator：ruby text 不应嵌套节点"
            if (note.getAttribute("style") != StudioNames.RUBY_STYLE_ID) problems += "$locator：缺少 amllFurigana 样式引用"
            if (note.getAttribute("begin").isNotBlank() || note.getAttribute("end").isNotBlank()) {
                problems += "$locator：注音不得携带独立 begin/end"
            }
            val clock = container.parentNode as? Element
            val inherited = clock != null && clock.localName == "span" && beginEnd(clock) != null &&
                !base.hasAttribute("begin") && !base.hasAttribute("end") &&
                !container.hasAttribute("begin") && !container.hasAttribute("end")
            if (requireTimedBase && !inherited && beginEnd(base) == null && !(grouped && base.descendants().any { beginEnd(it) != null })) {
                problems += "$locator：逐字原文 base 缺少原始 begin/end"
            }
            if (!JapaneseScript.isReading(note.textContent.orEmpty())) problems += "$locator：注音不是有效假名"
            if (base.textContent.isNullOrEmpty()) problems += "$locator：base 为空"
            if (container.parentNode is Element && (container.parentNode as Element).isRuby("container")) {
                problems += "$locator：禁止 Ruby 套 Ruby"
            }
        }
        return problems
    }

    fun colorCoverage(document: Document, palette: LyricColorPalette): Pair<Int, List<String>> {
        val problems = mutableListOf<String>()
        var count = 0
        val paragraphs = document.allElements().filter { it.localName == "p" && it.isInBody() }
        paragraphs.forEachIndexed { index, p ->
            val locator = p.attributeLocal(StudioNames.ITUNES, "key") ?: "L${index + 1}"
            if (p.ttsColor() != palette.foregroundHex) problems += "$locator：p 未显式设置前景色"
            count++
            p.descendants().filter { it.localName == "span" }.forEach { span ->
                val expected = if (span.isRuby("text")) palette.glowHex else palette.foregroundHex
                if (span.ttsColor() != expected) {
                    problems += "$locator：span「${span.textContent.take(10)}」未显式设置 ${if (span.isRuby("text")) "注音色" else "前景色"}"
                }
                count++
            }
        }
        document.allElements().filter {
            it.localName == "text" && it.parentNode is Element &&
                (it.parentNode as Element).localName in setOf("translation", "transliteration")
        }.forEach {
            if (it.ttsColor() != palette.foregroundHex) problems += "译文「${it.textContent.take(12)}」未直接设置前景色"
            count++
        }
        return count to problems
    }

    private fun paragraphs(document: Document): List<Paragraph> =
        document.allElements().filter { it.localName == "p" && it.isInBody() }.mapIndexed { index, p ->
            Paragraph(
                key = p.attributeLocal(StudioNames.ITUNES, "key") ?: "L${index + 1}",
                begin = p.getAttribute("begin"),
                end = p.getAttribute("end"),
                surface = TtmlDomEditor.surfaceText(p),
                leaves = timedLeaves(p),
            )
        }

    private fun timedLeaves(p: Element): List<Leaf> {
        val result = mutableListOf<Leaf>()
        fun visit(node: Node) {
            for (i in 0 until node.childNodes.length) {
                val child = node.childNodes.item(i)
                if (child !is Element) continue
                if (child.isRuby("container")) {
                    val base = child.descendants().firstOrNull { it.isRuby("base") } ?: continue
                    if (base.childElements().isNotEmpty() && beginEnd(base) == null) { visit(base); continue }
                    val timing = beginEnd(base) ?: beginEnd(child) ?: annotationsTiming(child)
                    // Untimed ruby inherits the paragraph clock. Paragraph.surface still protects its text.
                    if (timing.first.isNotBlank() || timing.second.isNotBlank())
                        result += Leaf(TtmlDomEditor.visibleText(base), timing.first, timing.second)
                    continue
                }
                if (child.isRuby("text") || child.isRuby("base") || child.isRuby("textContainer")) continue
                if (child.localName == "span" && child.getAttribute("begin").isNotBlank() &&
                    child.getAttribute("end").isNotBlank() && child.descendants().none {
                        it.localName == "span" && it.getAttribute("begin").isNotBlank()
                    }) {
                    result += Leaf(TtmlDomEditor.visibleText(child, skipRubyText = true), child.getAttribute("begin"), child.getAttribute("end"))
                } else {
                    visit(child)
                }
            }
        }
        visit(p)
        return result
    }

    private fun beginEnd(e: Element): Pair<String, String>? {
        val b = e.getAttribute("begin").takeIf(String::isNotBlank) ?: return null
        val end = e.getAttribute("end").takeIf(String::isNotBlank) ?: return null
        return b to end
    }

    private fun annotationsTiming(container: Element): Pair<String, String> {
        val notes = container.descendants().filter { it.isRuby("text") }
        val starts = notes.mapNotNull { it.getAttribute("begin").takeIf(String::isNotBlank) }.sorted()
        val ends = notes.mapNotNull { it.getAttribute("end").takeIf(String::isNotBlank) }.sorted()
        return (starts.firstOrNull() ?: "") to (ends.lastOrNull() ?: "")
    }

    private fun translations(document: Document): List<Translation> = document.allElements().mapNotNull { e ->
        if (e.localName != "text") return@mapNotNull null
        val owner = (e.parentNode as? Element)?.localName ?: return@mapNotNull null
        if (owner !in setOf("translation", "transliteration")) return@mapNotNull null
        Translation(owner, e.getAttribute("for"), e.getAttribute("begin"), e.getAttribute("end"), e.textContent)
    }

    private fun metadataSignature(node: Element?, ignoreColor: Boolean): String {
        if (node == null) return "<none>"
        val out = StringBuilder()
        fun append(n: Node) {
            when (n.nodeType) {
                Node.ELEMENT_NODE -> {
                    val e = n as Element
                    out.append('<').append(e.namespaceURI).append(':').append(e.localName)
                    val attrs = (0 until e.attributes.length).map { e.attributes.item(it) as org.w3c.dom.Attr }
                        .filterNot { ignoreColor && it.namespaceURI == StudioNames.TTS && it.localName == "color" }
                        .map { Triple(it.namespaceURI ?: "", it.localName, it.value) }
                        .sortedWith(compareBy({ it.first }, { it.second }))
                    attrs.forEach { out.append(' ').append(it.first).append(':').append(it.second).append('=').append(it.third) }
                    out.append('>')
                    for (i in 0 until e.childNodes.length) append(e.childNodes.item(i))
                    out.append("</>")
                }
                Node.TEXT_NODE, Node.CDATA_SECTION_NODE -> out.append(n.nodeValue.orEmpty())
                Node.COMMENT_NODE -> out.append("<!--").append(n.nodeValue.orEmpty()).append("-->")
                else -> Unit
            }
        }
        append(node)
        return out.toString()
    }

    internal fun Element.ttsColor(): String? = attributeLocal(StudioNames.TTS, "color")?.uppercase()
    internal fun Element.isRuby(role: String): Boolean = attributeLocal(StudioNames.TTS, "ruby") == role
    internal fun Element.childElements(): List<Element> = buildList {
        for (i in 0 until childNodes.length) (childNodes.item(i) as? Element)?.let(::add)
    }
    internal fun Element.descendants(): List<Element> = buildList {
        fun visit(parent: Node) {
            for (i in 0 until parent.childNodes.length) {
                val child = parent.childNodes.item(i)
                if (child is Element) {
                    add(child)
                    visit(child)
                }
            }
        }
        visit(this@descendants)
    }
    internal fun Element.isInBody(): Boolean {
        var node: Node? = parentNode
        while (node != null) {
            if (node is Element && node.localName == "body") return true
            node = node.parentNode
        }
        return false
    }
    internal fun Document.allElements(): List<Element> = buildList {
        fun visit(parent: Node) {
            for (i in 0 until parent.childNodes.length) {
                val child = parent.childNodes.item(i)
                if (child is Element) {
                    add(child)
                    visit(child)
                }
            }
        }
        documentElement?.let {
            add(it)
            visit(it)
        }
    }
}

// The editor has its own private DOM helpers; these file-private versions keep the validator
// independently compiled without exposing mutable editing internals.
private fun Element.attributeLocal(namespace: String?, local: String): String? {
    if (namespace != null) getAttributeNS(namespace, local).takeIf(String::isNotBlank)?.let { return it }
    getAttribute(local).takeIf(String::isNotBlank)?.let { return it }
    for (i in 0 until attributes.length) {
        val a = attributes.item(i)
        if (a.localName == local || a.nodeName.endsWith(":$local")) return a.nodeValue
    }
    return null
}
