package com.lonx.lyrico.domain.ttmlstudio

import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.util.Locale

internal object StudioNames {
    const val TTML = "http://www.w3.org/ns/ttml"
    const val TTM = "http://www.w3.org/ns/ttml#metadata"
    const val TTS = "http://www.w3.org/ns/ttml#styling"
    const val ITUNES = "http://music.apple.com/lyric-ttml-internal"
    const val ITUNES_LEGACY = "http://music.apple.com/itunes/ttml"
    const val XML = "http://www.w3.org/XML/1998/namespace"
    const val XMLNS = "http://www.w3.org/2000/xmlns/"
    const val KEY = "key"
    const val RUBY_STYLE_ID = "amllFurigana"
}

internal data class DomEditOutcome(
    val document: Document,
    val readings: List<TtmlReadingCandidate>,
    val previewLines: List<TtmlPreviewLine>,
    val rubyCount: Int,
    val explicitColorNodeCount: Int,
    val normalizedRubyCount: Int,
    val addedRubyCount: Int,
    val timedLeafCount: Int,
    val japaneseLineCount: Int,
    val untimed: Map<String, Int>,
)

/** Minimal DOM edits: only Ruby wrappers, the Ruby style, and explicit colour attributes change. */
internal object TtmlDomEditor {
    const val SKIP_RUBY = ":skipRuby"

    private data class CanonicalRuby(val container: Element, val note: Element, var leaf: RubyLeaf)
    private data class CollectedLeaves(
        val surface: String,
        val leaves: List<RubyLeaf>,
        val plainNodes: Map<String, Element>,
    )

