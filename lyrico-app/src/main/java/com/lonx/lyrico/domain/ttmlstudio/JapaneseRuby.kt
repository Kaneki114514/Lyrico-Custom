package com.lonx.lyrico.domain.ttmlstudio

/**
 * An intentionally conservative, offline seed lexicon.
 *
 * Entries describe whole words/inflected forms and their reading. The engine never derives a
 * reading from a kanji's default on/kun reading: an unmatched word stays unresolved for manual
 * review. Entries may carry [segments] when a source timed span splits a word character by
 * character and its reading cannot be distributed reliably by alignment alone.
 */
data class JapaneseReadingEntry(
    val surface: String,
    val reading: String,
    val segments: List<String>? = null,
)

object JapaneseScript {
    fun isHan(ch: Char): Boolean = ch == '々' || ch.code in 0x3400..0x4DBF || ch.code in 0x4E00..0x9FFF ||
        ch.code in 0xF900..0xFAFF

    fun isRubyBase(ch: Char) = isHan(ch) || ch in '0'..'9' || ch in '０'..'９' || ch == '〇'
    fun hasRubyBase(text: String) = text.any(::isRubyBase) || containsHan(text)

    fun isHiragana(ch: Char): Boolean = ch in '\u3041'..'\u3096' || ch == '\u309D' || ch == '\u309E'

    fun isKatakana(ch: Char): Boolean = ch in '\u30A1'..'\u30FA' || ch in '\u30FD'..'\u30FE'

    fun isKana(ch: Char): Boolean = isHiragana(ch) || isKatakana(ch) || ch == 'ー'

    fun isSupplementaryHan(text: String, index: Int): Boolean {
        if (!text[index].isHighSurrogate()) return false
        val point = text.codePointAt(index)
        return point in 0x20000..0x2FA1F || point in 0x30000..0x3347F
    }

    fun containsHan(text: String): Boolean = text.indices.any { isHan(text[it]) || isSupplementaryHan(text, it) }

    fun hanCount(text: String): Int = text.indices.count { isHan(text[it]) || isSupplementaryHan(text, it) }

    fun containsKana(text: String): Boolean = text.any(::isKana)

    fun isReading(text: String): Boolean = text.isNotEmpty() && text.all {
        isHiragana(it) || isKatakana(it) || it == 'ー'
    }

    internal fun hiragana(ch: Char): Char = if (isKatakana(ch)) (ch.code - 0x60).toChar() else ch
}

