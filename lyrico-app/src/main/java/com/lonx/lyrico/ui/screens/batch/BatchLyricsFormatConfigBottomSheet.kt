package com.lonx.lyrico.ui.screens.batch

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.lonx.lyrico.R
import com.lonx.lyrico.data.lyrics.LyricsColumnMapping
import com.lonx.lyrico.data.lyrics.LyricsFormat
import com.lonx.lyrico.data.lyrics.LyricsOperation
import com.lonx.lyrico.ui.components.lyrics.LyricsColumnOrderSettings
import com.lonx.lyrico.ui.components.lyrics.LyricsConcurrency
import com.lonx.lyrico.ui.components.lyrics.LyricsOperationContent
import com.lonx.lyrico.ui.components.sheet.ActionBottomSheet
import com.lonx.lyrico.ui.components.sheet.SheetConfirmActions


@Composable
fun BatchLyricsFormatConfigBottomSheet(
    state: BatchLyricsFormatUiState,
    onDismiss: () -> Unit,
    onMode: (String) -> Unit,
    onFormat: (LyricsFormat) -> Unit,
    onConcurrency: (Int) -> Unit,
    onTwoColumnMapping: (LyricsColumnMapping) -> Unit,
    onThreeColumnMapping: (LyricsColumnMapping) -> Unit,
    onConfirm: () -> Unit
) {
    ActionBottomSheet(
        scrollContent = false,
        footer = {
            SheetConfirmActions(
                cancelText = stringResource(R.string.cancel),
                confirmText = stringResource(R.string.lyrics_process_action),
                onCancel = onDismiss,
                onConfirm = onConfirm,
            )
        },
        show = state.showConfigDialog,
        title = stringResource(state.operation.titleRes),
        onDismissRequest = onDismiss,
        content = {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
            ) {
                if (state.operation == LyricsOperation.CONVERT) {
                    listOf("off" to "常规格式转换", "quick" to "TTML 美化 · 封面取色与日语注音",
                        "fusion" to "TTML 合并 · 日语歌搜索原文和翻译",
                        "external" to "外置 TTML · 同目录美化与保存").forEach { (mode, label) ->
                        com.lonx.lyrico.ui.components.button.PillButton(label, { onMode(mode) },
                            Modifier.fillMaxWidth(), selected = state.studioMode == mode)
                    }
                }
                if (state.studioMode != "off") {
                    androidx.compose.material3.Text(if (state.studioMode == "external")
                        "依次读取同名 TTML、LRC 或主歌词，只写同名 TTML。已有 TTML 会先备份再覆盖，写入失败尝试恢复。日语唱词会联网。"
                        else "逐首处理主歌词，写入前备份。日语歌会联网，其他歌曲仅取色。缺失、冲突或无法校对时跳过。")
                } else if (state.operation == LyricsOperation.SORT) {
                    LyricsColumnOrderSettings(state.twoColumnMapping, state.threeColumnMapping,
                        onTwoColumnMapping, onThreeColumnMapping)
                } else {
                    LyricsOperationContent(state.operation, state.targetFormat ?: LyricsFormat.PLAIN_LRC, onFormat)
                }
                if (state.studioMode == "off") LyricsConcurrency(state.concurrency, onConcurrency)
            }
        }
    )
}