    fun upgradeAndColor(
        document: Document,
        strictTtmlSource: Boolean,
        title: String?,
        artist: String?,
        palette: LyricColorPalette,
        readingOverrides: Map<String, String>,
        onlineReadings: List<JapaneseReadingEntry> = emptyList(),
        bestEffortReadings: Boolean = false,
        offlineReadingsEnabled: Boolean = false,
        applyColors: Boolean = true,
        memo: StudioMemo? = null,
    ): DomEditOutcome {

        val all = document.allElements()
        val paragraphs = all.filter {
            it.localName == "p" && it.isInBody()
        }
        val hasJapaneseContext = onlineReadings.isNotEmpty() ||
            paragraphs.map { surfaceText(it) }.let { hasJapaneseVocals(it, title, artist) }
        val translations = all.filter {
            it.localName == "text" && (it.parentNode as? Element)?.localName == "translation"
        }.groupBy { it.getAttribute("for") }
        val kanaLines = all.filter {
            it.localName == "text" && (it.parentNode as? Element)?.localName == "transliteration" &&
                it.hasAttribute("for") && JapaneseScript.containsKana(it.textContent.orEmpty())
        }.groupBy { it.getAttribute("for") }.mapValues { (_, values) ->
            values.map { it.textContent.orEmpty() }.distinct().singleOrNull()
        }
        val readings = mutableListOf<TtmlReadingCandidate>()
        var normalizedCount = 0
        var addedCount = 0
        var timedLeafCount = 0
        val untimed = linkedMapOf<String, Int>()
        var japaneseLineCount = 0
        val lineKeys = ArrayList<String>(paragraphs.size)

        val vocalLines = paragraphs.mapIndexed { i, p ->
            val line = surfaceText(p)
            val key = p.attributeLocal(StudioNames.ITUNES, StudioNames.KEY)?.takeIf { it.isNotBlank() } ?: "L${i + 1}"
            if (key.startsWith("QQCredit") || key + SKIP_RUBY in readingOverrides ||
                isNonSungLine(line, title, artist, i)) "" else line
        }
        val cache = memo ?: StudioMemo()
        val (page, sourceOffsets) = cache.begin(onlineReadings, vocalLines, readingOverrides)
        val hasNestedRuby = all.any { it.isRuby("base") && it.childElements().isNotEmpty() }
        val lineTimed = all.none { it.localName == "span" && beginEnd(it) != null }
        paragraphs.forEachIndexed { paragraphIndex, paragraph ->
            StudioWork.checkpoint()
            val lineKey = paragraph.attributeLocal(StudioNames.ITUNES, StudioNames.KEY)
                ?.takeIf { it.isNotBlank() } ?: "L${paragraphIndex + 1}"
            lineKeys.add(lineKey)
            val header = vocalLines[paragraphIndex].isBlank()
            val savedGroups = if (hasNestedRuby && paragraph.descendants().any { it.isRuby("base") && it.childElements().isNotEmpty() })
                ReadingGroups.open(paragraph, lineKey) else emptyMap()
            if (!header) prepareRubyBases(document, paragraph, lineTimed)
            // Existing Ruby is canonicalised first (textContainer/timed annotations are
            // flattened to exactly base + text; the timed base is kept).
            val originalRubyContainers = paragraph.descendants().filter { it.isRuby("container") }
            val canonicalRubies = mutableListOf<CanonicalRuby>()
            originalRubyContainers.forEach { old ->
                val normalized = canonicalizeExistingRuby(document, old)
                if (normalized != null) {
                    normalizedCount++
                    canonicalRubies += normalized
                }
            }

            val canonicalByContainer = canonicalRubies.associateBy { it.container }
            if (lineTimed && !header
                && paragraph.childElements().isEmpty() && JapaneseScript.hasRubyBase(paragraph.textContent)) {
                val value = paragraph.textContent
                val matches = page?.lineMatches(value, sourceOffsets[paragraphIndex]).orEmpty()
                paragraph.textContent = ""
                var offset = 0
                while (offset < value.length) {
                    val word = matches[offset]?.surface?.takeIf { value.startsWith(it, offset) && it.all(JapaneseScript::isRubyBase) }
                    if (JapaneseScript.isRubyBase(value[offset])) {
                        val span = document.createElementNS(StudioNames.TTML, "span")
                        span.textContent = word ?: value[offset].toString()
                        paragraph.appendChild(span)
                    } else {
                        val width = Character.charCount(value.codePointAt(offset))
                        paragraph.appendChild(document.createTextNode(value.substring(offset, offset + width)))
                        offset += width
                        continue
                    }
                    offset += word?.length ?: 1
                }
            }
            val collected = collectLeaves(paragraph, lineKey, canonicalByContainer, lineTimed)
            val leaves = collected.leaves
            val plainNodes = collected.plainNodes
            val metadata = header || isNonSungLine(collected.surface, title, artist, paragraphIndex)
            if (metadata) {
                // Remove stale timed header annotations left by older Studio exports.
                // Keep the styled outer span and its original timed child.
                for (ruby in canonicalRubies) {
                    val base = ruby.container.childElements().singleOrNull { it.isRuby("base") } ?: continue
                    ruby.container.removeChild(ruby.note)
                    ruby.container.removeAttributeNS(StudioNames.TTS, "ruby")
                    base.removeAttributeNS(StudioNames.TTS, "ruby")
                    normalizedCount--
                }
            }
            val japanese = !metadata &&
                (
                    JapaneseScript.containsKana(collected.surface) || ReadingGroups.supports(collected.surface) || savedGroups.isNotEmpty() ||
                        (hasJapaneseContext && JapaneseScript.hasRubyBase(collected.surface))
                    )

            if (!japanese) {
                // Existing Ruby is still normalised above, but no new automatic reading is added
                // to Chinese credits, the title, or other non-Japanese display metadata.
                return@forEachIndexed
            }

            val start = sourceOffsets[paragraphIndex]
            val kana = if (offlineReadingsEnabled && onlineReadings.isEmpty()) kanaLines[lineKey] else null
            val resolution = cache.resolve(lineKey, collected.surface, leaves, kana, start,
                offlineReadingsEnabled, bestEffortReadings) {
                JapaneseRubyPerKanjiResolver.resolve(lineKey, collected.surface, leaves, readingOverrides,
                    page ?: onlineReadings, bestEffortReadings, offlineReadingsEnabled,
                    sourceStart = start, kanaLine = kana)
            }
            val unbound = JapaneseScript.hanCount(collected.surface) - resolution.readings.sumOf { JapaneseScript.hanCount(it.base) }
            if (unbound > 0) untimed[lineKey] = unbound
            japaneseLineCount++
            val leading = collected.surface.length - collected.surface.trimStart().length
            val individual = resolution.readings.map { candidate ->
                candidate.copy(position = candidate.position - leading,
                    wordStart = if (candidate.wordStart >= 0) candidate.wordStart - leading else -1)
            }
            val displayed = ReadingGroups.group(lineKey, collected.surface.trim(), individual, readingOverrides,
                savedGroups, if (ReadingGroups.supports(collected.surface)) page?.lineMatches(collected.surface, start).orEmpty() else emptyMap())
            readings += displayed
            val groups = displayed.filter { it.id.startsWith("$lineKey:g") && it.resolved }
            timedLeafCount += leaves.size

            val byLeaf = resolution.readings.groupBy { it.sourceLeafId }
            for (leaf in leaves) {
                val reading = resolution.readingById[leaf.id]
                val pieces = byLeaf[leaf.id].orEmpty()
                val split = leaf.id + JapaneseRubyPerKanjiResolver.SPLIT_LEAF in readingOverrides
                val internalBoundary = groups.any { group ->
                    val inside = (leaf.offset + 1) until (leaf.offset + leaf.text.length)
                    group.position + leading in inside || group.position + leading + group.base.length in inside
                }
                val wholeGroup = groups.any { group ->
                    val first = group.position + leading
                    first <= leaf.offset && first + group.base.length >= leaf.offset + leaf.text.length
                }
                if (pieces.size > 1 && (internalBoundary || !wholeGroup && (split || pieces.any { it.manual })) &&
                    pieces.joinToString("") { it.base } == leaf.text) {
                    val existing = canonicalRubies.firstOrNull { it.leaf.id == leaf.id }
                    val node = existing?.container ?: plainNodes[leaf.id]
                    if (node != null && node.parentNode != null) {
                        writeManualBases(document, node, existing, pieces)
                        if (existing != null) normalizedCount--
                        addedCount += pieces.count { it.resolved }
                        continue
                    }
                }
                if (leaf.alreadyAnnotated) {
                    val canonical = canonicalRubies.firstOrNull { it.leaf.id == leaf.id }
                    if (canonical != null && reading != null) {
                        canonical.note.textContent = reading
                    }
                } else if (reading != null) {
                    val original = plainNodes[leaf.id]
                    if (original != null && original.parentNode != null) {
                        val container = wrapFlatRuby(document, original, reading)
                        original.parentNode.replaceChild(container, original)
                        addedCount++
                    }
                }
            }
            for (group in groups) {
                val from = group.position + leading
                ReadingGroups.write(paragraph, from, from + group.base.length, requireNotNull(group.reading))
                addedCount++
            }
        }

        // Translation/transliteration sidecars are rendered text too, so colour the text
        // nodes themselves rather than relying on an unreferenced style declaration.
        if (applyColors || normalizedCount + addedCount > 0) {
            ensureNamespace(document.documentElement)
            ensureFuriganaStyle(document, palette, applyColors)
        }
        var colored = 0
        if (applyColors) {
        document.allElements().forEach { element ->
            if (element.localName == "text" &&
                element.parentNode is Element &&
                (element.parentNode as Element).localName in setOf("translation", "transliteration")) {
                element.setTts("color", palette.foregroundHex)
                colored++
            }
        }
        paragraphs.forEach { paragraph ->
            paragraph.setTts("color", palette.foregroundHex)
            colored++
            paragraph.descendants().filter { it.localName == "span" }.forEach {
                it.setTts("color", it.explicitColor(palette))
                colored++
            }
        }
        }
        return DomEditOutcome(
            document = document,
            readings = readings,
            previewLines = paragraphs.mapIndexed { index, p ->
                val key = lineKeys[index]
                previewLine(translations[key]?.firstOrNull()?.textContent?.trim(), p, key)
            },
            rubyCount = paragraphs.sumOf { it.descendants().count { span -> span.isRuby("container") } },
            explicitColorNodeCount = colored,
            normalizedRubyCount = normalizedCount,
            addedRubyCount = addedCount,
            timedLeafCount = timedLeafCount,
            japaneseLineCount = japaneseLineCount,
            untimed = untimed,
        )
    }