/** Conservative offline lexicon. Missing words are reported for review, never guessed. */
object JapaneseReadingLexicon {
    private val entries: List<JapaneseReadingEntry> = listOf(
        JapaneseReadingEntry("2人", "ふたり"), JapaneseReadingEntry("２人", "ふたり"),
        JapaneseReadingEntry("1人", "ひとり"), JapaneseReadingEntry("１人", "ひとり"),
        // Pronouns and high-confidence nouns.
        JapaneseReadingEntry("貴方", "あなた"),
        JapaneseReadingEntry("僕", "ぼく"),
        JapaneseReadingEntry("私", "わたし"),
        JapaneseReadingEntry("君", "きみ"),
        JapaneseReadingEntry("心", "こころ"),
        JapaneseReadingEntry("裸足", "はだし"),
        JapaneseReadingEntry("名前", "なまえ", listOf("な", "まえ")),
        JapaneseReadingEntry("両手", "りょうて", listOf("りょう", "て")),
        JapaneseReadingEntry("木陰", "こかげ", listOf("こ", "かげ")),
        JapaneseReadingEntry("根本", "ねもと", listOf("ね", "もと")),
        JapaneseReadingEntry("迷路", "めいろ", listOf("めい", "ろ")),
        JapaneseReadingEntry("出会う", "であう", listOf("で", "あ", "う")),
        JapaneseReadingEntry("一つ", "ひとつ"),
        JapaneseReadingEntry("二人", "ふたり", listOf("ふ", "たり")),
        JapaneseReadingEntry("世界", "せかい"),
        JapaneseReadingEntry("時間", "じかん"),
        JapaneseReadingEntry("未来", "みらい"),
        JapaneseReadingEntry("記憶", "きおく"),
        JapaneseReadingEntry("約束", "やくそく"),
        JapaneseReadingEntry("永遠", "えいえん"),
        JapaneseReadingEntry("奇跡", "きせき"),
        JapaneseReadingEntry("希望", "きぼう"),
        JapaneseReadingEntry("答え", "こたえ"),
        JapaneseReadingEntry("意味", "いみ"),
        JapaneseReadingEntry("理由", "りゆう"),
        JapaneseReadingEntry("涙", "なみだ"),
        JapaneseReadingEntry("笑顔", "えがお"),
        JapaneseReadingEntry("歌詞", "かし"),
        JapaneseReadingEntry("音楽", "おんがく"),
        JapaneseReadingEntry("太陽", "たいよう"),
        JapaneseReadingEntry("光", "ひかり"),
        JapaneseReadingEntry("影", "かげ"),
        JapaneseReadingEntry("声", "こえ"),
        JapaneseReadingEntry("夢", "ゆめ"),
        JapaneseReadingEntry("星", "ほし"),
        JapaneseReadingEntry("月", "つき"),
        JapaneseReadingEntry("空", "そら"),
        JapaneseReadingEntry("海", "うみ"),
        JapaneseReadingEntry("風", "かぜ"),
        JapaneseReadingEntry("雲", "くも"),
        JapaneseReadingEntry("砂", "すな"),
        JapaneseReadingEntry("波", "なみ"),
        JapaneseReadingEntry("花", "はな"),
        JapaneseReadingEntry("雨", "あめ"),
        JapaneseReadingEntry("朝", "あさ"),
        JapaneseReadingEntry("夜", "よる"),
        JapaneseReadingEntry("今日", "きょう"),
        JapaneseReadingEntry("明日", "あした"),
        JapaneseReadingEntry("昨日", "きのう"),
        JapaneseReadingEntry("春", "はる"),
        JapaneseReadingEntry("夏", "なつ"),
        JapaneseReadingEntry("秋", "あき"),
        JapaneseReadingEntry("冬", "ふゆ"),

        // Inflected forms: align the kanji stem to the reading with surrounding kana anchors.
        JapaneseReadingEntry("描いた", "かいた"),
        JapaneseReadingEntry("大きく", "おおきく"),
        JapaneseReadingEntry("大きな", "おおきな"),
        JapaneseReadingEntry("小さく", "ちいさく"),
        JapaneseReadingEntry("小さな", "ちいさな"),
        JapaneseReadingEntry("少なく", "すくなく"),
        JapaneseReadingEntry("少ない", "すくない"),
        JapaneseReadingEntry("少しずつ", "すこしずつ"),
        JapaneseReadingEntry("膨らむ", "ふくらむ"),
        JapaneseReadingEntry("流す", "ながす"),
        JapaneseReadingEntry("流れる", "ながれる"),
        JapaneseReadingEntry("風を", "かぜを"),
        JapaneseReadingEntry("雲を", "くもを"),
        JapaneseReadingEntry("砂を", "すなを"),
        JapaneseReadingEntry("波も", "なみも"),
        JapaneseReadingEntry("夢を", "ゆめを"),
        JapaneseReadingEntry("空より", "そらより"),
        JapaneseReadingEntry("海より", "うみより"),
        JapaneseReadingEntry("目を", "めを"),
        JapaneseReadingEntry("手を", "てを"),
        JapaneseReadingEntry("作った", "つくった"),
        JapaneseReadingEntry("呑み込んで", "のみこんで"),
        JapaneseReadingEntry("呑み込む", "のみこむ"),
        JapaneseReadingEntry("眺める", "ながめる"),
        JapaneseReadingEntry("見ていた", "みていた"),
        JapaneseReadingEntry("見てた", "みてた"),
        JapaneseReadingEntry("変わっていく", "かわっていく"),
        JapaneseReadingEntry("変わる", "かわる"),
        JapaneseReadingEntry("走っていく", "はしっていく"),
        JapaneseReadingEntry("走る", "はしる"),
        JapaneseReadingEntry("長い", "ながい"),
        JapaneseReadingEntry("長く", "ながく"),
        JapaneseReadingEntry("恐れない", "おそれない"),
        JapaneseReadingEntry("恐れる", "おそれる"),
        JapaneseReadingEntry("先も", "さきも"),
        JapaneseReadingEntry("先を", "さきを"),
        JapaneseReadingEntry("壁に", "かべに"),
        JapaneseReadingEntry("塔を", "とうを"),
        JapaneseReadingEntry("追いつけない", "おいつけない"),
        JapaneseReadingEntry("追いかける", "おいかける"),
        JapaneseReadingEntry("人に", "ひとに"),
        JapaneseReadingEntry("越えられない", "こえられない"),
        JapaneseReadingEntry("越える", "こえる"),
        JapaneseReadingEntry("竦む", "すくむ"),
        JapaneseReadingEntry("諦めて", "あきらめて"),
        JapaneseReadingEntry("諦める", "あきらめる"),
        JapaneseReadingEntry("眠っていく", "ねむっていく"),
        JapaneseReadingEntry("眠る", "ねむる"),
        JapaneseReadingEntry("忘れていく", "わすれていく"),
        JapaneseReadingEntry("忘れる", "わすれる"),
        JapaneseReadingEntry("崩れる", "くずれる"),
        JapaneseReadingEntry("崩れていく", "くずれていく"),
        JapaneseReadingEntry("育っていく", "そだっていく"),
        JapaneseReadingEntry("育つ", "そだつ"),
        JapaneseReadingEntry("歩いていく", "あるいていく"),
        JapaneseReadingEntry("歩く", "あるく"),
        JapaneseReadingEntry("頭の", "あたまの"),
        JapaneseReadingEntry("真ん中", "まんなか"),
        JapaneseReadingEntry("木の", "きの"),
        JapaneseReadingEntry("確かに", "たしかに"),
        JapaneseReadingEntry("迷いながら", "まよいながら"),
        JapaneseReadingEntry("迷う", "まよう"),
        JapaneseReadingEntry("遠くを", "とおくを"),
        JapaneseReadingEntry("遠く", "とおく"),
        JapaneseReadingEntry("近く", "ちかく"),
        JapaneseReadingEntry("新しい", "あたらしい"),
        JapaneseReadingEntry("古い", "ふるい"),
        JapaneseReadingEntry("美しい", "うつくしい"),
        JapaneseReadingEntry("嬉しい", "うれしい"),
        JapaneseReadingEntry("悲しい", "かなしい"),
        JapaneseReadingEntry("寂しい", "さびしい"),
        JapaneseReadingEntry("優しい", "やさしい"),
        JapaneseReadingEntry("強い", "つよい"),
        JapaneseReadingEntry("弱い", "よわい"),
        JapaneseReadingEntry("高い", "たかい"),
        JapaneseReadingEntry("低い", "ひくい"),
        JapaneseReadingEntry("白い", "しろい"),
        JapaneseReadingEntry("黒い", "くろい"),
        JapaneseReadingEntry("赤い", "あかい"),
        JapaneseReadingEntry("青い", "あおい"),
        JapaneseReadingEntry("見える", "みえる"),
        JapaneseReadingEntry("聴こえる", "きこえる"),
        JapaneseReadingEntry("聞こえる", "きこえる"),
        JapaneseReadingEntry("探す", "さがす"),
        JapaneseReadingEntry("見つける", "みつける"),
        JapaneseReadingEntry("忘れない", "わすれない"),
        JapaneseReadingEntry("覚えている", "おぼえている"),
        JapaneseReadingEntry("歌う", "うたう"),
        JapaneseReadingEntry("歌って", "うたって"),
        JapaneseReadingEntry("笑う", "わらう"),
        JapaneseReadingEntry("笑って", "わらって"),
        JapaneseReadingEntry("泣いて", "ないて"),
        JapaneseReadingEntry("泣く", "なく"),
        JapaneseReadingEntry("生きる", "いきる"),
        JapaneseReadingEntry("生きていく", "いきていく"),
        JapaneseReadingEntry("死ぬ", "しぬ"),
        JapaneseReadingEntry("行く", "いく"),
        JapaneseReadingEntry("来る", "くる"),
        JapaneseReadingEntry("帰る", "かえる"),
        JapaneseReadingEntry("始まる", "はじまる"),
        JapaneseReadingEntry("終わる", "おわる"),
        JapaneseReadingEntry("続く", "つづく"),
        JapaneseReadingEntry("変わらない", "かわらない"),
        JapaneseReadingEntry("変わって", "かわって"),
        JapaneseReadingEntry("変えて", "かえて"),
        JapaneseReadingEntry("選ぶ", "えらぶ"),
        JapaneseReadingEntry("信じる", "しんじる"),
        JapaneseReadingEntry("感じる", "かんじる"),
        JapaneseReadingEntry("考える", "かんがえる"),
        JapaneseReadingEntry("思う", "おもう"),
        JapaneseReadingEntry("言う", "いう"),
        JapaneseReadingEntry("呼ぶ", "よぶ"),
    ).sortedByDescending { it.surface.length }

