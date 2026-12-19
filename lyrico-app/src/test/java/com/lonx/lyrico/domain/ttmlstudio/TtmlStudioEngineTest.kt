package com.lonx.lyrico.domain.ttmlstudio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TtmlStudioEngineTest {
    private val sample = """
        <?xml version="1.0" encoding="utf-8"?>
        <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata" xmlns:itunes="http://music.apple.com/lyric-ttml-internal">
          <head><metadata><iTunesMetadata xmlns="http://music.apple.com/lyric-ttml-internal"><translations><translation type="subtitle">
            <text for="L1" begin="00:00:00.000" end="00:00:00.800">测试标题</text>
            <text for="L2" begin="00:00:01.000" end="00:00:03.000">你为什么要给我一颗心</text>
            <text for="L3" begin="00:00:04.000" end="00:00:06.000">要为我画一双眼</text>
            <text for="L4" begin="00:00:07.000" end="00:00:10.000">如同树荫一般</text>
          </translation></translations></iTunesMetadata></metadata></head>
          <body><div>
            <p begin="00:00:00.000" end="00:00:00.800" itunes:key="L1"><span begin="00:00:00.000" end="00:00:00.800">テスト曲 - 歌手</span></p>
            <p begin="00:00:01.000" end="00:00:03.000" itunes:key="L2"><span begin="00:00:01.000" end="00:00:01.400">貴方</span><span begin="00:00:01.400" end="00:00:01.600">は</span><span begin="00:00:01.600" end="00:00:02.000">僕</span><span begin="00:00:02.000" end="00:00:02.300">に</span><span begin="00:00:02.300" end="00:00:02.800">心</span><span begin="00:00:02.800" end="00:00:03.000">を</span></p>
            <p begin="00:00:04.000" end="00:00:06.000" itunes:key="L3"><span begin="00:00:04.000" end="00:00:04.300">目</span><span begin="00:00:04.300" end="00:00:04.500">を</span><span begin="00:00:04.500" end="00:00:04.800">描</span><span begin="00:00:04.800" end="00:00:05.100">い</span><span begin="00:00:05.100" end="00:00:05.500">た</span><span begin="00:00:05.500" end="00:00:06.000">んだ</span></p>
            <p begin="00:00:07.000" end="00:00:10.000" itunes:key="L4"><span begin="00:00:07.000" end="00:00:07.300">木</span><span begin="00:00:07.300" end="00:00:07.500">陰</span><span begin="00:00:07.500" end="00:00:10.000">のように</span></p>
          </div></body>
        </tt>
    """.trimIndent()

    private fun cover(): CoverImage {
        val w = 64
        val h = 64
        return CoverImage(w, h, IntArray(w * h) { i ->
            val x = i % w
            val y = i / w
            if (x in 16..47 && y in 16..47) 0xFFD97989.toInt() else 0xFF303030.toInt()
        })
    }

    @Test
    fun fullWordTimedTtmlGetsFlatRubyExplicitColorAndPassingReport() {
        val result = TtmlStudioEngine.convert(TtmlStudioRequest(sample, "テスト曲", "歌手", cover(), onlineReadings = listOf(
            JapaneseReadingEntry("貴方", "あなた", listOf("あな", "た")),
            JapaneseReadingEntry("僕", "ぼく"),
            JapaneseReadingEntry("心", "こころ"),
            JapaneseReadingEntry("目を", "めを"),
            JapaneseReadingEntry("描いた", "かいた"),
            JapaneseReadingEntry("木陰", "こかげ", listOf("こ", "かげ")),
        )))
        assertTrue(result.report.canExport)
        assertTrue("unexpected report: ${result.report.checks}", result.report.blockers.isEmpty())
        assertEquals(TtmlTimePrecision.WORD_LEVEL, result.timePrecision)
        assertEquals(0, result.unresolvedCount)
        assertEquals(7, result.rubyCount)
        assertEquals("あなた", result.readings.filter { it.base in setOf("貴", "方") }.joinToString("") { it.reading.orEmpty() })
        assertTrue(result.readings.any { it.base == "心" && it.reading == "こころ" })
        assertTrue(result.readings.any { it.id == "L3:2:k0" && it.base == "描" && it.reading == "か" })
        assertTrue(result.readings.any { it.id == "L4:0:k0" && it.base == "木" && it.reading == "こ" })
        assertTrue(result.readings.any { it.id == "L4:1:k0" && it.base == "陰" && it.reading == "かげ" })

        val output = result.outputTtml
        assertTrue(output.contains("xmlns:tts=\"http://www.w3.org/ns/ttml#styling\""))
        assertTrue(output.contains("xml:id=\"amllFurigana\""))
        val checked = com.lonx.lyrico.domain.lyrics.document.TtmlXml.parse(output)
        val ruby = TtmlStudioValidator.run {
            checked.allElements().single { it.isRuby("container") && it.textContent.contains("か") && it.parentNode is org.w3c.dom.Element && (it.parentNode as org.w3c.dom.Element).localName == "p" && it.textContent.startsWith("描") }
        }
        val base = TtmlStudioValidator.run { ruby.childElements()[0] }
        val note = TtmlStudioValidator.run { ruby.childElements()[1] }
        assertEquals("描", base.textContent)
        assertEquals("00:00:04.500", base.getAttribute("begin"))
        assertEquals("00:00:04.800", base.getAttribute("end"))
        assertEquals("か", note.textContent)
        assertEquals("", note.getAttribute("begin"))
        assertEquals(result.palette.glowHex, TtmlStudioValidator.run { note.ttsColor() })
        // The original title and credits are preserved verbatim and are explicitly coloured.
        assertTrue(output.contains(">テスト曲 - 歌手</span>"))
        // Every translation text node itself carries the primary colour.
        assertEquals(4, Regex("<text[^>]*for=\"L[1-4]\"[^>]*tts:color=\"${result.palette.foregroundHex}\"").findAll(output).count())
        assertTrue(result.report.checks.any { it.code == "COLOR_EXPLICIT_COVERAGE" && it.status == TtmlQaStatus.PASS })
        assertTrue(result.report.checks.any { it.code == "SOURCE_PRESERVED" && it.status == TtmlQaStatus.PASS })
        assertTrue(result.report.checks.any { it.code == "RUBY_STRUCTURE_VALID" && it.status == TtmlQaStatus.PASS })
    }

    @Test
    fun strictModeKeepsUnknownUnresolvedAndManualReadingResolvesIt() {
        val unknown = sample.replace("貴方", "眩").replace("テスト曲", "テスト曲")
        val first = TtmlStudioEngine.convert(TtmlStudioRequest(unknown, "テスト曲", "歌手", cover(), bestEffortReadings = false))
        val unresolved = first.readings.single { it.base == "眩" }
        assertEquals("眩", unresolved.base)
        assertEquals("L2:0:k0", unresolved.id)
        assertTrue(first.report.canExport)
        assertTrue(first.report.checks.any { it.code == "RUBY_UNRESOLVED" && it.status == TtmlQaStatus.REVIEW })
        assertFalse(first.outputTtml.contains("tts:ruby=\"base\">眩"))

        val fixed = TtmlStudioEngine.convert(
            TtmlStudioRequest(
                unknown, "テスト曲", "歌手", cover(),
                readingOverrides = mapOf("L2:0:k0" to "まぶ"),
                bestEffortReadings = false,
            )
        )
        assertTrue(fixed.unresolvedCount > 0)
        assertTrue(fixed.outputTtml.contains("眩") && fixed.outputTtml.contains(">まぶ</span>"))
        assertTrue(fixed.readings.first { it.id == "L2:0:k0" }.manual)
    }

    @Test
    fun unknownKanjiStaysEmptyUntilUtaTenOrManualReadingIsProvided() {
        val unknown = sample.replace("貴方", "眩")
        val result = TtmlStudioEngine.convert(TtmlStudioRequest(unknown, "テスト曲", "歌手", cover()))
        val unresolved = result.readings.single { it.base == "眩" }
        assertFalse(unresolved.resolved)
        assertEquals(null, unresolved.reading)
        assertTrue(result.readings.none { it.resolved })
        assertEquals(0, result.guessedCount)
        assertFalse(result.outputTtml.contains("tts:ruby=\"container\""))
        assertTrue(result.report.checks.any { it.code == "RUBY_UNRESOLVED" && it.status == TtmlQaStatus.REVIEW })
        assertTrue(result.report.canExport)
    }

    @Test
    fun onlineUtaTenPairOverridesCrudeFallbackAndIsUsedForTimedRuby() {
        val unknown = sample.replace("貴方", "眩")
        val result = TtmlStudioEngine.convert(
            TtmlStudioRequest(
                unknown, "テスト曲", "歌手", cover(),
                onlineReadings = listOf(JapaneseReadingEntry("眩", "まぶ")),
            )
        )
        val reading = result.readings.single { it.base == "眩" }
        assertEquals("まぶ", reading.reading)
        assertTrue(reading.resolved)
        assertFalse(reading.bestEffortGuess)
        assertEquals(0, result.guessedCount)
        assertEquals(1, result.onlineReadingCount)
        assertTrue(result.outputTtml.contains(">まぶ</span>"))
    }

    @Test
    fun utatenPairsWinForKanaLessLyricLineAndAdjacentKanjiCompounds() {
        val raw = """
            <?xml version="1.0" encoding="utf-8"?>
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:itunes="http://music.apple.com/lyric-ttml-internal">
              <head><metadata><iTunesMetadata xmlns="http://music.apple.com/lyric-ttml-internal" /></metadata></head>
              <body><div>
                <p begin="00:00:01.000" end="00:00:02.000" itunes:key="L1"><span begin="00:00:01.000" end="00:00:01.300">焦燥</span><span begin="00:00:01.300" end="00:00:01.400">の</span><span begin="00:00:01.400" end="00:00:01.700">正体</span><span begin="00:00:01.700" end="00:00:01.800">は</span><span begin="00:00:01.800" end="00:00:02.000">不明</span></p>
                <p begin="00:00:03.000" end="00:00:04.000" itunes:key="L2"><span begin="00:00:03.000" end="00:00:03.500">深層</span><span begin="00:00:03.500" end="00:00:04.000">心理</span></p>
              </div></body>
            </tt>
        """.trimIndent()
        val pairs = listOf(
            JapaneseReadingEntry("焦燥", "しょうそう"),
            JapaneseReadingEntry("正体", "しょうたい"),
            JapaneseReadingEntry("不明", "ふめい"),
            JapaneseReadingEntry("深層", "しんそう"),
            JapaneseReadingEntry("心理", "しんり"),
            JapaneseReadingEntry("正面", "しょうめん"),
        )
        val result = TtmlStudioEngine.convert(TtmlStudioRequest(raw, onlineReadings = pairs))
        assertTrue(result.report.canExport)
        assertEquals("しょうたい", result.readings.filter { it.lineKey == "L1" && it.base in setOf("正", "体") }.joinToString("") { it.reading.orEmpty() })
        assertEquals("しんそう", result.readings.filter { it.base in setOf("深", "層") }.joinToString("") { it.reading.orEmpty() })
        assertEquals("しんり", result.readings.filter { it.base in setOf("心", "理") }.joinToString("") { it.reading.orEmpty() })
        assertEquals(0, result.guessedCount)
        assertEquals(5, result.rubyCount)
        assertTrue(result.outputTtml.contains(">しょうたい</span>"))
        assertTrue(result.outputTtml.contains(">しんそう</span>"))
        assertTrue(result.outputTtml.contains(">しんり</span>"))
        // The no-kana line got Ruby while its original visible text stayed intact.
        assertEquals("深層心理", result.previewLines.single { it.lineKey == "L2" }.original)

        // Latest UI policy: no local/offline auto readings when online lookup failed.
        val offline = TtmlStudioEngine.convert(
            TtmlStudioRequest(raw, bestEffortReadings = false, offlineReadingsEnabled = false)
        )
        assertTrue(offline.readings.isNotEmpty())
        assertTrue(offline.readings.none { it.resolved })
        assertEquals(0, offline.rubyCount)
        assertFalse(offline.outputTtml.contains("tts:ruby=\"container\""))
    }

    @Test
    fun wordReadingIsPartitionedAcrossPerCharacterTimedSpansLikeOriginalAppleTtml() {
        val raw = """
            <?xml version="1.0" encoding="utf-8"?>
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:itunes="http://music.apple.com/lyric-ttml-internal">
              <head><metadata><iTunesMetadata xmlns="http://music.apple.com/lyric-ttml-internal" /></metadata></head>
              <body><div>
                <p begin="00:00:01.000" end="00:00:02.000" itunes:key="L1"><span begin="00:00:01.000" end="00:00:01.100">焦</span><span begin="00:00:01.100" end="00:00:01.200">燥</span><span begin="00:00:01.200" end="00:00:01.300">の</span><span begin="00:00:01.300" end="00:00:01.400">正</span><span begin="00:00:01.400" end="00:00:01.500">体</span><span begin="00:00:01.500" end="00:00:01.600">は</span><span begin="00:00:01.600" end="00:00:01.700">不</span><span begin="00:00:01.700" end="00:00:02.000">明</span></p>
                <p begin="00:00:03.000" end="00:00:04.000" itunes:key="L2"><span begin="00:00:03.000" end="00:00:03.250">深</span><span begin="00:00:03.250" end="00:00:03.500">層</span><span begin="00:00:03.500" end="00:00:03.750">心</span><span begin="00:00:03.750" end="00:00:04.000">理</span></p>
                <p begin="00:00:05.000" end="00:00:06.000" itunes:key="L3"><span begin="00:00:05.000" end="00:00:05.250">正</span><span begin="00:00:05.250" end="00:00:05.500">面</span><span begin="00:00:05.500" end="00:00:06.000">は</span></p>
              </div></body>
            </tt>
        """.trimIndent()
        val pairs = listOf(
            JapaneseReadingEntry("焦燥", "しょうそう"),
            JapaneseReadingEntry("正体", "しょうたい"),
            JapaneseReadingEntry("不明", "ふめい"),
            JapaneseReadingEntry("深層", "しんそう"),
            JapaneseReadingEntry("心理", "しんり"),
            JapaneseReadingEntry("正面", "しょうめん"),
        )
        val online = TtmlStudioEngine.convert(TtmlStudioRequest(raw, onlineReadings = pairs))
        assertTrue(online.report.canExport)
        assertEquals("しょう", online.readings.single { it.base == "正" && it.lineKey == "L1" }.reading)
        assertEquals("たい", online.readings.single { it.lineKey == "L1" && it.leafIndex == 4 }.reading)
        assertEquals("しん", online.readings.single { it.lineKey == "L2" && it.leafIndex == 0 }.reading)
        assertEquals("そう", online.readings.single { it.lineKey == "L2" && it.leafIndex == 1 }.reading)
        assertEquals("しん", online.readings.single { it.lineKey == "L2" && it.leafIndex == 2 }.reading)
        assertEquals("り", online.readings.single { it.lineKey == "L2" && it.leafIndex == 3 }.reading)
        assertEquals("しょう", online.readings.single { it.lineKey == "L3" && it.leafIndex == 0 }.reading)
        assertEquals("めん", online.readings.single { it.lineKey == "L3" && it.leafIndex == 1 }.reading)

        val offline = TtmlStudioEngine.convert(
            TtmlStudioRequest(raw, bestEffortReadings = false, offlineReadingsEnabled = false)
        )
        assertTrue(offline.readings.isNotEmpty())
        assertTrue(offline.readings.none { it.resolved })
        assertEquals(0, offline.rubyCount)
    }

    @Test
    fun existingTextContainerRubyIsFlattenedWithoutLosingItsTimedBase() {
        val withOldRuby = sample.replace(
            "<span begin=\"00:00:02.300\" end=\"00:00:02.800\">心</span>",
            "<span tts:ruby=\"container\"><span tts:ruby=\"base\">心</span><span tts:ruby=\"textContainer\"><span tts:ruby=\"text\" begin=\"00:00:02.300\" end=\"00:00:02.500\">こ</span><span tts:ruby=\"text\" begin=\"00:00:02.500\" end=\"00:00:02.800\">ころ</span></span></span>"
        ).replace(
            "xmlns:itunes=\"http://music.apple.com/lyric-ttml-internal\">",
            "xmlns:itunes=\"http://music.apple.com/lyric-ttml-internal\" xmlns:tts=\"http://www.w3.org/ns/ttml#styling\">"
        )
        val result = TtmlStudioEngine.convert(TtmlStudioRequest(withOldRuby, "テスト曲", "歌手", cover()))
        val output = result.outputTtml
        assertTrue(result.report.canExport)
        assertFalse(output.contains("textContainer"))
        val checked = com.lonx.lyrico.domain.lyrics.document.TtmlXml.parse(output)
        val heart = TtmlStudioValidator.run {
            checked.allElements().single { it.isRuby("container") && it.textContent.contains("こころ") }
        }
        val base = TtmlStudioValidator.run { heart.childElements()[0] }
        val note = TtmlStudioValidator.run { heart.childElements()[1] }
        assertEquals("心", base.textContent)
        assertEquals("00:00:02.300", base.getAttribute("begin"))
        assertEquals("00:00:02.800", base.getAttribute("end"))
        assertEquals("こころ", note.textContent)
        assertTrue(result.report.checks.any { it.code == "SOURCE_PRESERVED" && it.status == TtmlQaStatus.PASS })
        assertTrue(result.report.checks.any { it.code == "RUBY_STRUCTURE_VALID" && it.status == TtmlQaStatus.PASS })
    }

    @Test
    fun tamperedTranslationOrTimelineFailsIndependentProtectionCheck() {
        val original = com.lonx.lyrico.domain.lyrics.document.TtmlXml.parse(sample)
        val edited = com.lonx.lyrico.domain.lyrics.document.TtmlXml.parse(sample)
        val text = TtmlStudioValidator.run { edited.allElements().first { it.localName == "text" } }
        text.textContent = "被改写"
        val problems = TtmlStudioValidator.sourceProtection(original, edited)
        assertTrue(problems.any { it.contains("翻译") })
    }

    @Test
    fun plainLrcDoesNotInventWordTimestamps() {
        val lrc = "[00:01.00]貴方はどうして\n[00:03.00]僕に心をくれたんでしょう"
        val result = TtmlStudioEngine.convert(TtmlStudioRequest(lrc, cover = cover()))
        assertTrue(result.report.canExport)
        assertEquals(TtmlTimePrecision.LINE_LEVEL, result.timePrecision)
        assertTrue(result.report.checks.any { it.code == "TIMELINE_LINE_ONLY" && it.status == TtmlQaStatus.REVIEW })
        assertTrue(result.report.checks.any { it.code == "RUBY_NEEDS_WORD_TIMING" && it.status == TtmlQaStatus.REVIEW })
        assertFalse(result.outputTtml.contains("tts:ruby=\"container\""))
        assertFalse(result.outputTtml.contains("<span begin=\""))
        assertTrue(result.outputTtml.contains("tts:color=\"${result.palette.foregroundHex}\""))
    }

    @Test
    fun manualInvalidColorBlocksExportButValidManualPaletteIsUsed() {
        val bad = TtmlStudioEngine.convert(TtmlStudioRequest(sample, "テスト曲", "歌手", cover(), manualForegroundHex = "red", manualGlowHex = "#FFFFFF"))
        assertFalse(bad.report.canExport)
        assertTrue(bad.report.blockers.any { it.code == "COLOR_MANUAL_INVALID" })

        val good = TtmlStudioEngine.convert(TtmlStudioRequest(sample, "テスト曲", "歌手", cover(), manualForegroundHex = "#aabbcc", manualGlowHex = "#ddeeff"))
        assertTrue(good.report.canExport)
        assertEquals(TtmlColorSource.MANUAL, good.palette.source)
        assertEquals("#AABBCC", good.palette.foregroundHex)
        assertTrue(good.outputTtml.contains("tts:color=\"#AABBCC\""))
    }

    @Test
    fun missingCoverAndUnknownFormatAreExplicitReviewOrFailure() {
        val noCover = TtmlStudioEngine.convert(TtmlStudioRequest(sample, "テスト曲", "歌手", cover = null))
        assertTrue(noCover.report.canExport)
        assertEquals(TtmlColorSource.FALLBACK_NO_COVER, noCover.palette.source)
        assertTrue(noCover.report.checks.any { it.code == "COLOR_NO_COVER" && it.status == TtmlQaStatus.REVIEW })

        val bad = TtmlStudioEngine.convert(TtmlStudioRequest("just plain text", cover = cover()))
        assertFalse(bad.report.canExport)
        assertEquals("", bad.outputTtml)
    }

    @Test
    fun enhancedLrcUsesRealWordSpansAndWordInsideOneLexiconEntryIsSplitReliably() {
        val enhanced = "[00:01.00]<00:01.00>貴方<00:01.40>は<00:01.60>僕<00:01.90>に<00:02.10>心<00:02.70>を"
        val result = TtmlStudioEngine.convert(TtmlStudioRequest(enhanced, cover = cover(), onlineReadings = listOf(
            JapaneseReadingEntry("貴方", "あなた", listOf("あな", "た")),
            JapaneseReadingEntry("僕", "ぼく"),
            JapaneseReadingEntry("心", "こころ"),
        )))
        assertTrue("unexpected blockers: ${result.report.blockers}", result.report.canExport)
        assertEquals(TtmlTimePrecision.WORD_LEVEL, result.timePrecision)
        assertEquals("あなた", result.readings.filter { it.base in setOf("貴", "方") }.joinToString("") { it.reading.orEmpty() })
        assertTrue(result.readings.any { it.base == "心" && it.reading == "こころ" })
        assertEquals(3, result.rubyCount)
        assertTrue(result.report.checks.any { it.code == "TIMELINE_WORD_LEVEL" && it.status == TtmlQaStatus.PASS })
        assertTrue(result.report.checks.any { it.code == "SOURCE_PRESERVED" && it.status == TtmlQaStatus.PASS })
        assertTrue(result.outputTtml.contains("tts:ruby=\"container\""))
        assertTrue(result.previewLines.single().original == "貴方は僕に心を")
    }

    @Test
    fun enhancedLrcWordSplitAcrossTwoTimedSpansUsesExplicitPerCharacterReading() {
        val enhanced = "[00:01.00]<00:01.00>迷<00:01.40>路<00:01.90>だ<00:02.30>け"
        val result = TtmlStudioEngine.convert(TtmlStudioRequest(enhanced, cover = cover(), onlineReadings = listOf(
            JapaneseReadingEntry("迷路", "めいろ", listOf("めい", "ろ")),
        )))
        assertTrue(result.report.canExport)
        assertEquals(TtmlTimePrecision.WORD_LEVEL, result.timePrecision)
        assertEquals(2, result.rubyCount)
        assertEquals("めい", result.readings.single { it.base == "迷" }.reading)
        assertEquals("ろ", result.readings.single { it.base == "路" }.reading)
        assertEquals(0, result.unresolvedCount)
    }

    @Test
    fun plainLrcWithPairedTranslationPreservesTextTimeAndForLinks() {
        val paired = "[00:01.00]貴方はどうして\n" +
            "[00:01.00]你为什么\n" +
            "[00:03.00]僕に心をくれたんでしょう\n" +
            "[00:03.00]要给我一颗心"
        val result = TtmlStudioEngine.convert(TtmlStudioRequest(paired, cover = cover()))
        assertTrue("unexpected blockers: ${result.report.blockers}", result.report.canExport)
        assertEquals(com.lonx.lyrico.data.lyrics.LyricsFormat.PLAIN_LRC, result.sourceFormat)
        assertEquals(TtmlTimePrecision.LINE_LEVEL, result.timePrecision)
        assertEquals(2, result.previewLines.size)
        assertEquals("你为什么", result.previewLines[0].translation)
        assertEquals("要给我一颗心", result.previewLines[1].translation)
        assertEquals("貴方はどうして", result.previewLines[0].original)
        assertEquals("僕に心をくれたんでしょう", result.previewLines[1].original)
        assertTrue(result.report.checks.any { it.code == "SOURCE_PRESERVED" && it.status == TtmlQaStatus.PASS })
        assertTrue(result.report.checks.any { it.code == "COLOR_EXPLICIT_COVERAGE" && it.status == TtmlQaStatus.PASS })
        val checked = com.lonx.lyrico.domain.lyrics.document.TtmlXml.parse(result.outputTtml)
        val translationNodes = TtmlStudioValidator.run {
            checked.allElements().filter {
                it.localName == "text" && (it.parentNode as? org.w3c.dom.Element)?.localName == "translation"
            }
        }
        assertEquals(listOf("你为什么", "要给我一颗心"), translationNodes.map { it.textContent })
        assertEquals(listOf("L1", "L2"), translationNodes.map { it.getAttribute("for") })
        assertTrue(translationNodes.all { TtmlStudioValidator.run { it.ttsColor() == result.palette.foregroundHex } })
        // Line-only input never gains fake per-word timings or auto Ruby.
        assertFalse(result.outputTtml.contains("<span begin=\""))
        assertFalse(result.outputTtml.contains("tts:ruby=\"container\""))
    }

    @Test
    fun openingTitleAndShortChineseCreditLinesAreNeverAnnotated() {
        val raw = """
            <?xml version="1.0" encoding="utf-8"?>
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:itunes="http://music.apple.com/lyric-ttml-internal">
              <head><metadata><iTunesMetadata xmlns="http://music.apple.com/lyric-ttml-internal" /></metadata></head>
              <body><div>
                <p begin="00:00:00.000" end="00:00:00.600" itunes:key="L1"><span begin="00:00:00.000" end="00:00:00.600">アルジャーノン - ヨルシカ (Yorushika)</span></p>
                <p begin="00:00:00.600" end="00:00:00.800" itunes:key="L2"><span begin="00:00:00.600" end="00:00:00.800">词：ヨルシカ</span></p>
                <p begin="00:00:00.800" end="00:00:01.000" itunes:key="L3"><span begin="00:00:00.800" end="00:00:01.000">曲：ヨルシカ</span></p>
                <p begin="00:00:01.000" end="00:00:02.000" itunes:key="L4"><span begin="00:00:01.000" end="00:00:01.600">貴方</span><span begin="00:00:01.600" end="00:00:02.000">は</span></p>
              </div></body>
            </tt>
        """.trimIndent()
        val result = TtmlStudioEngine.convert(TtmlStudioRequest(raw, "アルジャーノン", "ヨルシカ", cover(),
            onlineReadings = listOf(JapaneseReadingEntry("貴方", "あなた", listOf("あな", "た")))))
        assertTrue(result.report.canExport)
        assertEquals(setOf("L4"), result.readings.map { it.lineKey }.toSet())
        assertEquals(1, result.rubyCount)
        assertTrue(result.outputTtml.contains(">貴方</span>"))
        assertFalse(result.outputTtml.contains("ruby=\"base\">词"))
        assertFalse(result.outputTtml.contains("ruby=\"base\">曲"))
        assertFalse(result.outputTtml.contains("ruby=\"base\">アルジャーノン"))
    }

    @Test
    fun yesterdayKeepsOnlineReadingAndTimingAcrossTwoSpans() {
        val raw = """<tt xmlns="http://www.w3.org/ns/ttml"><head/><body><div><p begin="00:00:01.000" end="00:00:02.000"><span begin="00:00:01.000" end="00:00:01.400">昨</span><span begin="00:00:01.400" end="00:00:02.000">日</span></p></div></body></tt>"""
        val entries = UtaTenFurigana.entriesFromHtml("""<div class="hiragana"><span><span>昨日</span><span>きのう</span></span></div>""")
        val result = TtmlStudioEngine.convert(TtmlStudioRequest(raw, onlineReadings = entries))
        assertTrue(result.report.blockers.toString(), result.report.canExport)
        assertEquals(0, result.unresolvedCount)
        assertEquals(2, result.rubyCount)
        assertEquals("きのう", result.previewLines.single().rubies.joinToString("") { it.reading })
        assertTrue(result.readings.all { it.displaySplit != null })
        assertTrue(result.outputTtml.contains("00:00:01.400"))
    }

    @Test
    fun mixedTimingReportsUnboundHanAndKeepsItsText() {
        val raw = """<tt xmlns="http://www.w3.org/ns/ttml"><head/><body><div><p begin="00:00:01.000" end="00:00:02.000">夜に<span begin="00:00:01.400" end="00:00:02.000">光</span></p></div></body></tt>"""
        val result = TtmlStudioEngine.convert(TtmlStudioRequest(raw,
            onlineReadings = listOf(JapaneseReadingEntry("光", "ひかり"), JapaneseReadingEntry("夜", "よる"))))
        assertTrue(result.report.canExport)
        assertTrue(result.report.checks.any { it.code == "RUBY_UNTIMED" })
        assertEquals("夜に光", result.previewLines.single().original)
        assertEquals("光", result.previewLines.single().rubies.single().base)
    }
}