    /**
     * Walk text-bearing units in [paragraph]. A Ruby container counts as its base only;
     * non-container timed spans count as one leaf and their nested text is not emitted twice.
     */
    private fun collectLeaves(
        paragraph: Element,
        lineKey: String,
        canonicalByContainer: Map<Element, CanonicalRuby>,
        lineTimed: Boolean,
    ): CollectedLeaves {
        val surface = StringBuilder()
        val leaves = mutableListOf<RubyLeaf>()
        val plainNodes = linkedMapOf<String, Element>()

        fun addLeaf(text: String, node: Element?, canonical: CanonicalRuby?, alreadyAnnotated: Boolean, existingReading: String?) {
            if (text.isEmpty()) return
            val id = "$lineKey:${leaves.size}"
            val leaf = RubyLeaf(id, text, surface.length, alreadyAnnotated, existingReading)
            if (canonical != null) canonical.leaf = leaf
            leaves += leaf
            if (node != null && !alreadyAnnotated) plainNodes[id] = node
            surface.append(text)
        }

        fun visit(node: Node) {
            for (i in 0 until node.childNodes.length) {
                val child = node.childNodes.item(i)
                if (child is Element) {
                    val canonical = canonicalByContainer[child]
                    if (canonical != null) {
                        addLeaf(canonical.leaf.text, child, canonical, alreadyAnnotated = true, existingReading = canonical.leaf.existingReading)
                        continue
                    }
                    if (child.localName == "span" && child.isRuby("container")) {
                        // A malformed pre-existing container is left intact and flagged as
                        // unresolved; its Ruby text is never counted as visible base text.
                        val base = child.descendants().firstOrNull { it.isRuby("base") }
                        val text = visibleText(base ?: child, skipRubyText = true)
                        addLeaf(text, null, null, alreadyAnnotated = true, existingReading = null)
                        continue
                    }
                    val inheritsClock = child.localName == "span" && child.childElements().isEmpty() &&
                        (lineTimed || (node as? Element)?.isTimedLeaf() == true) &&
                        child.textContent.all(JapaneseScript::isRubyBase)
                    if (child.isTimedLeaf() && child.childElements().isEmpty() || inheritsClock) {
                        addLeaf(visibleText(child), child, null, alreadyAnnotated = false, existingReading = null)
                    } else {
                        visit(child)
                    }
                } else if (child.nodeType == Node.TEXT_NODE || child.nodeType == Node.CDATA_SECTION_NODE) {
                    val raw = child.nodeValue.orEmpty()
                    // Indentation between inline spans is formatting, not sung text.
                    if (raw.isBlank() && raw.contains('\n')) continue
                    surface.append(raw)
                }
            }
        }
        visit(paragraph)
        return CollectedLeaves(surface.toString(), leaves, plainNodes)
    }

