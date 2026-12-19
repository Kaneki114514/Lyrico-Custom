package com.lonx.lyrico.ui.screens.ttmlstudio

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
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
import com.lonx.lyrico.domain.ttmlstudio.JapaneseScript
import com.lonx.lyrico.domain.ttmlstudio.LyricColorPalette
import com.lonx.lyrico.domain.ttmlstudio.TtmlColorSource
import com.lonx.lyrico.domain.ttmlstudio.TtmlQaStatus
import com.lonx.lyrico.domain.ttmlstudio.TtmlQualityCheck
import com.lonx.lyrico.domain.ttmlstudio.TtmlReadingCandidate
import com.lonx.lyrico.domain.ttmlstudio.TtmlStudioEngine
import com.lonx.lyrico.domain.ttmlstudio.TtmlStudioRequest
import com.lonx.lyrico.domain.ttmlstudio.TtmlStudioResult
import com.lonx.lyrico.domain.ttmlstudio.TtmlTimePrecision
import com.lonx.lyrico.domain.ttmlstudio.UtaTenFurigana
import com.lonx.lyrico.domain.ttmlstudio.UtaTenLookup
import com.lonx.lyrico.domain.ttmlstudio.normalizeHex
import com.lonx.lyrico.ui.components.button.PillButton
import com.lonx.lyrico.ui.components.button.PillButtonDefaults
import com.lonx.lyrico.ui.components.button.PillButtonSize
import com.lonx.lyrico.ui.theme.LocalUiEngine
import com.lonx.lyrico.ui.theme.isDarkTheme
import com.moriafly.salt.ui.SaltTheme
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import org.koin.core.context.GlobalContext

private data class StudioLook(
    val background: Color,
    val surface: Color,
    val text: Color,
    val muted: Color,
    val accent: Color,
    val onAccent: Color,
    val divider: Color,
    val positive: Color,
    val caution: Color,
    val blocking: Color,
)

@Composable
private fun studioLook(): StudioLook {
    val salt = LocalUiEngine.current == com.lonx.lyrico.data.settings.UiEngine.SALT
    val background = if (salt) SaltTheme.colors.background else MiuixTheme.colorScheme.background
    val surface = if (salt) SaltTheme.colors.subBackground else MiuixTheme.colorScheme.secondaryContainer
    val text = if (salt) SaltTheme.colors.text else MiuixTheme.colorScheme.onSurface
    val muted = text.copy(alpha = 0.76f)
    val accent = if (salt) SaltTheme.colors.highlight else MiuixTheme.colorScheme.primary
    val onAccent = if (salt) SaltTheme.colors.onHighlight else MiuixTheme.colorScheme.onPrimary
    val dark = isDarkTheme
    return StudioLook(
        background = background,
        surface = surface,
        text = text,
        muted = muted,
        accent = accent,
        onAccent = onAccent,
        divider = muted.copy(alpha = 0.22f),
        positive = if (dark) Color(0xFF8EDDB5) else Color(0xFF147A55),
        caution = if (dark) Color(0xFFFFD28A) else Color(0xFF9A5B00),
        blocking = if (dark) Color(0xFFFF9AA6) else Color(0xFFB42335),
    )
}

