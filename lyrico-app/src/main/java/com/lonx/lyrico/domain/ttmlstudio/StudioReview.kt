package com.lonx.lyrico.domain.ttmlstudio

import com.lonx.lyrico.data.lyrics.LyricsFormat
import com.lonx.lyrico.domain.lyrics.document.TtmlXml

/** Verify serialized output before exposing it, regardless of how the input was acquired. */
internal object StudioReview {
    fun finish(
        request: TtmlStudioRequest,
        sourceFormat: LyricsFormat,
        formatNote: String,
        precision: TtmlTimePrecision,
        palette: LyricColorPalette,
        paletteChecks: List<TtmlQualityCheck>,
        guard: TtmlStudioValidator.SourceGuard,
        outcome: DomEditOutcome,
        output: String,
    ): TtmlStudioResult {
        // Parse the exact bytes that the caller will export; never certify a detached DOM.
        val verificationDocument = TtmlXml.parse(output)
        val checks = mutableListOf<TtmlQualityCheck>()
        if (request.applyColors) checks += paletteChecks
        checks += TtmlQualityCheck(
            TtmlQaCategory.XML_SYNTAX,
            TtmlQaStatus.PASS,
            "XML_WELL_FORMED",
            "XML 可解析",
            "输入与导出文本均可由安全 DOM 解析器读取；DOCTYPE 被拒绝",
        )
        val protection = guard.check(verificationDocument)
        if (protection.isEmpty()) {
            checks += TtmlQualityCheck(
                TtmlQaCategory.SOURCE_PROTECTION,
                TtmlQaStatus.PASS,
                "SOURCE_PRESERVED",
                "原文、翻译与时间轴保留",
                "行数、行时间、原文、逐字/逐词计时单元、译文 for/时间、元数据除允许的译文颜色外逐项一致",
            )
        } else {
            protection.forEachIndexed { i, problem ->
                checks += TtmlQualityCheck(
                    TtmlQaCategory.SOURCE_PROTECTION,
                    TtmlQaStatus.FAIL,
                    "SOURCE_CHANGED_$i",
                    "原始内容保护失败",
                    problem,
                )
            }
        }
        val rubyProblems = TtmlStudioValidator.rubyStructure(
            verificationDocument,
            requireTimedBase = precision == TtmlTimePrecision.WORD_LEVEL,
        )
        if (rubyProblems.isEmpty()) {
            checks += TtmlQualityCheck(
                TtmlQaCategory.RUBY,
                TtmlQaStatus.PASS,
                "RUBY_STRUCTURE_VALID",
                "扁平 Ruby 结构",
                "${outcome.rubyCount} 个 container 均为 base+text 两子节点，base 保持原字符与原始时间，注音不带 begin/end",
            )
        } else {
            rubyProblems.take(30).forEachIndexed { i, problem ->
                checks += TtmlQualityCheck(TtmlQaCategory.RUBY, TtmlQaStatus.FAIL, "RUBY_STRUCTURE_$i", "Ruby 结构不合规", problem)
            }
        }
        val unresolved = outcome.readings.filterNot { it.resolved }
        val reviewReadings = outcome.readings.filter { it.resolved && it.review }
        if (reviewReadings.isNotEmpty()) {
            checks += TtmlQualityCheck(TtmlQaCategory.RUBY, TtmlQaStatus.REVIEW, "READING_REVIEW",
                "建议核对 ${reviewReadings.size} 字的来源或分字位置",
                reviewReadings.joinToString("、") { "${it.lineKey} ${it.base}（${it.reading}）" }.take(500))
        }
        val guessed = outcome.readings.filter { it.bestEffortGuess }
        if (outcome.untimed.isNotEmpty() && outcome.timedLeafCount > 0) {
            checks += TtmlQualityCheck(
                TtmlQaCategory.RUBY, TtmlQaStatus.REVIEW, "RUBY_UNTIMED",
                "${outcome.untimed.values.sum()} 个汉字缺少独立时间片，已保留原文",
                outcome.untimed.entries.joinToString("、") { "${it.key}（${it.value} 字）" },
            )
        }
        if (outcome.japaneseLineCount == 0) {
            checks += TtmlQualityCheck(
                TtmlQaCategory.RUBY, TtmlQaStatus.PASS, "RUBY_NOT_NEEDED",
                "无需日语注音", "未检测到带假名的日语演唱行",
            )
        } else if (outcome.timedLeafCount == 0) {
            checks += TtmlQualityCheck(
                TtmlQaCategory.RUBY, TtmlQaStatus.REVIEW, "RUBY_NEEDS_WORD_TIMING",
                "缺少可安全绑定的原始逐字片段",
                "检测到 ${outcome.japaneseLineCount} 行日文，但输入只有逐行时间；没有伪造逐字时间轴，也没有跨行猜测注音。请先提供逐字时间轴或在支持逐字段的输入上生成后人工校对。",
            )
        } else if (unresolved.isNotEmpty()) {
            checks += TtmlQualityCheck(
                TtmlQaCategory.RUBY, TtmlQaStatus.REVIEW, "RUBY_UNRESOLVED",
                "有 ${unresolved.size} 处读音待人工确认",
                unresolved.joinToString("、") { "${it.id}「${it.base}」" }.take(600),
            )
        } else if (guessed.isNotEmpty()) {
            checks += TtmlQualityCheck(
                TtmlQaCategory.RUBY, TtmlQaStatus.REVIEW, "RUBY_BEST_EFFORT_GUESSES",
                "已填充 ${guessed.size} 处备用读音，建议校对",
                "当前结果包含非 UtaTen 的备用读音；正式界面默认关闭此功能，建议逐项核对。",
            )
        } else {
            checks += TtmlQualityCheck(
                TtmlQaCategory.RUBY, TtmlQaStatus.PASS, "RUBY_RESOLVED",
                "读音已解析",
                "${outcome.readings.size} 个可编辑汉字已有读音，含原有、在线和手动注音。请结合演唱校对。",
            )
        }
        if (precision == TtmlTimePrecision.LINE_LEVEL) {
            checks += TtmlQualityCheck(
                TtmlQaCategory.TIMELINE, TtmlQaStatus.REVIEW, "TIMELINE_LINE_ONLY",
                "时间精度：仅逐行",
                "原始输入没有逐字时间戳；保留行 begin/end，未生成任何虚假的逐词起止时间",
            )
        } else {
            checks += TtmlQualityCheck(
                TtmlQaCategory.TIMELINE, TtmlQaStatus.PASS, "TIMELINE_WORD_LEVEL",
                "时间精度：逐字/逐词",
                "原始逐字 begin/end 逐项保留；Ruby 文字节点不占用时间轴",
            )
        }
        if (request.applyColors) {
            val (expectedColorNodes, colorProblems) = TtmlStudioValidator.colorCoverage(verificationDocument, palette)
            if (colorProblems.isEmpty() && expectedColorNodes == outcome.explicitColorNodeCount) {
                checks += TtmlQualityCheck(
                    TtmlQaCategory.COLOR, TtmlQaStatus.PASS, "COLOR_EXPLICIT_COVERAGE",
                    "全部显示文字显式着色",
                    "$expectedColorNodes 个 p/span/译文 text 节点直接带有 tts:color；Ruby text 使用辉光色，其余使用前景色",
                )
            } else {
                colorProblems.take(30).forEachIndexed { i, problem ->
                    checks += TtmlQualityCheck(TtmlQaCategory.COLOR, TtmlQaStatus.FAIL, "COLOR_COVERAGE_$i", "颜色覆盖不完整", problem)
                }
                if (expectedColorNodes != outcome.explicitColorNodeCount) {
                    checks += TtmlQualityCheck(
                        TtmlQaCategory.COLOR, TtmlQaStatus.FAIL, "COLOR_COUNT_MISMATCH", "颜色节点计数不一致",
                        "校验器计数 $expectedColorNodes，编辑器记录 ${outcome.explicitColorNodeCount}",
                    )
                }
            }
            checks += StudioPalette.contrastCheck(palette)
        }
        checks += TtmlQualityCheck(
            TtmlQaCategory.PLAYER_COMPATIBILITY, TtmlQaStatus.REVIEW, "PLAYER_IMPORT_NOT_TESTED",
            "目标播放器兼容性未实测",
            "本模块可验证 TTML/扁平 Ruby/显式颜色结构；未在 Salt Player Android 目标版本上执行导入验收，不把 XML 解析或单元测试声称为播放器兼容性证明",
        )

        val report = TtmlStudioReport(sortChecks(checks))
        return TtmlStudioResult(
            sourceFormat = sourceFormat,
            outputTtml = if (report.canExport) output else "",
            palette = palette,
            readings = outcome.readings,
            previewLines = outcome.previewLines,
            report = report,
            timePrecision = precision,
            rubyCount = outcome.rubyCount,
            unresolvedCount = unresolved.size,
            guessedCount = guessed.size,
            onlineReadingCount = request.onlineReadings.size,
            explicitColorNodeCount = outcome.explicitColorNodeCount,
            sourceFormatNote = formatNote,
        )
    }

    /** Failures block export; review items follow; positive checks come last. */
    fun sortChecks(checks: List<TtmlQualityCheck>): List<TtmlQualityCheck> = checks.sortedBy {
        when (it.status) {
            TtmlQaStatus.FAIL -> 0
            TtmlQaStatus.REVIEW -> 1
            TtmlQaStatus.PASS -> 2
        }
    }

}