    private fun writeManualBases(document: Document, node: Element, existing: CanonicalRuby?,
                                 parts: List<TtmlReadingCandidate>) {
        val base = existing?.container?.childElements()?.firstOrNull { it.isRuby("base") } ?: node
        val timed = beginEnd(base) != null || beginEnd(node) != null
        val wrapper = document.createElementNS(StudioNames.TTML, "span")
        if (timed) {
            copyAttributes(node, wrapper, skipTtsRuby = true)
            if (base !== node) copyAttributes(base, wrapper, skipTtsRuby = true)
        }
        val fragment = document.createDocumentFragment()
        for (part in parts) {
            val child = document.createElementNS(StudioNames.TTML, "span")
            if (!timed) base.attributeLocal(StudioNames.TTS, "color")?.let { child.setTts("color", it) }
            child.textContent = part.base
            val element = part.reading?.takeIf(JapaneseScript::isReading)?.let { note ->
                wrapFlatRuby(document, child, note).also { container ->
                    existing?.note?.attributeLocal(StudioNames.TTS, "color")?.let {
                        container.childElements().last().setTts("color", it)
                    }
                }
            } ?: child
            fragment.appendChild(element)
        }
        if (timed) {
            wrapper.appendChild(fragment)
            node.parentNode.replaceChild(wrapper, node)
        } else node.parentNode.replaceChild(fragment, node)
    }