    fun findLongestAt(
        surface: String,
        index: Int,
        onlineEntries: List<JapaneseReadingEntry> = emptyList(),
        useOfflineLexicon: Boolean = true,
    ): JapaneseReadingEntry? {
        fun matches(entry: JapaneseReadingEntry, enforceBoundary: Boolean): Boolean {
            if (!surface.startsWith(entry.surface, index)) return false
            if (!enforceBoundary) return true
            // Do not cut a longer kanji compound into a shorter lexicon word.
            if (JapaneseScript.isHan(entry.surface.first()) && index > 0 &&
                JapaneseScript.isHan(surface[index - 1])) return false
            if (JapaneseScript.isHan(entry.surface.last()) &&
                index + entry.surface.length < surface.length &&
                JapaneseScript.isHan(surface[index + entry.surface.length])) return false
            return true
        }
        // UtaTen's rb/rt spans are already word-segmented by the site, so adjacent pairs such as
        // 深層 + 心理 must be accepted even though the whole run is kanji.
        val online = onlineEntries.filter { matches(it, enforceBoundary = false) }.maxByOrNull { it.surface.length }
        val offline = if (useOfflineLexicon) entries.firstOrNull { matches(it, enforceBoundary = true) } else null
        return if (online != null && (offline == null || online.surface.length >= offline.surface.length)) {
            // Same word/reading: keep manually curated per-character segments while the online
            // source still wins for the reading itself.
            if (online.segments == null && offline != null && offline.surface == online.surface &&
                offline.reading == online.reading && offline.segments != null) online.copy(segments = offline.segments)
            else online
        } else {
            offline
        }
    }
}

