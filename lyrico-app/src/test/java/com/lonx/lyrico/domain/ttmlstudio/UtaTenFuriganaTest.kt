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

    @Test
    fun candidateUrlsIncludeMobileFallbackAndCleanCommonTitleSuffixes() {
        val urls = UtaTenFurigana.candidateUrls("1", "MOB CHOIR")
        assertEquals(2, urls.size)
        assertTrue(urls.any { it == "https://utaten.com/lyric/MOB%20CHOIR/1/" })
        assertTrue(urls.any { it == "https://happy.utaten.com/lyric/MOB%20CHOIR/1/" })

        val cleaned = UtaTenFurigana.candidateUrls("だんご大家族 歌詞 - CLANNAD ED", "茶太")
        assertTrue(cleaned.any { it.startsWith("https://utaten.com/lyric/%E8%8C%B6%E5%A4%AA/%E3%81%A0%E3%82%93%E3%81%94") })
        assertTrue(UtaTenFurigana.candidateUrls("1", " ").isEmpty())
    }

    @Test
    fun automaticSearchBuildsUtaTenSearchUrlsWithoutManualLyricUrl() {
        val urls = UtaTenFurigana.searchUrls("正体", "Aimer")
        assertTrue(urls.any { it.startsWith("https://utaten.com/search?") })
        assertTrue(urls.any { it.startsWith("https://utaten.com/search?") })
        assertTrue(urls.any { it.contains("title=%E6%AD%A3%E4%BD%93") })
        assertTrue(urls.any { it.contains("artist_name=Aimer") })
    }

    @Test
    fun parsesRubyWhenAttributesAndNestedDivsVary() {
        val html = """
            <html><body>
              <div id="outer">
                <div class="layout lyricBody main">
                  <div class="line">
                    <span data-x="1" class="ruby"><span data-x="2" class="rb">深層</span><span class="rt" data-nosnippet>しんそう</span></span>
                  </div>
                </div>
              </div>
            </body></html>
        """.trimIndent()
        val entries = UtaTenFurigana.entriesFromHtml(html)
        assertTrue(entries.any { it.surface == "深層" && it.reading == "しんそう" })
    }

    @Test
    fun parsesCurrentUtaTenHiraganaContainerWithoutRubyClass() {
        val html = """
            <html><body>
              <div class="medium">
                <div class="hiragana">
                  踏<span><span>踏</span><span>ふ</span></span>まれた
                  <span><span class="rb">花</span><span class="rt" data-nosnippet>はな</span></span>の
                  <span><span data-x="1">名前</span><span data-x="2">なまえ</span></span>
                  <br />
                  <span><span>地</span><span>ち</span></span>に
                </div>
              </div>
            </body></html>
        """.trimIndent()

        val entries = UtaTenFurigana.entriesFromHtml(html)
        assertTrue(entries.any { it.surface == "踏" && it.reading == "ふ" })
        assertTrue(entries.any { it.surface == "花" && it.reading == "はな" })
        assertTrue(entries.any { it.surface == "名前" && it.reading == "なまえ" })
        assertTrue(entries.any { it.surface == "地" && it.reading == "ち" })

        // Verify extracted site readings are actually consumed by the per-kanji resolver.
        val line = "踏まれた花の名前"
        val resolved = JapaneseRubyPerKanjiResolver.resolve(
            lineKey = "UTATEN",
            lineText = line,
            leaves = listOf(RubyLeaf("UTATEN:0", line, 0, false, null)),
            overrides = emptyMap(),
            onlineEntries = entries,
        )
        assertEquals("ふまれたはなのなまえ", resolved.readingById["UTATEN:0"])
    }

    @Test
    fun manualUrlAcceptsOnlyUtaTenLyricOrSearchPages() {
        assertTrue(UtaTenFurigana.lookupUrl("https://evil.example/lyric/x").error!!.contains("仅支持"))
        assertTrue(UtaTenFurigana.lookupUrl("http://utaten.com/lyric/x").error!!.contains("仅支持"))
        assertTrue(UtaTenFurigana.lookupUrl("https://utaten.com/artist/123/").error!!.contains("歌词页或搜索结果页"))
        assertTrue(UtaTenFurigana.lookupUrl("not a url").error!!.contains("格式不正确"))
    }

    @Test
    fun sameKanjiUsesTheReadingAtItsOwnPositionEvenWithDifferentPunctuation() {
        val page = """<div class="hiragana"><span><span>空</span><span>そら</span></span>へ<br/><span><span>空</span><span>から</span></span>の箱</div>"""
        val entries = UtaTenFurigana.entriesFromHtml(page)
        fun match(line: String) = JapaneseRubyPerKanjiResolver.resolve(
            "L", line, listOf(RubyLeaf("L:0", "空", 0, false, null)), emptyMap(), entries
        ).readingById["L:0"]
        assertEquals("から", match("空 の箱！"))
        assertEquals("そら", match("空へ"))
        assertEquals(null, match("空"))
    }

    @Test
    fun verifiedPageOverridesWrongExistingReadingInSplitTimedWord() {
        val entries = UtaTenFurigana.entriesFromHtml(
            """<div class="hiragana">後ろの<span><span>正面</span><span>しょうめん</span></span>は誰？</div>""")
        val line = "後ろの正面は誰?"
        assertEquals(100, UtaTenFurigana.verify(UtaTenLookup(entries), listOf(line)).matchedPercent)
        assertTrue(!UtaTenFurigana.verify(UtaTenLookup(entries), listOf("正面から走る猫")).successful)
        val result = JapaneseRubyPerKanjiResolver.resolve("L12", line,
            listOf(RubyLeaf("L12:0","正",3,true,"せい"), RubyLeaf("L12:1","面",4,true,"めん")),
            emptyMap(), entries)
        assertEquals("しょう", result.readingById["L12:0"])
        assertEquals("めん", result.readingById["L12:1"])
        assertTrue(result.readings.first().review)
        assertEquals("せい", result.readings.first().originalReading)
        assertTrue(UtaTenFurigana.firstPages("１","MOB CHOIR").single().contains("mi25011022"))
    }

    @Test
    fun avoidsBorrowingSingleCharacterFromAnUnrelatedLine() {
        val entries = UtaTenFurigana.entriesFromHtml(
            """<div class="hiragana"><span><span>生</span><span>なま</span></span>の魚</div>""")
        val result = JapaneseRubyPerKanjiResolver.resolve("L", "生きる",
            listOf(RubyLeaf("L:0","生",0,false,null)), emptyMap(), entries)
        assertTrue(result.readingById.isEmpty())
    }

    @Test
    fun kanaSidecarRequiresUniqueAnchorsAndReportsConflict() {
        val leaves = listOf(RubyLeaf("L:0", "空", 0, false, null))
        val ref = JapaneseRubyPerKanjiResolver.resolve("L", "空へ", leaves, emptyMap(), kanaLine = "ソラヘ")
        assertEquals("そら", ref.readingById["L:0"])
        val other = JapaneseRubyPerKanjiResolver.resolve("L", "空へ", leaves, emptyMap(),
            onlineEntries = listOf(JapaneseReadingEntry("空","から")), kanaLine = "そらへ")
        assertTrue(other.readings.single().review)
        val wrong = JapaneseRubyPerKanjiResolver.resolve("L", "空へ", leaves, emptyMap(), kanaLine = "そらを")
        assertTrue(wrong.readingById.isEmpty())
    }

    @Test fun numericWordRetainsReadingAcrossTimedLeaves() {
        val entries = UtaTenFurigana.entriesFromHtml(
            """<div class="lyricBody">僕ら<span class="ruby"><span class="rb">2人</span><span class="rt">ふたり</span></span>日々を刻み</div>"""
        )
        for (digit in listOf("2", "２")) {
            val resolved = JapaneseRubyPerKanjiResolver.resolve("L", "僕ら${digit}人日々を刻み",
                listOf(RubyLeaf("L:0", digit, 2, false, null), RubyLeaf("L:1", "人", 3, false, null)),
                emptyMap(), entries)
            assertEquals(listOf("ふた", "り"), resolved.readings.map { it.reading })
        }
    }

    @Test fun ignoresEmptyTranslationsAndCredits() {
        assertTrue(!LyricFusion.isTranslation(" // "))
        assertTrue(LyricFusion.isTranslation("A/B"))
        assertTrue(TtmlDomEditor.isNonSungLine("词：常田大希", "AIZO", "King Gnu", 1))
        assertEquals("普通歌词", StudioDraft.displayLines("[00:01.00]普通歌词").single().original)
    }

    @Test fun ellipsisTitleVariantsAndVerifiedKnownPage() {
        val pairs = UtaTenFurigana.searchQueries("Believe in...", "結城アイラ")
        assertTrue(("Believe in…" to "結城アイラ") in pairs)
        assertTrue(("Believe in" to "結城アイラ") in pairs)
        assertEquals(listOf("https://utaten.com/lyric/mi18032601/"),
            UtaTenFurigana.firstPages("Believe in…", "結城アイラ"))
    }

    @Test fun nestedMobileWrappersDoNotConsumeOriginalLyricsOrRuby() {
        val page = """<div class="lyricBody"><div class="hiragana">
            <span class="line"><span><span class="rb">青空</span><span class="rt">あおぞら</span></span>へ
            <span class="phrase"><span><span>飛</span><span>と</span></span>んで</span></span><br>
            <ruby><rb>明日</rb><rp>(</rp><rt>あした</rt><rp>)</rp></ruby>を待つ
            </div></div>"""
        val entries = UtaTenFurigana.entriesFromHtml(page)
        assertEquals(listOf("青空", "明日", "飛"), entries.map { it.surface })
        assertEquals(100, UtaTenFurigana.verify(UtaTenLookup(entries), listOf("青空へ飛んで", "明日を待つ")).matchedPercent)
        val rejected = UtaTenFurigana.verify(UtaTenLookup(entries, sourceUrl = "https://utaten.com/lyric/test/"),
            listOf("星が夜を照らす"))
        assertEquals(0, rejected.matchedPercent)
        assertTrue(!rejected.successful)
        assertEquals("https://utaten.com/lyric/test/", rejected.attemptedUrl)
    }

    @Test fun advancedFormUsesVerifiedFieldNamesAndPrioritizesLyricSearch() {
        val urls = UtaTenFurigana.advancedSearchUrls("Believe in...", "結城アイラ",
            listOf("綴られた", "青空へ飛んで"), listOf("作曲：Evan Call", "作詞：結城アイラ",
                "タイアップ：アニメ", "ハッシュタグ：J-POP"))
        assertTrue(urls[1].contains("beginning="))
        assertTrue(urls[1].contains("artist_name="))
        assertTrue(urls[2].contains("body="))
        assertTrue(urls.any { it.contains("lyricist=") })
        assertTrue(urls.any { it.contains("composer=") })
        assertTrue(urls.any { it.contains("sub_title=") })
        assertTrue(urls.any { it.contains("tag=") })
        assertTrue(urls.none { it.contains("&artist=") || it.contains("&lyric=") })
    }

    @Test fun readsTitleAndArtistFromSameResultRowAndRejectsOtherArtists() {
        val rows = """<table><tr><td><a href="/lyric/other/">Other</a></td><td>Other singer</td></tr>
            <tr><td><a href="/lyric/mi18032601/">Believe in… (TVアニメ)</a></td><td>結城アイラ</td>
            <td><a href="/lyric/mi18032601/">opening</a></td></tr></table>"""
        assertEquals("https://utaten.com/lyric/mi18032601/",
            UtaTenFurigana.lyricUrlsFromSearchHtml(rows, "Believe in...", "結城アイラ").single())
    }

    @Test fun recordingIdentityMustMatchBeforeLyricCoverageCanBeUsed() {
        val original = "https://utaten.com/lyric/jb51104074/"
        val cover = "https://utaten.com/lyric/yn16021706/"
        val lines = listOf("青空へ向かう旅")
        fun page(singer: String) = """<h2>only my railgun 歌詞 とある科学の超電磁砲 OP</h2>
            <h3><a href="/artist/lyric/123/">$singer</a></h3>
            <div class="lyricBody"><ruby>青空<rt>あおぞら</rt></ruby>へ向かう旅</div>
            <h3><a href="/artist/lyric/6881/">fripSide</a></h3>"""
        val wrong = UtaTenFurigana.verify(UtaTenFurigana.pageLookup(page("福原香織とRAB"),
            cover, cover, "only my railgun", "fripSide"), lines)
        assertTrue(!wrong.successful)
        assertTrue(wrong.error!!.contains("歌手不匹配"))
        assertEquals(cover, wrong.attemptedUrl)
        val correct = UtaTenFurigana.verify(UtaTenFurigana.pageLookup(page("fripSide"),
            original, original, "only my railgun", "fripSide"), lines)
        assertTrue(correct.successful)
        assertEquals(100, correct.matchedPercent)
        assertTrue(!UtaTenFurigana.pageLookup(page("fripSide").replaceFirst("<h3>", "<div>").replaceFirst("</h3>", "</div>"),
            original, original, "only my railgun", "fripSide").successful)
        assertTrue(!UtaTenFurigana.pageLookup(page("fripSide cover"), cover, cover,
            "only my railgun", "fripSide").successful)
        assertTrue(!UtaTenFurigana.pageLookup(page("fripSide"), original, original,
            "other song", "fripSide").successful)
        assertTrue(UtaTenFurigana.sameTitle("Again and Again (eyes mix)", "Again and Again"))
        assertEquals(listOf(original), UtaTenFurigana.firstPages("only my railgun", "fripSide"))
        val rows = """<table><tr><td><a href="$cover">only my railgun</a></td><td>福原香織とRAB</td></tr>
            <tr><td><a href="$original">only my railgun</a></td><td>fripSide</td></tr></table>"""
        assertEquals(listOf(original), UtaTenFurigana.lyricUrlsFromSearchHtml(rows, "only my railgun", "fripSide"))
    }

    @Test fun spellingVariantIsAnEntireWordAndKeepsOriginalTimedLeaves() {
        val line = "宇宙へ向かう旅の途中"
        val html = """<div class="lyricBody"><ruby>宙<rt>そら</rt></ruby>へ向かう旅の途中</div>"""
        val entries = UtaTenFurigana.entriesFromHtml(html)
        val leaves = listOf(RubyLeaf("L:0", "宇", 0, false, null), RubyLeaf("L:1", "宙", 1, false, null))
        val resolved = JapaneseRubyPerKanjiResolver.resolve("L", line, leaves, emptyMap(), entries)
        assertEquals(listOf("そ", "ら"), resolved.readings.map { it.reading })
        assertTrue(resolved.readings.all { it.word == "宇宙" && it.wordStart == 0 && it.review })
        assertTrue(resolved.readings.all { it.reason.orEmpty().contains("网页写作 宙") })
        assertEquals(listOf("そ", "ら"), resolved.readingById.values.toList())
        val whole = JapaneseRubyPerKanjiResolver.resolve("L", line,
            listOf(RubyLeaf("L:0", "宇宙", 0, false, null)), emptyMap(), entries)
        assertEquals("そら", whole.readingById["L:0"])
        assertTrue(whole.readings.single().review)
        val conflict = UtaTenFurigana.entriesFromHtml(html.replace("</div>",
            "<ruby>宙<rt>ちゅう</rt></ruby>へ向かう旅の途中</div>"))
        val rejected = JapaneseRubyPerKanjiResolver.resolve("L", line, leaves, emptyMap(), conflict)
        assertTrue(rejected.readings.all { it.reading == null })
    }

    @Test fun secondaryAutomaticSourcesRequireRecordingMetadata() {
        val html = """<script type="application/ld+json">
            {"@type":"MusicRecording","name":"only my railgun","byArtist":{"@type":"MusicGroup","name":"fripSide"}}
            </script>"""
        assertTrue(ReadingSources.matchesRecording(html, "only my railgun", "fripSide"))
        assertTrue(!ReadingSources.matchesRecording(html, "only my railgun", "福原香織とRAB"))
        assertTrue(!ReadingSources.matchesRecording("<h1>only my railgun</h1>", "only my railgun", "fripSide"))
    }
}
