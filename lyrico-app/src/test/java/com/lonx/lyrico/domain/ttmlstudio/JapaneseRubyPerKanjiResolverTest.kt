package com.lonx.lyrico.domain.ttmlstudio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class JapaneseRubyPerKanjiResolverTest {
    @Test
    fun splitsUtaTenWholeWordReadingAcrossIndividuallyTimedKanji() {
        val result = JapaneseRubyPerKanjiResolver.resolve(
            lineKey = "L1",
            lineText = "正体",
            leaves = listOf(
                RubyLeaf("L1:0", "正", 0, false, null),
                RubyLeaf("L1:1", "体", 1, false, null),
            ),
            overrides = emptyMap(),
            onlineEntries = listOf(JapaneseReadingEntry("正体", "しょうたい")),
            bestEffortFallback = false,
            useOfflineLexicon = false,
        )

        assertEquals(listOf("正", "体"), result.readings.map { it.base })
        assertEquals(listOf("しょう", "たい"), result.readings.map { it.reading })
        assertEquals("しょう", result.readingById["L1:0"])
        assertEquals("たい", result.readingById["L1:1"])
    }

    @Test
    fun unmatchedKanjiRemainBlankButEachHasAnIndependentManualOverride() {
        val result = JapaneseRubyPerKanjiResolver.resolve(
            lineKey = "L2",
            lineText = "未知",
            leaves = listOf(
                RubyLeaf("L2:0", "未", 0, false, null),
                RubyLeaf("L2:1", "知", 1, false, null),
            ),
            overrides = mapOf("L2:0:k0" to "み", "L2:1:k0" to "ち"),
            onlineEntries = emptyList(),
            bestEffortFallback = false,
            useOfflineLexicon = false,
        )

        assertEquals(listOf("み", "ち"), result.readings.map { it.reading })
        assertTrue(result.readings.all { it.resolved && it.manual })
        assertEquals("み", result.readingById["L2:0"])
        assertEquals("ち", result.readingById["L2:1"])
    }

    @Test
    fun alignsMixedKanjiAndKanaUsingKanaAnchors() {
        val result = JapaneseRubyPerKanjiResolver.resolve(
            lineKey = "L4",
            lineText = "食べる",
            leaves = listOf(RubyLeaf("L4:0", "食べる", 0, false, null)),
            overrides = emptyMap(),
            onlineEntries = listOf(JapaneseReadingEntry("食べる", "たべる")),
            bestEffortFallback = false,
            useOfflineLexicon = false,
        )

        assertEquals("た", result.readings.single().reading)
        assertEquals("食", result.readings.single().base)
        assertEquals("た", result.readingById["L4:0"])
    }

    @Test
    fun unmatchedKanjiAreExposedAsSeparateEmptyCandidates() {
        val result = JapaneseRubyPerKanjiResolver.resolve(
            lineKey = "L3",
            lineText = "未確認",
            leaves = listOf(RubyLeaf("L3:0", "未確認", 0, false, null)),
            overrides = emptyMap(),
            onlineEntries = emptyList(),
            bestEffortFallback = false,
            useOfflineLexicon = false,
        )

        assertEquals(listOf("未", "確", "認"), result.readings.map { it.base })
        assertTrue(result.readings.all { !it.resolved && it.reading == null })
        assertTrue(result.readingById.isEmpty())
    }

    @Test
    fun keepsWholeReadingAndDoesNotSeparateSmallKana() {
        val result = JapaneseRubyPerKanjiResolver.resolve("L1", "今日", listOf(
            RubyLeaf("L1:0", "今日", 0, false, null)), emptyMap(),
            listOf(JapaneseReadingEntry("今日", "きょう")))
        assertEquals("きょう", result.readingById["L1:0"])
        assertEquals(listOf("きょう"), result.readings.map { it.reading })
    }

    @Test
    fun failedMatchAllowsShorterOnlineEntry() {
        val result = JapaneseRubyPerKanjiResolver.resolve("L1", "昨日", listOf(
            RubyLeaf("L1:0", "昨", 0, false, null), RubyLeaf("L1:1", "日", 1, false, null)),
            emptyMap(), listOf(JapaneseReadingEntry("昨日", "ひ"), JapaneseReadingEntry("日", "ひ")))
        assertEquals(listOf(null, "ひ"), result.readings.map { it.reading })
    }
}
