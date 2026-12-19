package com.lonx.lyrico.ui.screens.ttmlstudio

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.lonx.lyrico.domain.ttmlstudio.CoverImage
import com.lonx.lyrico.domain.ttmlstudio.LyricColorPalette
import com.lonx.lyrico.domain.ttmlstudio.TtmlColorSource
import com.lonx.lyrico.domain.ttmlstudio.TtmlQaStatus
import com.lonx.lyrico.domain.ttmlstudio.TtmlQualityCheck
import com.lonx.lyrico.domain.ttmlstudio.TtmlReadingCandidate
import com.lonx.lyrico.domain.ttmlstudio.TtmlStudioEngine
import com.lonx.lyrico.domain.ttmlstudio.TtmlStudioRequest
import com.lonx.lyrico.domain.ttmlstudio.TtmlStudioResult
import com.lonx.lyrico.domain.ttmlstudio.TtmlTimePrecision
import com.lonx.lyrico.domain.ttmlstudio.normalizeHex
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

private val studioColors = darkColorScheme(
    primary = Color(0xFFD3C4FF),
    onPrimary = Color(0xFF24124F),
    background = Color(0xFF111015),
    surface = Color(0xFF1B1921),
    onSurface = Color(0xFFF2EDF4),
)

private val Positive = Color(0xFF8EDDB5)
private val Caution = Color(0xFFFFD28A)
private val Blocking = Color(0xFFFF9AA6)
private val MutedInk = Color(0xFFBEB6C7)
private val StudioCard = Color(0xFF211E29)

/**
 * Full-screen, local-only TTML Studio workspace launched from the existing lyrics menu.
 * It never writes the source lyric file: Apply only changes the editor draft, while Export
 * creates a new user-chosen document through SAF.
 */