private val Positive: Color @Composable get() = studioLook().positive
private val Caution: Color @Composable get() = studioLook().caution
private val Blocking: Color @Composable get() = studioLook().blocking
private val MutedInk: Color @Composable get() = studioLook().muted
private val StudioCard: Color @Composable get() = studioLook().surface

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
    var pendingExportTtml by remember { mutableStateOf<String?>(null) }
    var onlineLookup by remember { mutableStateOf<UtaTenLookup?>(null) }
    var manualUtaTenUrl by remember { mutableStateOf("") }
    var selectedLine by remember { mutableStateOf<String?>(null) }
    var tab by remember { mutableStateOf(0) }
    var networkAttempt by remember { mutableStateOf(0) }

    val sourceKey = listOf(rawLyrics, title.orEmpty(), artist.orEmpty(), coverBytes?.contentHashCode() ?: 0).hashCode()
    LaunchedEffect(sourceKey, networkAttempt) {
        busy = true
        message = null
        val cover = withContext(Dispatchers.Default) { decodeCoverForTtmlStudio(coverBytes) }
        decodedCover = cover
        coverReady = true
        var lookup = withContext(Dispatchers.IO) {
            // Reuse Lyrico's configured proxy/network client when the real app is running.
            // Unit/preview compositions without Koin simply use the standalone HTTPS client.
            val configuredClient = runCatching { GlobalContext.get().get<OkHttpClient>() }.getOrNull()
            if (configuredClient != null) {
                UtaTenFurigana.lookup(title.orEmpty(), artist.orEmpty(), configuredClient)
            } else {
                UtaTenFurigana.lookup(title.orEmpty(), artist.orEmpty())
            }
        }
        if (!lookup.successful && !title.isNullOrBlank() && !artist.isNullOrBlank()) {
            val browserLookup = lookupUtaTenWithWebView(context, title, artist)
            lookup = browserLookup ?: lookup.copy(error = (lookup.error ?: "联网获取失败") + "；WebView 回退也未取得")
        }
        val retry = networkAttempt > 0 && result != null
        if (retry && !lookup.successful && onlineLookup?.successful == true) {
            message = "刷新失败，已保留之前的读音和编辑内容"
            busy = false
            return@LaunchedEffect
        }
        val retained = if (retry) readingDrafts.filter { (id, value) ->
            value.isNotBlank() && value != automaticReadings[id]
        } else emptyMap()
        onlineLookup = lookup
        val converted = withContext(Dispatchers.Default) {
            TtmlStudioEngine.convert(
                TtmlStudioRequest(
                    rawLyrics = rawLyrics,
                    title = title,
                    artist = artist,
                    cover = cover,
                    onlineReadings = lookup.entries,
                    bestEffortReadings = false,
                    offlineReadingsEnabled = false,
                )
            )
        }
        result = converted
        coverPalette = converted.palette
        if (!retry) {
            foregroundDraft = converted.palette.foregroundHex
            glowDraft = converted.palette.glowHex
        }
        automaticReadings = converted.readings.associate { it.id to it.reading.orEmpty() }
        readingDrafts = automaticReadings + retained
        val changedColors = foregroundDraft != converted.palette.foregroundHex || glowDraft != converted.palette.glowHex
        if (retry && (retained.isNotEmpty() || changedColors)) {
            result = withContext(Dispatchers.Default) {
                TtmlStudioEngine.convert(TtmlStudioRequest(rawLyrics, title, artist, cover,
                    readingOverrides = retained, onlineReadings = lookup.entries,
                    manualForegroundHex = if (changedColors) normalizeHex(foregroundDraft) else null,
                    manualGlowHex = if (changedColors) normalizeHex(glowDraft) else null,
                ))
            }
        }
        busy = false
    }

    fun currentOverrides(): Map<String, String> = readingDrafts.filter { (id, value) ->
        val typed = value.trim()
        typed.isNotBlank() && typed != automaticReadings[id].orEmpty()
    }.mapValues { it.value.trim() }

    fun launchConversion(
        foreground: String?,
        glow: String?,
        onDone: ((TtmlStudioResult) -> Unit)? = null,
    ) {
        val submittedDrafts = readingDrafts
        val overrides = currentOverrides()
        val invalid = overrides.keys.firstOrNull { !JapaneseScript.isReading(overrides.getValue(it)) }
        if (invalid != null) {
            val item = result?.readings?.firstOrNull { it.id == invalid }
            message = "${item?.lineKey.orEmpty()}「${item?.base.orEmpty()}」请只填写假名，清空可恢复自动读音"
            tab = 0
            selectedLine = item?.lineKey
            showAllReadings = true
            return
        }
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
                        onlineReadings = onlineLookup?.entries.orEmpty(),
                        bestEffortReadings = false,
                        offlineReadingsEnabled = false,
                    )
                )
            }
            result = converted
            readingDrafts = converted.readings.associate { item ->
                item.id to (if (item.manual) submittedDrafts[item.id].orEmpty().trim() else item.reading.orEmpty())
            }
            busy = false
            onDone?.invoke(converted)
        }
    }

    fun recompute(resetToCover: Boolean) {
        if (busy || !coverReady) return
        val base = coverPalette
        val typedForeground = normalizeHex(foregroundDraft)
        val typedGlow = normalizeHex(glowDraft)
        if (!resetToCover && (typedForeground == null || typedGlow == null)) {
            tab = 2
            message = "颜色必须填写为 #RRGGBB，例如 #FFBDC1；本次未替换现有结果。"
            return
        }
        val manual = !resetToCover && base != null &&
            (typedForeground != base.foregroundHex || typedGlow != base.glowHex)
        val foreground = if (manual) typedForeground else null
        val glow = if (manual) typedGlow else null
        if (resetToCover && base != null) {
            foregroundDraft = base.foregroundHex
            glowDraft = base.glowHex
        } else if (manual) {
            foregroundDraft = typedForeground!!
            glowDraft = typedGlow!!
        }
        launchConversion(foreground, glow)
    }

    /**
     * Apply/export must include the reading fields the user just typed even when they did not
     * explicitly press "regenerate" first. Re-run the deterministic engine, then perform the action
     * only if the freshly produced document still has no blocking check.
     */
    fun withLatestEdits(onReady: (TtmlStudioResult) -> Unit) {
        if (busy || !coverReady) return
        val base = coverPalette
        val typedForeground = normalizeHex(foregroundDraft)
        val typedGlow = normalizeHex(glowDraft)
        if (typedForeground == null || typedGlow == null) {
            tab = 2
            message = "颜色必须填写为 #RRGGBB，例如 #FFBDC1；本次未替换现有结果。"
            return
        }
        val manual = base != null &&
            (typedForeground != base.foregroundHex || typedGlow != base.glowHex)
        launchConversion(
            foreground = if (manual) typedForeground else null,
            glow = if (manual) typedGlow else null,
            onDone = onReady,
        )
    }

    fun parseManualUtaTenUrl() {
        val url = manualUtaTenUrl.trim()
        if (busy || url.isBlank()) return
        busy = true
        message = null
        scope.launch {
            var lookup = withContext(Dispatchers.IO) {
                val configured = runCatching { GlobalContext.get().get<OkHttpClient>() }.getOrNull()
                if (configured != null) UtaTenFurigana.lookupUrl(url, configured) else UtaTenFurigana.lookupUrl(url)
            }
            if (!lookup.successful) {
                lookupUtaTenFromUrlWithWebView(context, url)?.let { lookup = it }
            }
            if (lookup.successful) {
                onlineLookup = lookup
                val baseline = withContext(Dispatchers.Default) {
                    TtmlStudioEngine.convert(TtmlStudioRequest(rawLyrics, title, artist, decodedCover, onlineReadings = lookup.entries))
                }
                val edits = currentOverrides()
                automaticReadings = baseline.readings.associate { it.id to it.reading.orEmpty() }
                readingDrafts = automaticReadings + edits
                busy = false
                recompute(false)
            } else {
                message = "手动网页解析失败：${lookup.error ?: "未找到假名"}"
                busy = false
            }
        }
    }

    val current = result
    val look = studioLook()
    val materialScheme = if (isDarkTheme) {
        darkColorScheme(
            primary = look.accent, onPrimary = look.onAccent,
            background = look.background, surface = look.surface, onSurface = look.text,
            onSurfaceVariant = look.muted,
        )
    } else {
        lightColorScheme(
            primary = look.accent, onPrimary = look.onAccent,
            background = look.background, surface = look.surface, onSurface = look.text,
            onSurfaceVariant = look.muted,
        )
    }
    val exportName = "${safeFileName(title.orEmpty().ifBlank { "lyrics" })}_TTML_Studio.ttml"
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/ttml+xml")) { uri ->
        val output = pendingExportTtml ?: result?.outputTtml
        pendingExportTtml = null
        if (uri != null && !output.isNullOrEmpty()) {
            scope.launch {
                busy = true
                exportMessage = null
                val written = withContext(Dispatchers.IO) {
                    runCatching {
                        writeTtmlToUri(context, uri, output)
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
        MaterialTheme(colorScheme = materialScheme) {
                Column(modifier = Modifier.fillMaxSize().background(look.background).statusBarsPadding().navigationBarsPadding().imePadding()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(start = 18.dp, end = 8.dp, top = 8.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("编辑 TTML", color = look.text, fontWeight = FontWeight.Bold, fontSize = 23.sp)
                            Text(listOfNotNull(title, artist).filter { it.isNotBlank() }.joinToString(" · ").ifEmpty { "歌词注音与配色" }, maxLines = 1, color = look.muted, fontSize = 13.sp)
                        }
                        PillButton(
                            text = "关闭",
                            onClick = onDismiss,
                            enabled = !busy,
                            style = PillButtonDefaults.style(PillButtonSize.Large),
                        )
                    }
                    if (busy) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    } else {
                        HorizontalDivider(color = look.divider)
                    }
                    if (current != null) {
                        Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            listOf("读音", "预览", "配色", "检查").forEachIndexed { index, label ->
                                PillButton(label, {
                                    if (index == 0) selectedLine = null
                                    tab = index
                                    if (index == 1 || index == 3) recompute(false)
                                }, Modifier.weight(1f), selected = tab == index, enabled = !busy,
                                    style = PillButtonDefaults.style(PillButtonSize.Large))
                            }
                        }
                        message?.let { InfoBanner(it, Blocking) }
                        exportMessage?.let { InfoBanner(it, Positive) }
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
                            val lists = listOf(rememberLazyListState(), rememberLazyListState(),
                                rememberLazyListState(), rememberLazyListState())
                            LaunchedEffect(selectedLine) { lists[0].scrollToItem(0) }
                            LazyColumn(
                                state = lists[tab],
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                if (tab == 0) {
                                    if (selectedLine == null) item("summary") {
                                        StudioSummary(
                                            current, onlineLookup, busy,
                                            manualUrl = manualUtaTenUrl,
                                            onManualUrlChange = { manualUtaTenUrl = it },
                                            onParseManualUrl = ::parseManualUtaTenUrl,
                                        ) { networkAttempt++ }
                                    }
                                    item("reading-title") {
                                        Column {
                                            HorizontalDivider(color = look.divider, modifier = Modifier.padding(vertical = 8.dp))
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Column(Modifier.weight(1f)) {
                                                    SectionTitle(selectedLine?.let { "$it · 读音校对" } ?: "读音校对")
                                                    Text(
                                                        if (selectedLine == null) "默认只显示待补字，改完可直接应用" else "修改后点预览返回原句",
                                                        color = MutedInk,
                                                        fontSize = 12.sp,
                                                    )
                                                }
                                                if (current.readings.isNotEmpty()) {
                                                    PillButton(
                                                        text = if (selectedLine != null) "返回全部" else if (showAllReadings) "收起读音" else "展开全部",
                                                        onClick = {
                                                            if (selectedLine != null) selectedLine = null
                                                            else showAllReadings = !showAllReadings
                                                        },
                                                        style = PillButtonDefaults.style(PillButtonSize.Large),
                                                    )
                                                }
                                            }
                                            val split = current.readings.filter { selectedLine == null || it.lineKey == selectedLine }.mapNotNull { it.displaySplit }.distinct()
                                            if (split.isNotEmpty()) Text("整词读音已保留，逐字位置为估算 · " + split.joinToString("、"),
                                                color = Caution, fontSize = 13.sp)
                                        }
                                    }
                                    val editable = current.readings.filter {
                                        if (selectedLine != null) it.lineKey == selectedLine else showAllReadings || !it.resolved
                                    }
                                    if (editable.isEmpty()) {
                                        item("reading-empty") {
                                            Text(
                                                when {
                                                    current.timePrecision == TtmlTimePrecision.LINE_LEVEL -> "只有逐行时间，无法绑定逐字注音"
                                                    current.readings.isEmpty() -> "没有可注音的逐字汉字"
                                                    else -> "没有待补字，可直接预览或应用"
                                                },
                                                color = MutedInk,
                                                fontSize = 13.sp,
                                            )
                                        }
                                    } else {
                                        items(editable, key = { "reading-${it.id}" }) { item ->
                                            Column {
                                                current.previewLines.firstOrNull { it.lineKey == item.lineKey }?.let { line ->
                                                    Text(line.original, color = look.text, fontSize = 14.sp, modifier = Modifier.padding(bottom = 4.dp))
                                                }
                                                ReadingEditorRow(item, readingDrafts[item.id].orEmpty()) { value ->
                                                    if (!busy) readingDrafts = readingDrafts + (item.id to value)
                                                }
                                            }
                                        }
                                    }
                                }
                                if (tab == 1) {
                                    item("preview-title") {
                                        SectionTitle("歌词预览 · 点歌词修改读音")
                                    }
                                    items(current.previewLines, key = { "preview-${it.lineKey}" }) { line ->
                                        val row = current.readings.filter { it.lineKey == line.lineKey }
                                        Column(Modifier.clickable(enabled = !busy && row.isNotEmpty()) {
                                            selectedLine = line.lineKey
                                            tab = 0
                                        }) {
                                            PreviewLine(line, current.palette)
                                            val missing = row.filterNot { it.resolved }
                                            if (missing.isNotEmpty()) Text(
                                                "待补 · " + missing.joinToString("、") { it.base },
                                                color = Caution, fontSize = 13.sp,
                                            )
                                        }
                                    }
                                }
                                if (tab == 2) {
                                    item("color-editor") {
                                        ColorEditor(current, foregroundDraft, glowDraft, onForeground = { foregroundDraft = it }, onGlow = { glowDraft = it })
                                    }
                                    item("reset") {
                                        PillButton("按封面重算", { recompute(true) }, enabled = !busy,
                                            style = PillButtonDefaults.style(PillButtonSize.Large))
                                    }
                                }
                                if (tab == 3) {
                                    item("report-title") {
                                        Column {
                                            HorizontalDivider(color = look.divider, modifier = Modifier.padding(vertical = 8.dp))
                                            SectionTitle("质量检查报告")
                                            Text(
                                                "${current.report.passes.size} 通过 · ${current.report.reviews.size} 人工校对/警告 · ${current.report.blockers.size} 阻止导出",
                                                color = if (current.report.blockers.isEmpty()) Positive else Blocking,
                                                fontSize = 13.sp,
                                            )
                                        }
                                    }
                                    items(current.report.checks, key = { "check-${it.code}" }) { CheckRow(it) }
                                }
                            }
                        }
                    }
                    if (current != null) {
                        Column(modifier = Modifier.fillMaxWidth().background(look.surface.copy(alpha = 0.72f)).padding(horizontal = 12.dp, vertical = 8.dp)) {
                            if (tab == 0 || tab == 2) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                PillButton("重新生成并检查", { recompute(false) }, Modifier.weight(1f), enabled = !busy, style = PillButtonDefaults.style(PillButtonSize.Large))
                            }
                            Spacer(Modifier.height(6.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                PillButton(
                                    text = "导出 .ttml",
                                    onClick = {
                                        withLatestEdits { converted ->
                                            if (converted.report.canExport) {
                                                pendingExportTtml = converted.outputTtml
                                                exportLauncher.launch(exportName)
                                            } else {
                                                message = "生成后仍有阻止导出的检查项，请查看报告修改后再导出。"
                                            }
                                        }
                                    },
                                    enabled = !busy,
                                    modifier = Modifier.weight(1f),
                                    style = PillButtonDefaults.style(PillButtonSize.Large),
                                )
                                PillButton(
                                    text = "应用到歌词草稿",
                                    onClick = {
                                        withLatestEdits { converted ->
                                            if (converted.report.canExport) {
                                                onApply(converted.outputTtml)
                                                onDismiss()
                                            } else {
                                                message = "生成后仍有阻止导出的检查项，请查看报告修改后再应用。"
                                            }
                                        }
                                    },
                                    enabled = !busy,
                                    modifier = Modifier.weight(1f),
                                    selected = true,
                                    style = PillButtonDefaults.style(PillButtonSize.Large),
                                )
                            }
                        }
                    }
                }
        }
    }
}