    // A sung time interval is not necessarily a ruby base. Keep its original
    // clock on the outer span. Only the Han runs inside it receive ruby.
    private fun prepareRubyBases(document: Document, paragraph: Element, lineTimed: Boolean) {
        val spans = paragraph.descendants().filter { it.localName == "span" }
        for (span in spans) {
            if (span.isInsideRubyContainer(paragraph) || span.isRuby("base") || span.isRuby("text")) continue
            val ruby = span.isRuby("container")
            val base = if (ruby) {
                span.childElements().singleOrNull { it.isRuby("base") } ?: continue
            } else span
            if (base.childElements().isNotEmpty()) continue
            if (!ruby && !span.isTimedLeaf() && !lineTimed) continue
            val value = base.textContent
            if (value.none(JapaneseScript::isRubyBase) || value.all(JapaneseScript::isRubyBase) && !(value.any(Char::isDigit) && value.any(JapaneseScript::isHan))) continue
            val notes = if (ruby) span.descendants().filter { it.isRuby("text") } else emptyList()
            val old = notes.joinToString("") { normalizeAnnotation(it.textContent) }
            val chunks = baseRuns.findAll(value).toList()
            if (chunks.isEmpty()) continue
            val stored = JapaneseRubyPerKanjiResolver.savedRuns(value, old, chunks)
            val outer = if (ruby) {
                val wrapper = document.createElementNS(StudioNames.TTML, "span")
                copyAttributes(span, wrapper, skipTtsRuby = true)
                copyAttributes(base, wrapper, skipTtsRuby = true)
                val bounds = beginEnd(base) ?: beginEnd(span) ?: timedBoundsFromAnnotations(notes)
                if (bounds != null) {
                    wrapper.setAttribute("begin", bounds.first)
                    wrapper.setAttribute("end", bounds.second)
                }
                span.parentNode.replaceChild(wrapper, span)
                wrapper
            } else span
            outer.textContent = ""
            var at = 0
            for ((index, chunk) in chunks.withIndex()) {
                if (at < chunk.range.first)
                    outer.appendChild(document.createTextNode(value.substring(at, chunk.range.first)))
                val child = document.createElementNS(StudioNames.TTML, "span")
                child.textContent = chunk.value
                val reading = stored.getOrNull(index)
                if (reading == null) outer.appendChild(child)
                else {
                    val container = wrapFlatRuby(document, child, reading)
                    notes.firstOrNull()?.attributeLocal(StudioNames.TTS, "color")?.let {
                        container.childElements().last().setTts("color", it)
                    }
                    outer.appendChild(container)
                }
                at = chunk.range.last + 1
            }
            if (at < value.length) outer.appendChild(document.createTextNode(value.substring(at)))
        }
    }

    private val baseRuns = Regex("""奇跡|軌跡|[0-9０-９]{3,}|[々〇㐀-䶿一-鿿豈-﫿]+|[0-9０-９]+""")

    private fun canonicalizeExistingRuby(document: Document, old: Element): CanonicalRuby? {
        val direct = old.childElements().filter { it.localName == "span" }
        val base = direct.firstOrNull { it.isRuby("base") }
            ?: old.descendants().firstOrNull { it.isRuby("base") }
            ?: return null
        val annotations = old.descendants().filter { it.isRuby("text") }
        val reading = annotations.joinToString("") { normalizeAnnotation(it.textContent.orEmpty()) }
        val baseText = visibleText(base)
        if (baseText.isEmpty()) return null

        val timedBase = beginEnd(base) ?: beginEnd(old) ?: timedBoundsFromAnnotations(annotations)
        val newContainer = document.createElementNS(StudioNames.TTML, "span")
        copyAttributes(old, newContainer, skipTtsRuby = true)
        newContainer.setTts("ruby", "container")
        val newBase = document.createElementNS(StudioNames.TTML, "span")
        copyAttributes(base, newBase, skipTtsRuby = true)
        newBase.setTts("ruby", "base")
        if (timedBase != null) {
            if (newBase.getAttribute("begin").isBlank()) newBase.setAttribute("begin", timedBase.first)
            if (newBase.getAttribute("end").isBlank()) newBase.setAttribute("end", timedBase.second)
        }
        newBase.textContent = baseText
        val newNote = document.createElementNS(StudioNames.TTML, "span")
        annotations.firstOrNull()?.attributeLocal(StudioNames.TTS, "color")?.let { newNote.setTts("color", it) }
        newNote.setTts("ruby", "text")
        newNote.setAttribute("style", StudioNames.RUBY_STYLE_ID)
        newNote.textContent = reading
        newContainer.appendChild(newBase)
        newContainer.appendChild(newNote)
        old.parentNode.replaceChild(newContainer, old)
        // The id is completed by collectLeaves (the ordinal is only known per paragraph).
        return CanonicalRuby(newContainer, newNote, RubyLeaf("", baseText, 0, true, reading.ifEmpty { null }))
    }