internal data class RubyLeaf(
    val id: String,
    val text: String,
    val offset: Int,
    val alreadyAnnotated: Boolean,
    val existingReading: String?,
)

internal data class RubyResolution(
    val readings: List<TtmlReadingCandidate>,
    val readingById: Map<String, String>,
)

internal object JapaneseRubyResolver {
    fun resolve(
        lineKey: String,
        lineText: String,
        leaves: List<RubyLeaf>,
        overrides: Map<String, String>,
        onlineEntries: List<JapaneseReadingEntry> = emptyList(),
        bestEffortFallback: Boolean = true,
        useOfflineLexicon: Boolean = true,
    ): RubyResolution {
        val candidates = mutableListOf<TtmlReadingCandidate>()
        val resolved = linkedMapOf<String, String>()
        val chars = lineText.toCharArray()
        val runAt = arrayOfNulls<Pair<String, Int>>(chars.size)
        val segmentAt = arrayOfNulls<String>(chars.size)
        val covered = BooleanArray(chars.size)

        var index = 0
        while (index < chars.size) {
            val entry = JapaneseReadingLexicon.findLongestAt(lineText, index, onlineEntries, useOfflineLexicon)
            if (entry == null) {
                index++
                continue
            }
            val aligned = align(entry) ?: run {
                index += entry.surface.length
                continue
            }
            if (aligned.segments != null) {
                aligned.segments.forEachIndexed { offset, reading ->
                    val pos = index + offset
                    if (!covered[pos] && reading.isNotEmpty()) {
                        segmentAt[pos] = reading
                        covered[pos] = true
                    }
                }
            } else {
                aligned.runs.forEach { run ->
                    val hanSurface = entry.surface.substring(run.start, run.endInclusive + 1)
                    val pieces = if (hanSurface.all(JapaneseScript::isHan)) {
                        KanjiFallbackReading.segmentWord(hanSurface, run.reading)
                    } else {
                        null
                    }
                    if (pieces != null) {
                        pieces.forEachIndexed { offset, piece ->
                            val pos = index + run.start + offset
                            if (!covered[pos] && piece.isNotEmpty()) {
                                segmentAt[pos] = piece
                                covered[pos] = true
                            }
                        }
                    } else {
                        val value = run.reading to (index + run.start)
                        for (pos in (index + run.start)..(index + run.endInclusive)) {
                            if (!covered[pos]) {
                                runAt[pos] = value
                                covered[pos] = true
                            }
                        }
                    }
                }
            }
            index += entry.surface.length
        }

        var leafOrdinal = 0
        for (leaf in leaves) {
            val id = "$lineKey:$leafOrdinal"
            leafOrdinal++
            if (!JapaneseScript.containsHan(leaf.text)) continue
            val override = overrides[id]?.trim()?.takeIf(String::isNotEmpty)
            val manualReading = override?.takeIf(JapaneseScript::isReading)
            val automatic = if (leaf.alreadyAnnotated) {
                leaf.existingReading?.takeIf(JapaneseScript::isReading)
            } else {
                buildReading(lineText, leaf.offset, leaf.offset + leaf.text.length, segmentAt, runAt)
            }
            var guessed = false
            val reading = when {
                override == null -> automatic
                manualReading != null -> manualReading
                else -> null
            }
            val effectiveReading = if (reading == null && override == null && bestEffortFallback) {
                guessed = true
                bestEffortReading(leaf.text)
            } else {
                reading
            }
            if (effectiveReading != null) {
                resolved[id] = effectiveReading
                candidates += TtmlReadingCandidate(
                    id = id,
                    lineKey = lineKey,
                    leafIndex = leafOrdinal - 1,
                    base = leaf.text,
                    reading = effectiveReading,
                    resolved = true,
                    manual = manualReading != null,
                    bestEffortGuess = guessed,
                )
            } else {
                candidates += TtmlReadingCandidate(
                    id = id,
                    lineKey = lineKey,
                    leafIndex = leafOrdinal - 1,
                    base = leaf.text,
                    reading = null,
                    resolved = false,
                    reason = when {
                        override != null -> "手动读音必须仅包含假名"
                        !useOfflineLexicon -> "UtaTen 未提供此词读音，请手动填写或粘贴正确网页"
                        else -> "离线词典未覆盖，需人工确认读音"
                    },
                )
            }
        }
        return RubyResolution(candidates, resolved)
    }

