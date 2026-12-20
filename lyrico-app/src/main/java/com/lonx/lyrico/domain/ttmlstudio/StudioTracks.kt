package com.lonx.lyrico.domain.ttmlstudio

import com.lonx.lyrico.data.lyrics.LyricsRenderConfig
import com.lonx.lyrico.domain.lyrics.document.TtmlXml
import org.w3c.dom.Element
import org.w3c.dom.Node

/** Track selection belongs at the output boundary. Keep the bilingual working copy for alignment. */
internal data class StudioTracks(val roman: Boolean, val translated: Boolean, val translationOnly: Boolean) {
    companion object {
        fun from(config: LyricsRenderConfig) = StudioTracks(config.showRomanization,
            config.showTranslation, config.showTranslation && config.onlyTranslationIfAvailable)
        val bilingual = StudioTracks(false, true, false)
        private val romanRoles = setOf("x-romanization", "x-roman", "x-transliteration")
        private fun Element.role(): String = (0 until attributes.length).map { attributes.item(it) }
            .firstOrNull { it.localName == "role" }?.nodeValue.orEmpty()
        private fun Element.childrenNamed(name: String): List<Element> {
            val list = getElementsByTagNameNS("*", name)
            return List(list.length) { list.item(it) as Element }
        }
        private fun Element.drop() { parentNode?.removeChild(this) }
    }

    fun output(xml: String): String {
        if (xml.isBlank() || roman && translated && !translationOnly) return xml
        val doc = TtmlXml.parse(xml)
        val root = doc.documentElement
        val nodes = root.childrenNamed("*")
        val only = translated && translationOnly
        val translations = nodes.filter { it.localName == "text" &&
            (it.parentNode as? Element)?.localName == "translation" }
            .groupBy { it.getAttribute("for") }
        val inline = nodes.filter { it.role() == "x-translation" }
        val byTime = inline.filter { it.localName == "p" && it.hasAttribute("begin") }.groupBy { it.getAttribute("begin") }
        if (only) {
            nodes.filter { it.localName == "p" && it.role() !in romanRoles && it.role() != "x-translation" }
                .forEachIndexed { index, p ->
                    val id = with(TtmlDomEditor) { p.attributeLocal(StudioNames.ITUNES, StudioNames.KEY) }
                        ?.takeIf(String::isNotBlank) ?: "L${index + 1}"
                    val options = translations[id].orEmpty() +
                        p.childrenNamed("span").filter { it.role() == "x-translation" } +
                        byTime[p.getAttribute("begin")].orEmpty()
                    val text = options.map { it.textContent.trim() }.firstOrNull(LyricFusion::isTranslation)
                        ?: return@forEachIndexed
                    // Translated syllables have no reliable correspondence to the original syllables.
                    // Preserve line boundaries, deriving them from the timed spans only if absent.
                    val spans = p.childrenNamed("span").filter { it.hasAttribute("begin") && it.hasAttribute("end") }
                    if (!p.hasAttribute("begin")) spans.firstOrNull()?.let { p.setAttribute("begin", it.getAttribute("begin")) }
                    if (!p.hasAttribute("end")) spans.lastOrNull()?.let { p.setAttribute("end", it.getAttribute("end")) }
                    p.textContent = text
                }
        }
        if (!roman || only) nodes.filter { it.localName in setOf("transliterations", "transliteration") ||
            it.role() in romanRoles }.forEach { it.drop() }
        if (!translated || only) {
            nodes.filter { it.localName in setOf("translations", "translation") }.forEach { it.drop() }
            inline.forEach { it.drop() }
        }
        return TtmlXml.write(doc)
    }
}

/** Read the actual styled spans, including repeated bases, in document order. */
internal object DraftLineReader {
    fun read(p: Element, id: String, translation: String?): TtmlPreviewLine {
        val runs = mutableListOf<PreviewRun>()
        val ruby = mutableListOf<TtmlPreviewRuby>()
        fun Element.style(name: String) = getAttributeNS(StudioNames.TTS, name).takeIf(String::isNotBlank)
        fun visit(n: Node, inherited: String?) {
            if (n is Element) {
                val color = n.style("color") ?: inherited
                if (n.style("ruby") == "text" || n.style("ruby") == "textContainer") return
                if (n.style("ruby") == "container") {
                    val spans = n.getElementsByTagNameNS("*", "span")
                    val children = List(spans.length) { spans.item(it) as Element }
                    val base = children.firstOrNull { it.style("ruby") == "base" }
                    val notes = children.filter { it.style("ruby") == "text" }
                    if (base != null && notes.isNotEmpty()) {
                        val value = notes.joinToString("") { it.textContent.trim() }
                        ruby += TtmlPreviewRuby(base.textContent, value)
                        runs += PreviewRun(base.textContent, value, base.style("color") ?: color, notes.first().style("color"))
                        return
                    }
                }
                for (i in 0 until n.childNodes.length) visit(n.childNodes.item(i), color)
            } else if (n.nodeType == Node.TEXT_NODE || n.nodeType == Node.CDATA_SECTION_NODE) {
                val text = n.nodeValue.orEmpty()
                if (text.isNotEmpty() && !(text.isBlank() && '\n' in text)) runs += PreviewRun(text, null, inherited, null)
            }
        }
        visit(p, null)
        return TtmlPreviewLine(id, runs.joinToString("") { it.text }.trim(), translation, ruby, runs)
    }
}