    private fun wrapFlatRuby(document: Document, original: Element, reading: String): Element {
        val container = document.createElementNS(StudioNames.TTML, "span")
        container.setTts("ruby", "container")
        val base = document.createElementNS(StudioNames.TTML, "span")
        copyAttributes(original, base, skipTtsRuby = true)
        base.setTts("ruby", "base")
        base.textContent = visibleText(original)
        val note = document.createElementNS(StudioNames.TTML, "span")
        note.setTts("ruby", "text")
        note.setAttribute("style", StudioNames.RUBY_STYLE_ID)
        note.textContent = reading
        container.appendChild(base)
        container.appendChild(note)
        return container
    }

    private fun Element.explicitColor(palette: LyricColorPalette): String =
        if (isRuby("text")) palette.glowHex else palette.foregroundHex

    private fun previewLine(translation: String?, paragraph: Element, key: String) =
        DraftLineReader.read(paragraph, key, translation)

    private fun ensureNamespace(root: Element) {
        if (root.attributeLocal(StudioNames.XMLNS, "tts") == null) {
            root.setAttributeNS(StudioNames.XMLNS, "xmlns:tts", StudioNames.TTS)
        }
    }

    private fun ensureFuriganaStyle(document: Document, palette: LyricColorPalette, applyColors: Boolean) {
        val root = document.documentElement
        val head = root.childElements().firstOrNull { it.localName == "head" } ?: run {
            val created = document.createElementNS(root.namespaceURI ?: StudioNames.TTML, "head")
            val body = root.childElements().firstOrNull { it.localName == "body" }
            if (body != null) root.insertBefore(created, body) else root.appendChild(created)
            created
        }
        val styling = head.childElements().firstOrNull { it.localName == "styling" } ?: run {
            val created = document.createElementNS(StudioNames.TTML, "styling")
            val firstNonMetadata = head.childElements().firstOrNull { it.localName != "metadata" }
            if (firstNonMetadata != null) head.insertBefore(created, firstNonMetadata) else head.appendChild(created)
            created
        }
        val style = styling.childElements().firstOrNull {
            it.localName == "style" && it.attributeLocal(StudioNames.XML, "id") == StudioNames.RUBY_STYLE_ID
        } ?: document.createElementNS(StudioNames.TTML, "style").also { styling.appendChild(it) }
        style.setAttributeNS(StudioNames.XML, "xml:id", StudioNames.RUBY_STYLE_ID)
        if (applyColors) style.setTts("color", palette.glowHex)
        style.setTts("fontSize", "50%")
        style.setTts("rubyPosition", "before")
        style.setTts("rubyAlign", "center")
    }

    private fun copyAttributes(from: Element, to: Element, skipTtsRuby: Boolean) {
        val attributes = from.attributes
        for (i in 0 until attributes.length) {
            val attr = attributes.item(i) as org.w3c.dom.Attr
            if (attr.namespaceURI == StudioNames.XMLNS || attr.nodeName == "xmlns") continue
            if (skipTtsRuby && attr.namespaceURI == StudioNames.TTS && attr.localName == "ruby") continue
            if (attr.namespaceURI != null) to.setAttributeNS(attr.namespaceURI, attr.nodeName, attr.value)
            else to.setAttribute(attr.nodeName, attr.value)
        }
    }

    private fun timedBoundsFromAnnotations(annotations: List<Element>): Pair<String, String>? {
        val starts = annotations.mapNotNull { it.getAttribute("begin").takeIf(String::isNotBlank) }
        val ends = annotations.mapNotNull { it.getAttribute("end").takeIf(String::isNotBlank) }
        if (starts.isEmpty() || ends.isEmpty()) return null
        return starts.minByOrNull(::timeSortKey)!! to ends.maxByOrNull(::timeSortKey)!!
    }

    private fun beginEnd(element: Element): Pair<String, String>? {
        val begin = element.getAttribute("begin").takeIf { it.isNotBlank() } ?: return null
        val end = element.getAttribute("end").takeIf { it.isNotBlank() } ?: return null
        return begin to end
    }

    private fun timeSortKey(raw: String): Long = runCatching {
        val match = Regex("^(\\d+):(\\d{2}):(\\d{2})(?:\\.(\\d+))?$").matchEntire(raw)
        if (match != null) {
            ((match.groupValues[1].toLong() * 60 + match.groupValues[2].toLong()) * 60 +
                match.groupValues[3].toLong()) * 1000 + match.groupValues[4].padEnd(3, '0').take(3).ifEmpty { "0" }.toLong()
        } else {
            (raw.removeSuffix("s").removeSuffix("ms").toDoubleOrNull() ?: 0.0).times(1000).toLong()
        }
    }.getOrDefault(0L)

