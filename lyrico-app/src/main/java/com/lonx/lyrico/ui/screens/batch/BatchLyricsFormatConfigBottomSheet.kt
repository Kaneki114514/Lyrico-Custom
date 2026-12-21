package com.lonx.lyrico.ui.screens.batch

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Alignment
import androidx.compose.material3.Text
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lonx.lyrico.ui.components.Workbench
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
    val convert = state.operation == LyricsOperation.CONVERT
    val mode = state.studioMode
    val studio = convert && mode != "off"
    ActionBottomSheet(
        scrollContent = false,
        footer = {
            SheetConfirmActions(
                cancelText = stringResource(R.string.cancel),
                confirmText = if (!convert) stringResource(R.string.lyrics_process_action) else when (mode) {
                    "external" -> "保存歌词文件"
                    "quick" -> "美化并写入"
                    "fusion" -> "合并并写入"
                    else -> "开始转换"
                },
                onCancel = onDismiss,
                onConfirm = onConfirm,
            )
        },
        show = state.showConfigDialog,
        title = if (convert) "批量处理歌词" else stringResource(state.operation.titleRes),
        onDismissRequest = onDismiss,
        content = {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
            ) {
                if (convert) {
                    val tasks = listOf(
                        Triple("off", "只转换格式", "使用现有歌词，不联网搜索"),
                        Triple("quick", "美化现有歌词", "按封面配色，为日语歌词查找假名"),
                        Triple("fusion", "搜索并合并双语歌词", "为日语歌查找原文和翻译，再配色和标假名"),
                        Triple("external", "另存为 TTML 文件", "保存到歌曲所在文件夹，不改内嵌歌词"))
                    tasks.forEach { (id, label, detail) ->
                        BatchOption(label, detail, mode == id) { onMode(id) }
                    }
                    Spacer(Modifier.height(8.dp))
                }
                if (studio) {
                    Text(if (mode == "external")
                        "依次读取同名 TTML、LRC 或内嵌歌词。已有同名 TTML 将先备份再覆盖。"
                        else "先备份，再写入主歌词。日语歌会联网，其他歌曲仅配色。",
                        color = Workbench.ink, fontSize = 14.sp, modifier = Modifier.padding(10.dp))
                } else if (convert) {
                    Text("输出格式", color = Workbench.ink, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(10.dp))
                    listOf(
                        Triple(LyricsFormat.PLAIN_LRC, "逐行 LRC", "每行一个时间点，会丢失逐字时间"),
                        Triple(LyricsFormat.VERBATIM_LRC, "逐字 LRC", "为字词保留时间，适合逐字高亮"),
                        Triple(LyricsFormat.ENHANCED_LRC, "增强型逐字 LRC", "另一种逐字时间写法，按播放器支持情况选择"),
                        Triple(LyricsFormat.TTML, "TTML（实验性）", "适合支持 TTML 的播放器，可承载样式信息")
                    ).forEach { (format, label, detail) ->
                        BatchOption(label, detail, (state.targetFormat ?: LyricsFormat.PLAIN_LRC) == format) { onFormat(format) }
                    }
                    Text("逐行歌词无法通过格式转换还原准确的逐字时间。并发数决定同时处理几首歌。",
                        color = Workbench.ink.copy(alpha = .75f), fontSize = 13.sp, modifier = Modifier.padding(10.dp))
                } else if (state.operation == LyricsOperation.SORT) {
                    LyricsColumnOrderSettings(state.twoColumnMapping, state.threeColumnMapping,
                        onTwoColumnMapping, onThreeColumnMapping)
                } else {
                    LyricsOperationContent(state.operation, state.targetFormat ?: LyricsFormat.PLAIN_LRC, onFormat)
                }
                if (!studio) LyricsConcurrency(state.concurrency, onConcurrency)
            }
        }
    )
}

@Composable
private fun BatchOption(label: String, description: String, active: Boolean, choose: () -> Unit) {
    val ink = Workbench.ink
    val accent = Workbench.accent
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp).clip(RoundedCornerShape(16.dp))
        .background(if (active) accent.copy(alpha = .16f) else ink.copy(alpha = .055f))
        .selectable(active, role = androidx.compose.ui.semantics.Role.RadioButton, onClick = choose)
        .padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, fontSize = 16.sp, fontWeight = FontWeight.Medium, color = ink)
            Text(description, fontSize = 13.sp, lineHeight = 18.sp, color = ink.copy(alpha = .72f))
        }
        if (active) Text("✓", color = accent, fontWeight = FontWeight.Bold, fontSize = 20.sp)
    }
}