    /** User-requested safety net: every remaining kanji gets an editable kana reading. */
    private fun bestEffortReading(text: String): String {
        val out = StringBuilder()
        for (ch in text) {
            when {
                JapaneseScript.isHan(ch) -> out.append(KanjiFallbackReading.readingFor(ch))
                JapaneseScript.isKana(ch) -> out.append(JapaneseScript.hiragana(ch))
                else -> Unit
            }
        }
        return out.toString().takeIf(JapaneseScript::isReading) ?: "か"
    }

    private data class Run(val start: Int, val endInclusive: Int, val reading: String)
    private data class Alignment(val segments: List<String>? = null, val runs: List<Run> = emptyList())

    private fun align(entry: JapaneseReadingEntry): Alignment? {
        val surface = entry.surface
        entry.segments?.let { segments ->
            if (segments.size != surface.length || segments.any { it.isEmpty() } ||
                segments.any { part -> part.any { !JapaneseScript.isKana(it) } } ||
                segments.joinToString("") != entry.reading) return null
            return Alignment(segments = segments)
        }
        val reading = entry.reading
        if (!JapaneseScript.isReading(reading)) return null
        val runs = mutableListOf<Run>()
        var r = 0
        var i = 0
        while (i < surface.length) {
            if (JapaneseScript.isHan(surface[i])) {
                val start = i
                while (i < surface.length && JapaneseScript.isHan(surface[i])) i++
                val end = i - 1
                val nextIsKana = i < surface.length && JapaneseScript.isKana(surface[i])
                val runReading = if (nextIsKana) {
                    val anchor = JapaneseScript.hiragana(surface[i])
                    var found = -1
                    for (j in r until reading.length) {
                        if (JapaneseScript.hiragana(reading[j]) == anchor) {
                            found = j
                            break
                        }
                    }
                    if (found < 0) return null
                    reading.substring(r, found).also { r = found }
                } else {
                    if (r > reading.length) return null
                    reading.substring(r).also { r = reading.length }
                }
                if (runReading.isEmpty()) return null
                runs += Run(start, end, runReading)
            } else if (JapaneseScript.isKana(surface[i])) {
                val expected = JapaneseScript.hiragana(surface[i])
                var found = -1
                for (j in r until reading.length) {
                    if (JapaneseScript.hiragana(reading[j]) == expected) {
                        found = j
                        break
                    }
                }
                if (found < 0) return null
                r = found + 1
                i++
            } else {
                return null
            }
        }
        if (r != reading.length) return null
        return Alignment(runs = runs)
    }

    private fun buildReading(
        line: String,
        start: Int,
        endExclusive: Int,
        segmentAt: Array<String?>,
        runAt: Array<Pair<String, Int>?>,
    ): String? {
        val out = StringBuilder()
        var pos = start
        while (pos < endExclusive) {
            segmentAt[pos]?.let {
                out.append(it)
                pos++
                continue
            }
            val run = runAt[pos] ?: return null
            val runStart = run.second
            var runEnd = pos
            while (runEnd < line.length && runAt[runEnd] === run) runEnd++
            if (pos != runStart || endExclusive < runEnd) return null
            out.append(run.first)
            pos = runEnd
        }
        return out.toString().takeIf { it.isNotEmpty() }
    }
}