    fun hasJapaneseVocals(lines: List<String>, title: String?, artist: String?) =
        lines.withIndex().any { (i, line) ->
            !isNonSungLine(line, title, artist, i) &&
                (ReadingGroups.supports(line) || line.any { JapaneseScript.isHiragana(it) || JapaneseScript.isKatakana(it) || it in 'ｦ'..'ﾝ' })
        }

    private val aliases = Regex("""[(（【\[][^()（）【】\[\]]{1,100}[)）】\]]""")
    private val separator = Regex("""\s+[-–—－|｜]\s+|(?<=[)）】])\s*[-–—－|｜]\s*""")

    private fun headerKey(value: String) = songKey(aliases.replace(
        java.text.Normalizer.normalize(value, java.text.Normalizer.Form.NFKC), ""))

    private val credits = Regex(
        """^(?:[©℗]|(?:乐曲协力|樂曲協力|楽曲協力|楽曲制作|乐曲制作|樂曲製作|制作协力|制作協力|製作協力|制作协助|音乐制作|音楽制作|音乐监制|音乐总监|音乐制作人|音楽プロデューサー|制作担当|制作公司|制作团队|制作助理|製作|制作人|製作人|制作统筹|制作統括|制作|監製|监制|混音|母带|录音|吉他|贝斯|和声|出品|发行|企划|编写|翻译|翻訳|原唱|歌手|歌名|专辑|作詞作曲|作词作曲|プロデュース|プロデューサー|編曲者|作曲者|作詞者|produced|written|mixed|mastered|arranged|composed|lyrics|music|producer|artist|title|album|copyright|vocal|作詞|作曲|編曲|作词|编曲)(?:\s*[:：／/・|｜-]|\s+by\s+|\s{2,}))""",
        RegexOption.IGNORE_CASE,
    )

    internal fun isNonSungLine(
        line: String,
        title: String?,
        artist: String?,
        paragraphIndex: Int = 0,
    ): Boolean {
        val normalized = line.trim().trimStart('\uFEFF', '\u200B').trimStart()
        val creditText = java.text.Normalizer.normalize(normalized, java.text.Normalizer.Form.NFKC)
            .filterNot { Character.getType(it) == Character.FORMAT.toInt() || it in '\uFE00'..'\uFE0F' }
            .trimStart('【', '[', '(', ' ', '·', '•')
            .replace('∶', ':').replace('꞉', ':').replace('︰', ':')
        if (paragraphIndex < 24 && byline.containsMatchIn(creditText)) return true
        val compact = creditText.filterNot(Char::isWhitespace)
        if (shortCredits.containsMatchIn(compact) || credits.containsMatchIn(compact) ||
            paragraphIndex < 16 && openingRole.containsMatchIn(creditText)) return true
        if (normalized.isEmpty() || credits.containsMatchIn(normalized.trimStart('【', '[', '(', '（', ' '))) return true
        val t = title?.trim().orEmpty()
        val a = artist?.trim().orEmpty()
        if (paragraphIndex <= 2 && (normalized.equals(t, true) || normalized.equals(a, true))) return true
        if (paragraphIndex <= 2) {
            val parts = normalized.split(separator, limit = 2)
            if (parts.size == 2) {
                val keys = parts.map(::headerKey).filter(String::isNotBlank)
                if (headerKey(t) in keys || headerKey(a) in keys ||
                    (paragraphIndex == 0 && parts.all { aliases.containsMatchIn(it) })) return true
            } else if (aliases.containsMatchIn(normalized) && headerKey(normalized).isNotEmpty() &&
                headerKey(normalized) in listOf(headerKey(t), headerKey(a))) return true
        }
        // Opening title/artist credit line, e.g. "アルジャーノン - ヨルシカ (Yorushika)".
        if (paragraphIndex <= 2 && t.isNotEmpty() && normalized.startsWith(t, ignoreCase = true) &&
            normalized.drop(t.length).trimStart().firstOrNull() in listOf('-', '–', '—', '|')) {
            return true
        }
        if (paragraphIndex == 0 && a.isNotEmpty() && normalized.contains(a, ignoreCase = true) &&
            normalized.contains(" - ")) return true
        // Real Lyrico TTML files often use short Chinese credits such as "词：" / "曲：" / "编曲：".
        return shortCredits.containsMatchIn(normalized)
    }