@Composable
internal fun TtmlStudioDialog(
    rawLyrics: String,
    title: String?,
    artist: String?,
    coverBytes: ByteArray?,
    onDismiss: () -> Unit,
    onApply: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var decodedCover by remember { mutableStateOf<CoverImage?>(null) }
    var coverReady by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<TtmlStudioResult?>(null) }
    var busy by remember { mutableStateOf(true) }
    var message by remember { mutableStateOf<String?>(null) }
    var foregroundDraft by remember { mutableStateOf("") }
    var glowDraft by remember { mutableStateOf("") }
    var coverPalette by remember { mutableStateOf<LyricColorPalette?>(null) }
    var readingDrafts by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var automaticReadings by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var showAllReadings by remember { mutableStateOf(false) }
    var exportMessage by remember { mutableStateOf<String?>(null) }

    val sourceKey = listOf(rawLyrics, title.orEmpty(), artist.orEmpty(), coverBytes?.contentHashCode() ?: 0).hashCode()
    LaunchedEffect(sourceKey) {
        busy = true
        message = null
        val cover = withContext(Dispatchers.Default) { decodeCoverForTtmlStudio(coverBytes) }
        decodedCover = cover
        coverReady = true
        val converted = withContext(Dispatchers.Default) {
            TtmlStudioEngine.convert(
                TtmlStudioRequest(
                    rawLyrics = rawLyrics,
                    title = title,
                    artist = artist,
                    cover = cover,
                )
            )
        }
        result = converted
        coverPalette = converted.palette
        foregroundDraft = converted.palette.foregroundHex
        glowDraft = converted.palette.glowHex
        readingDrafts = converted.readings.associate { it.id to it.reading.orEmpty() }
        automaticReadings = readingDrafts.toMap()
        busy = false
    }

    fun currentOverrides(): Map<String, String> = readingDrafts.filter { (id, value) ->
        val typed = value.trim()
        typed.isNotBlank() && typed != automaticReadings[id].orEmpty()
    }.mapValues { it.value.trim() }

    fun recompute(resetToCover: Boolean) {
        if (busy || !coverReady) return
        val base = coverPalette
        val typedForeground = normalizeHex(foregroundDraft)
        val typedGlow = normalizeHex(glowDraft)
        if (!resetToCover && (typedForeground == null || typedGlow == null)) {
            message = "颜色必须填写为 #RRGGBB，例如 #FFBDC1；本次未替换现有结果。"
            return
        }
        val manual = !resetToCover && base != null &&
            (typedForeground != base.foregroundHex || typedGlow != base.glowHex)
        val foreground = if (resetToCover) base?.foregroundHex else if (manual) typedForeground else null
        val glow = if (resetToCover) base?.glowHex else if (manual) typedGlow else null
        if (resetToCover && base != null) {
            foregroundDraft = base.foregroundHex
            glowDraft = base.glowHex
        } else if (manual) {
            foregroundDraft = typedForeground!!
            glowDraft = typedGlow!!
        }
        val overrides = currentOverrides()
        busy = true
        message = null
        scope.launch {
            val converted = withContext(Dispatchers.Default) {
                TtmlStudioEngine.convert(
                    TtmlStudioRequest(
                        rawLyrics = rawLyrics,
                        title = title,
                        artist = artist,
                        cover = decodedCover,
                        readingOverrides = overrides,
                        manualForegroundHex = foreground,
                        manualGlowHex = glow,
                    )
                )
            }
            result = converted
            readingDrafts = converted.readings.associate { item ->
                item.id to (if (item.manual) readingDrafts[item.id].orEmpty().trim() else item.reading.orEmpty())
            }
            busy = false
        }
    }

    val current = result
    val exportName = "${safeFileName(title.orEmpty().ifBlank { "lyrics" })}_TTML_Studio.ttml"
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/ttml+xml")) { uri ->
        val output = result?.outputTtml
        if (uri != null && !output.isNullOrEmpty()) {
            scope.launch {
                busy = true
                exportMessage = null
                val written = withContext(Dispatchers.IO) {
                    runCatching {
                        val stream = context.contentResolver.openOutputStream(uri, "wt")
                            ?: throw IOException("无法打开导出位置")
                        stream.bufferedWriter(Charsets.UTF_8).use { it.write(output) }
                        output.toByteArray(Charsets.UTF_8).size
                    }
                }
                exportMessage = written.fold(
                    onSuccess = { "已导出 UTF-8 TTML：$exportName（$it 字节）。原始歌词未被覆盖。" },
                    onFailure = { "导出失败：${it.message ?: it.javaClass.simpleName}" },
                )
                busy = false
            }
        }
    }

    Dialog(onDismissRequest = { if (!busy) onDismiss() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        MaterialTheme(colorScheme = studioColors) {
            Surface(modifier = Modifier.fillMaxSize(), color = studioColors.background) {
                Column(modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(start = 18.dp, end = 8.dp, top = 8.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("TTML Studio", fontWeight = FontWeight.Bold, fontSize = 23.sp)
                            Text("一键转换为我的 TTML 样式 · 本地离线处理", color = MutedInk, fontSize = 12.sp)
                        }
                        TextButton(onClick = onDismiss, enabled = !busy) { Text("关闭") }
                    }
                    if (busy) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    } else {
                        HorizontalDivider(color = Color(0xFF35303F))
                    }
                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        if (current == null) {
                            Column(
                                modifier = Modifier.fillMaxSize().padding(28.dp),
                                verticalArrangement = Arrangement.Center,
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                if (busy) CircularProgressIndicator()
                                Spacer(Modifier.height(14.dp))
                                Text(message ?: "正在解析歌词、时间轴与封面…", color = MutedInk)
                            }
                        } else {
                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                item("summary") { StudioSummary(current, message) }
                                item("color-editor") {
                                    ColorEditor(current, foregroundDraft, glowDraft, onForeground = { foregroundDraft = it }, onGlow = { glowDraft = it })
                                }
                                item("preview-title") {
                                    SectionTitle("预览 · 静态深色底，不是椒盐音乐截图")
                                }
                                items(current.previewLines, key = { "preview-${it.lineKey}" }) { line ->
                                    PreviewLine(line, current.palette)
                                }
                                item("reading-title") {
                                    Column {
                                        HorizontalDivider(color = Color(0xFF35303F), modifier = Modifier.padding(vertical = 8.dp))
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Column(Modifier.weight(1f)) {
                                                SectionTitle("读音校对")
                                                Text(
                                                    "${current.readings.size} 个含汉字片段 · ${current.readings.count { !it.resolved }} 处待确认",
                                                    color = MutedInk,
                                                    fontSize = 12.sp,
                                                )
                                            }
                                            if (current.readings.isNotEmpty()) {
                                                TextButton(onClick = { showAllReadings = !showAllReadings }) {
                                                    Text(if (showAllReadings) "只看待确认" else "展开全部")
                                                }
                                            }
                                        }
                                        Text("离线词条不确定时不猜测；可在下方输入平假名/片假名，再点“重新生成并检查”。未改的词保持自动结果。", color = MutedInk, fontSize = 12.sp)
                                    }
                                }
                                val editable = if (showAllReadings) current.readings else current.readings.filter { !it.resolved }
                                if (editable.isEmpty()) {
                                    item("reading-empty") { Text("全部读音已解析；点“展开全部”可逐项人工改写。", color = Positive, fontSize = 13.sp) }
                                } else {
                                    items(editable, key = { "reading-${it.id}" }) { item ->
                                        ReadingEditorRow(item, readingDrafts[item.id].orEmpty()) { value ->
                                            readingDrafts = readingDrafts + (item.id to value)
                                        }
                                    }
                                }
                                item("report-title") {
                                    Column {
                                        HorizontalDivider(color = Color(0xFF35303F), modifier = Modifier.padding(vertical = 8.dp))
                                        SectionTitle("质量检查报告")
                                        Text(
                                            "${current.report.passes.size} 通过 · ${current.report.reviews.size} 人工校对/警告 · ${current.report.blockers.size} 阻止导出",
                                            color = if (current.report.blockers.isEmpty()) Positive else Blocking,
                                            fontSize = 13.sp,
                                        )
                                    }
                                }
                                items(current.report.checks, key = { "check-${it.code}" }) { CheckRow(it) }
                                exportMessage?.let { text -> item("export-result") { InfoBanner(text, Positive) } }
                            }
                        }
                    }
                    if (current != null) {
                        Column(modifier = Modifier.fillMaxWidth().background(Color(0xFF17151D)).padding(horizontal = 12.dp, vertical = 8.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                OutlinedButton(onClick = { recompute(true) }, enabled = !busy, modifier = Modifier.weight(1f)) {
                                    Text("按封面重算", fontSize = 12.sp)
                                }
                                OutlinedButton(onClick = { recompute(false) }, enabled = !busy, modifier = Modifier.weight(1f)) {
                                    Text("重新生成并检查", fontSize = 12.sp)
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                OutlinedButton(
                                    onClick = { exportLauncher.launch(exportName) },
                                    enabled = !busy && current.report.canExport,
                                    modifier = Modifier.weight(1f),
                                ) { Text("导出 .ttml", fontSize = 12.sp) }
                                Button(
                                    onClick = {
                                        if (current.report.canExport) {
                                            onApply(current.outputTtml)
                                            onDismiss()
                                        }
                                    },
                                    enabled = !busy && current.report.canExport,
                                    modifier = Modifier.weight(1f),
                                ) { Text("应用到歌词草稿", fontSize = 12.sp) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StudioSummary(result: TtmlStudioResult, message: String?) {
    StudioCard {
        SectionTitle("转换概览")
        Text(
            buildString {
                append(result.sourceFormat?.name ?: "未识别")
                append(" → TTML · ")
                append(
                    when (result.timePrecision) {
                        TtmlTimePrecision.WORD_LEVEL -> "逐字/逐词时间轴"
                        TtmlTimePrecision.LINE_LEVEL -> "逐行时间轴（无逐字）"
                        TtmlTimePrecision.UNKNOWN -> "时间精度未知"
                    }
                )
            },
            color = Color(0xFFE8E0F2),
            fontSize = 14.sp,
        )
        Spacer(Modifier.height(5.dp))
        Text(result.sourceFormatNote, color = MutedInk, fontSize = 12.sp)
        Spacer(Modifier.height(5.dp))
        Text(
            "Ruby ${result.rubyCount} 处 · 显式着色节点 ${result.explicitColorNodeCount} 个 · 未确认读音 ${result.unresolvedCount} 处",
            color = MutedInk,
            fontSize = 12.sp,
        )
        if (message != null) {
            Spacer(Modifier.height(8.dp))
            InfoBanner(message, Blocking)
        }
        if (!result.report.canExport) {
            Spacer(Modifier.height(8.dp))
            InfoBanner("存在阻止导出的失败项，请先处理报告中标红的检查项。", Blocking)
        }
    }
}

@Composable
private fun ColorEditor(
    result: TtmlStudioResult,
    foregroundDraft: String,
    glowDraft: String,
    onForeground: (String) -> Unit,
    onGlow: (String) -> Unit,
) {
    val palette = result.palette
    StudioCard {
        SectionTitle("封面主题色")
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Swatch(palette.foregroundHex, 42)
            Swatch(palette.glowHex, 42)
            Column {
                Text(
                    when (palette.source) {
                        TtmlColorSource.AMLL_COVER -> "AMLL Oklab 封面取色"
                        TtmlColorSource.MANUAL -> "人工指定颜色"
                        TtmlColorSource.FALLBACK_NO_COVER -> "无封面：白色占位（待确认）"
                    },
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp,
                )
                Text(
                    "前景 ${palette.foregroundHex} · 辉光/注音 ${palette.glowHex}" +
                        (palette.dominantHex?.let { " · 主色族 $it" } ?: ""),
                    color = MutedInk,
                    fontSize = 12.sp,
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = foregroundDraft,
                onValueChange = onForeground,
                label = { Text("前景色 #RRGGBB", fontSize = 11.sp) },
                singleLine = true,
                modifier = Modifier.weight(1f),
                textStyle = androidx.compose.ui.text.TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp),
            )
            OutlinedTextField(
                value = glowDraft,
                onValueChange = onGlow,
                label = { Text("注音辉光色 #RRGGBB", fontSize = 11.sp) },
                singleLine = true,
                modifier = Modifier.weight(1f),
                textStyle = androidx.compose.ui.text.TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp),
            )
        }
        Spacer(Modifier.height(5.dp))
        Text(
            "静态估算背景 ${palette.previewBackgroundHex}：前景对比度 ${formatContrast(palette.foregroundContrast)}，注音 ${formatContrast(palette.glowContrast)}。真实播放器背景未采样。",
            color = MutedInk,
            fontSize = 12.sp,
        )
        Spacer(Modifier.height(4.dp))
        Text("修改颜色或读音后，点底部“重新生成并检查”；“按封面重算”恢复封面算法的颜色。", color = MutedInk, fontSize = 12.sp)
    }
}

@Composable
private fun ReadingEditorRow(item: TtmlReadingCandidate, value: String, onChange: (String) -> Unit) {
    val statusColor = if (item.resolved) Positive else Caution
    Column(
        modifier = Modifier.fillMaxWidth().background(StudioCard, RoundedCornerShape(12.dp)).padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(modifier = Modifier.weight(1f)) {
                Text("${item.id}  ${item.base}", fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                Text(
                    when {
                        !item.resolved -> item.reason ?: "待人工确认"
                        item.manual -> "人工指定"
                        else -> "离线词条解析 · 可修改"
                    },
                    color = statusColor,
                    fontSize = 11.sp,
                )
            }
            OutlinedTextField(
                value = value,
                onValueChange = onChange,
                singleLine = true,
                label = { Text("假名读音", fontSize = 11.sp) },
                modifier = Modifier.weight(0.9f),
                textStyle = androidx.compose.ui.text.TextStyle(fontSize = 15.sp),
            )
        }
    }
}

@Composable
private fun PreviewLine(line: com.lonx.lyrico.domain.ttmlstudio.TtmlPreviewLine, palette: LyricColorPalette) {
    val foreground = parseColorOr(palette.foregroundHex, Color.White)
    val glow = parseColorOr(palette.glowHex, Color(0xFFB7D8D0))
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp)) {
        Text("${line.lineKey}  ${line.original}", color = foreground, fontSize = 18.sp, fontWeight = FontWeight.Medium)
        if (line.rubies.isNotEmpty()) {
            Text(
                line.rubies.joinToString("  ") { "${it.base} → ${it.reading}" },
                color = glow,
                fontSize = 12.sp,
                modifier = Modifier.padding(start = 8.dp, top = 1.dp),
            )
        }
        line.translation?.takeIf(String::isNotBlank)?.let {
            Text(it, color = foreground, fontSize = 13.sp, modifier = Modifier.padding(start = 8.dp, top = 1.dp))
        }
    }
}

@Composable
private fun CheckRow(check: TtmlQualityCheck) {
    val color = when (check.status) {
        TtmlQaStatus.PASS -> Positive
        TtmlQaStatus.REVIEW -> Caution
        TtmlQaStatus.FAIL -> Blocking
    }
    val tag = when (check.status) {
        TtmlQaStatus.PASS -> "通过"
        TtmlQaStatus.REVIEW -> "人工校对"
        TtmlQaStatus.FAIL -> "失败·阻止导出"
    }
    Column(modifier = Modifier.fillMaxWidth().background(StudioCard, RoundedCornerShape(10.dp)).padding(10.dp)) {
        Text("$tag · ${check.title}", color = color, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
        Text(check.detail, color = MutedInk, fontSize = 12.sp)
    }
}

@Composable
private fun StudioCard(content: @Composable () -> Unit) {
    Column(modifier = Modifier.fillMaxWidth().background(StudioCard, RoundedCornerShape(14.dp)).padding(14.dp)) { content() }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = Color(0xFFF4ECFF), modifier = Modifier.padding(bottom = 6.dp))
}

@Composable
private fun InfoBanner(text: String, color: Color) {
    Text(
        text,
        color = color,
        fontSize = 12.sp,
        modifier = Modifier.fillMaxWidth().border(1.dp, color.copy(alpha = 0.55f), RoundedCornerShape(9.dp)).padding(9.dp),
    )
}

@Composable
private fun Swatch(hex: String, size: Int) {
    Box(
        modifier = Modifier.size(size.dp).background(parseColorOr(hex, Color.Gray), RoundedCornerShape(9.dp))
            .border(1.dp, Color(0xFF6E6678), RoundedCornerShape(9.dp))
    )
}

private fun formatContrast(value: Double?): String =
    value?.let { String.format(java.util.Locale.ROOT, "%.2f:1", it) } ?: "未知"

private fun parseColorOr(hex: String, fallback: Color): Color = runCatching {
    Color(android.graphics.Color.parseColor(hex))
}.getOrDefault(fallback)

private fun safeFileName(input: String): String =
    input.replace(Regex("[\\\\/:*?\"<>|\\r\\n]"), "_").trim().trim('.').take(48).ifBlank { "lyrics" }