@Composable
private fun StudioSummary(
    result: TtmlStudioResult,
    lookup: UtaTenLookup?,
    busy: Boolean,
    manualUrl: String,
    onManualUrlChange: (String) -> Unit,
    onParseManualUrl: () -> Unit,
    onRetryOnline: () -> Unit,
) {
    val look = studioLook()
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
            color = look.text,
            fontSize = 14.sp,
        )
        Spacer(Modifier.height(5.dp))
        val written = result.previewLines.sumOf { line ->
            line.rubies.sumOf { ruby -> ruby.base.count { JapaneseScript.isHan(it) } }
        }
        result.report.checks.firstOrNull { it.code == "RUBY_UNTIMED" }?.let {
            Text(it.title + " · 详见检查", color = Caution, fontSize = 13.sp)
        }
        val pending = result.unresolvedCount
        if (result.readings.isNotEmpty()) {
            Text("已识别 ${result.readings.size - pending} / ${result.readings.size} 字   ·   待补 $pending 字",
                color = if (pending == 0) Positive else Caution, fontWeight = FontWeight.Bold, fontSize = 17.sp)
            Text("预览中已注音 $written 字（含原有注音）", color = look.text, fontSize = 13.sp)
        }
        Text(when {
            lookup?.successful == true -> "UtaTen · ${lookup.entries.size} 个去重词条，重复歌词共用"
            lookup?.error != null -> "未获取到在线读音，可重试或指定歌词页"
            else -> "正在获取联网注音…"
        }, color = look.text, fontSize = 13.sp)
        var details by remember { mutableStateOf(false) }
        PillButton(if (details) "收起来源" else "来源与重试", { details = !details },
            style = PillButtonDefaults.style(PillButtonSize.Large))
        if (details) {
            lookup?.error?.let { Text(it, color = Caution, fontSize = 12.sp) }
            if (lookup?.successful == true && !lookup.sourceUrl.isNullOrBlank()) {
                Spacer(Modifier.height(3.dp))
                Text("使用网页：${lookup.sourceUrl}", color = MutedInk, fontSize = 11.sp)
            }
            Spacer(Modifier.height(6.dp))
            PillButton(
                text = "重新联网获取假名",
                onClick = onRetryOnline,
                enabled = !busy,
                style = PillButtonDefaults.style(PillButtonSize.Large),
            )
            Spacer(Modifier.height(6.dp))
            Text("也可以在浏览器中搜索歌曲，把 UtaTen 歌词页链接粘贴到这里：", color = MutedInk, fontSize = 12.sp)
            OutlinedTextField(
                value = manualUrl,
                onValueChange = onManualUrlChange,
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("https://utaten.com/lyric/…", fontSize = 12.sp) },
            )
            Spacer(Modifier.height(5.dp))
            PillButton(
                text = "解析网页假名",
                onClick = onParseManualUrl,
                enabled = !busy && manualUrl.isNotBlank(),
                style = PillButtonDefaults.style(PillButtonSize.Large),
            )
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
        Text("切换到预览或直接应用时，配色会自动更新。", color = MutedInk, fontSize = 12.sp)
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
                Text("${item.lineKey}  ${item.base}", color = studioLook().text, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                Text(
                    when {
                        !item.resolved -> item.reason ?: "待人工确认"
                        item.manual -> "人工指定"
                        item.displaySplit != null -> "整词读音 · ${item.displaySplit}"
                        else -> "自动解析 · 可修改"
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
    Column(modifier = Modifier.fillMaxWidth().background(parseColorOr(palette.previewBackgroundHex, Color(0xFF242128)), RoundedCornerShape(12.dp)).padding(14.dp)) {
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
    Text(text, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = studioLook().text, modifier = Modifier.padding(bottom = 6.dp))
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
            .border(1.dp, studioLook().muted.copy(alpha = 0.5f), RoundedCornerShape(9.dp))
    )
}

private fun formatContrast(value: Double?): String =
    value?.let { String.format(java.util.Locale.ROOT, "%.2f:1", it) } ?: "未知"

private fun parseColorOr(hex: String, fallback: Color): Color = runCatching {
    Color(android.graphics.Color.parseColor(hex))
}.getOrDefault(fallback)

private fun safeFileName(input: String): String =
    input.replace(Regex("[\\\\/:*?\"<>|\\r\\n]"), "_").trim().trim('.').take(48).ifBlank { "lyrics" }