    private val byline = Regex("""(?i)^(?:(?:lyrics?|words|music|composed|produced|arranged|written|mixed|mastered|performed|vocals?)(?:\s*(?:&|and|/)\s*(?:lyrics?|words|music|composed|produced|arranged|written))*\s+by\s*[:：]|(?:作[詞词]・?作曲|作編曲|词曲制作|和声编写|录音师|混音师|母带工程师|制作统筹|乐曲协力)\s*[:：]|QQ音乐享有)""")
    private val openingRole = Regex("""^(?:作?[词詞曲]|[编編]曲|作[词詞]作曲|作曲作[词詞]|[词詞]曲|作[词詞]・作曲)[\s\p{Z}]*[】\]：:／/|｜·・=—-]+""")
    private val shortCredits = Regex(
            "^(?:作词|作詞|作曲|編曲|编曲|作編曲|词曲|詞曲|词|詞|曲|演唱|歌唱|歌|唄|歌詞|歌词|lyricist|lyrics?|words|composer|music|arranger(?:ed)?|producer|vocals?(?:\\s+by)?)" +
                "(?:\\s*[・•/／,，&＆]\\s*(?:作词|作詞|作曲|編曲|编曲|词曲|詞曲|词|詞|曲|music|lyrics?|arranger(?:ed)?|composer))*\\s*[:：]",
            RegexOption.IGNORE_CASE,
        )
    internal fun surfaceText(paragraph: Element): String = visibleText(paragraph, skipRubyText = true)

    internal fun visibleText(node: Node, skipRubyText: Boolean = false): String {
        if (node.nodeType == Node.TEXT_NODE || node.nodeType == Node.CDATA_SECTION_NODE) {
            return node.nodeValue.orEmpty()
        }
        if (node is Element && skipRubyText && node.isRuby("text")) return ""
        val out = StringBuilder()
        var i = 0
        while (i < node.childNodes.length) {
            val child = node.childNodes.item(i)
            if (child is Element && skipRubyText && child.isRuby("text")) {
                i++
                continue
            }
            out.append(visibleText(child, skipRubyText))
            i++
        }
        return out.toString()
    }

    private fun normalizeAnnotation(value: String): String =
        value.trim().filterNot { it.isWhitespace() }

    private fun Element.isTimedLeaf(): Boolean {
        if (localName != "span") return false
        if (getAttribute("begin").isBlank() || getAttribute("end").isBlank()) return false
        if (isRuby("container") || isRuby("base") || isRuby("text") || isRuby("textContainer")) return false
        return !hasTimedDescendant()
    }

    private fun Element.hasTimedDescendant(): Boolean =
        descendants().any { it.localName == "span" && it.getAttribute("begin").isNotBlank() }

    private fun Element.isInsideRubyContainer(stopAt: Element): Boolean {
        var p: Node? = parentNode
        while (p is Element && p !== stopAt) {
            if (p.isRuby("container")) return true
            p = p.parentNode
        }
        return false
    }

    private fun Element.isRuby(role: String): Boolean =
        attributeLocal(StudioNames.TTS, "ruby") == role

    internal fun Element.attributeLocal(namespace: String? = null, local: String): String? {
        if (namespace != null) {
            getAttributeNS(namespace, local).takeIf { it.isNotBlank() }?.let { return it }
        }
        getAttribute(local).takeIf { it.isNotBlank() }?.let { return it }
        val attrs = attributes
        for (i in 0 until attrs.length) {
            val attr = attrs.item(i)
            if (attr.localName == local || attr.nodeName.endsWith(":$local")) return attr.nodeValue
        }
        return null
    }

    private fun Element.setTts(local: String, value: String): Element {
        setAttributeNS(StudioNames.TTS, "tts:$local", value)
        return this
    }

    private fun Element.childElements(): List<Element> = buildList {
        for (i in 0 until childNodes.length) (childNodes.item(i) as? Element)?.let(::add)
    }

    private fun Element.descendants(): List<Element> = buildList {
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

    private fun Element.isInBody(): Boolean {
        var p: Node? = parentNode
        while (p != null) {
            if (p is Element && p.localName == "body" && p.namespaceURI in setOf(StudioNames.TTML, null)) return true
            p = p.parentNode
        }
        return false
    }

    private fun Document.allElements(): List<Element> = buildList {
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
