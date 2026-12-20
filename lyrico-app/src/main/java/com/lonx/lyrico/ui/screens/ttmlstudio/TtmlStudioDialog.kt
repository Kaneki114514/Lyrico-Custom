package com.lonx.lyrico.ui.screens.ttmlstudio

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import com.lonx.lyrico.domain.ttmlstudio.TtmlPreviewLine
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
import androidx.compose.animation.animateContentSize
import androidx.compose.ui.platform.LocalUriHandler
import com.lonx.lyrico.domain.ttmlstudio.StudioDraft
import com.lonx.lyrico.domain.ttmlstudio.TtmlDomEditor
import com.lonx.lyrico.domain.ttmlstudio.CoverImage
import com.lonx.lyrico.domain.ttmlstudio.JapaneseScript
import com.lonx.lyrico.domain.ttmlstudio.JapaneseRubyPerKanjiResolver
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
import kotlinx.coroutines.async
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
    initialLineKey: String? = null,
    tracks: com.lonx.lyrico.domain.ttmlstudio.StudioTracks? = null,
    lookupOverride: (suspend (List<String>) -> UtaTenLookup)? = null,
    onApply: (String) -> Unit,
) {
    if (rawLyrics.isBlank() || (!rawLyrics.trimStart().removePrefix("\uFEFF").trimStart().startsWith("<") &&
        !rawLyrics.contains('['))) {
        var text by remember(rawLyrics) { mutableStateOf(rawLyrics) }
        androidx.compose.material3.AlertDialog(onDismissRequest = onDismiss,
            title = { Text("手动编辑歌词") }, text = {
                OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), minLines = 6,
                    label = { Text("输入歌词或粘贴 LRC / TTML") })
            }, confirmButton = {
                androidx.compose.material3.TextButton(onClick = { onApply(text) }, enabled = text.isNotBlank()) { Text("应用到草稿") }
            }, dismissButton = {
                androidx.compose.material3.TextButton(onClick = onDismiss) { Text("取消") }
            })
        return
    }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var decodedCover by remember { mutableStateOf<CoverImage?>(null) }
    var coverRequested by remember { mutableStateOf(false) }
    var searchTitle by remember(title) { mutableStateOf(title.orEmpty()) }
    var searchArtist by remember(artist) { mutableStateOf(artist.orEmpty()) }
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
    var tab by remember { mutableStateOf(1) }
    var advanced by remember { mutableStateOf(false) }
    var oneTap by remember { mutableStateOf(false) }
    var networkAttempt by remember(rawLyrics, title, artist) { mutableStateOf(0) }

    val uriHandler = LocalUriHandler.current
    var offline by remember { mutableStateOf(false) }
    var working by remember(rawLyrics) { mutableStateOf(rawLyrics) }
    var historyField by remember { mutableStateOf<String?>(null) }
    val undo = remember { androidx.compose.runtime.mutableStateListOf<Pair<String, Map<String, String>>>() }
    val redo = remember { androidx.compose.runtime.mutableStateListOf<Pair<String, Map<String, String>>>() }
    var draftOriginal by remember { mutableStateOf("") }
    var draftTranslation by remember { mutableStateOf("") }
    val sourceKey = remember(rawLyrics, title, artist, coverBytes) { Any() }
    LaunchedEffect(sourceKey, networkAttempt) {
        busy = true
        message = null
        if (networkAttempt == 0) {
            val baseline = withContext(Dispatchers.Default) {
                TtmlStudioEngine.convert(TtmlStudioRequest(working, title, artist, applyColors = false))
            }
            onlineLookup = null
            decodedCover = null
            coverRequested = false
            selectedLine = null
            undo.clear()
            redo.clear()
            coverReady = true
            result = baseline
            readingDrafts = baseline.readings.associate { it.id to it.reading.orEmpty() }
            automaticReadings = readingDrafts
            coverPalette = baseline.palette
            foregroundDraft = baseline.palette.foregroundHex
            glowDraft = baseline.palette.glowHex
            busy = false
            return@LaunchedEffect
        }
        val auto = oneTap
        oneTap = false
        val manualColors = coverRequested && coverPalette?.let {
            it.foregroundHex != foregroundDraft || it.glowHex != glowDraft
        } == true
        val cachedCover = decodedCover
        val artwork = async(Dispatchers.Default) {
            cachedCover ?: if (auto) runCatching { decodeCoverForTtmlStudio(coverBytes) }.getOrNull() else null
        }
        val allLines = result?.previewLines.orEmpty().map { it.original }
        val lines = allLines.filterIndexed { i, text -> !TtmlDomEditor.isNonSungLine(text, title, artist, i) }
        val needKana = TtmlDomEditor.hasJapaneseVocals(allLines, title, artist) && lines.any(JapaneseScript::hasRubyBase)
        val fresh = if (!needKana) UtaTenLookup() else if (auto && onlineLookup?.successful == true &&
            searchTitle == title.orEmpty() && searchArtist == artist.orEmpty())
            requireNotNull(onlineLookup) else if (lookupOverride != null) lookupOverride(lines) else try {
            var lookup = withContext(Dispatchers.IO) {
                // Reuse Lyrico's configured proxy/network client when the real app is running.
                // Unit/preview compositions without Koin simply use the standalone HTTPS client.
                val configuredClient = runCatching { GlobalContext.get().get<OkHttpClient>() }.getOrNull()
                if (configuredClient != null) {
                    UtaTenFurigana.lookup(searchTitle, searchArtist, configuredClient, lines, allLines)
                } else {
                    UtaTenFurigana.lookup(searchTitle, searchArtist, lines = lines, metadataLines = allLines)
                }
            }
            if (!lookup.successful && searchTitle.isNotBlank() && searchArtist.isNotBlank()) {
                val browserLookup = lookupUtaTenWithWebView(context, searchTitle, searchArtist, lines, allLines)
                lookup = browserLookup ?: lookup.copy(error = (lookup.error ?: "联网获取失败") + "；WebView 回退也未取得")
            }
            if (!lookup.successful && lines.isNotEmpty()) {
                val fallback = withContext(Dispatchers.IO) {
                    val client = runCatching { GlobalContext.get().get<OkHttpClient>() }.getOrNull() ?: OkHttpClient()
                    com.lonx.lyrico.domain.ttmlstudio.ReadingSources.alternate(searchTitle, searchArtist, client, lines)
                }
                if (fallback != null) lookup = fallback
            }
            lookup
        } catch (cancel: kotlinx.coroutines.CancellationException) {
            throw cancel
        } catch (_: Exception) {
            UtaTenLookup(error = "读音搜索失败，可稍后重试")
        }
        val cover = artwork.await()
        decodedCover = cover
        if (cover != null) coverRequested = true
        val lookup = if (fresh.successful) fresh else onlineLookup?.takeIf { it.successful } ?: fresh
        if (needKana && !fresh.successful) message = if (lookup.successful) "刷新失败，已保留上次读音" else "未取得可靠读音，已保留原注和手动修改"
        if (auto && !coverRequested) message = listOfNotNull(message, "没有可用封面，保留原配色").joinToString(" · ")
        val retained = readingDrafts.filter { (id, value) ->
            value.isNotBlank() && value != automaticReadings[id]
        }
        val converted = withContext(Dispatchers.Default) {
            TtmlStudioEngine.convert(
                TtmlStudioRequest(
                    rawLyrics = working,
                    title = title,
                    artist = artist,
                    cover = cover,
                    applyColors = coverRequested,
                    onlineReadings = lookup.entries,
                    bestEffortReadings = false,
                    offlineReadingsEnabled = offline,
                )
            )
        }
        result = converted
        coverPalette = converted.palette
        if (!manualColors) {
            foregroundDraft = converted.palette.foregroundHex
            glowDraft = converted.palette.glowHex
        }
        automaticReadings = converted.readings.associate { it.id to it.reading.orEmpty() }
        readingDrafts = automaticReadings + retained
        val changedColors = foregroundDraft != converted.palette.foregroundHex || glowDraft != converted.palette.glowHex
        if (retained.isNotEmpty() || changedColors) {
            result = withContext(Dispatchers.Default) {
                TtmlStudioEngine.convert(TtmlStudioRequest(working, title, artist, cover,
                    applyColors = coverRequested,
                    offlineReadingsEnabled = offline, readingOverrides = retained, onlineReadings = lookup.entries,
                    manualForegroundHex = if (changedColors) normalizeHex(foregroundDraft) else null,
                    manualGlowHex = if (changedColors) normalizeHex(glowDraft) else null,
                ))
            }
        }
        onlineLookup = lookup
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
            selectedLine = null
            showAllReadings = true
            return
        }
        busy = true
        message = null
        scope.launch {
            val converted = withContext(Dispatchers.Default) {
                TtmlStudioEngine.convert(
                    TtmlStudioRequest(
                        rawLyrics = working,
                        title = title,
                        artist = artist,
                        cover = decodedCover,
                        applyColors = coverRequested,
                        readingOverrides = overrides,
                        manualForegroundHex = foreground,
                        manualGlowHex = glow,
                        onlineReadings = onlineLookup?.entries.orEmpty(),
                        bestEffortReadings = false,
                        offlineReadingsEnabled = offline,
                    )
                )
            }
            historyField = null
            result = converted
            automaticReadings = converted.readings.filterNot { it.manual }.associate { it.id to it.reading.orEmpty() }
            readingDrafts = converted.readings.associate { item ->
                item.id to (if (item.manual) submittedDrafts[item.id].orEmpty().trim() else item.reading.orEmpty())
            }
            if (onDone != null && converted.report.canExport && tracks != null) {
                val output = withContext(Dispatchers.Default) {
                    runCatching { tracks.output(converted.outputTtml) }
                }
                busy = false
                output.onSuccess { onDone(converted.copy(outputTtml = it)) }
                    .onFailure { message = "无法应用歌词设置，已保留草稿" }
            } else { busy = false; onDone?.invoke(converted) }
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
    fun restoreDraft(snapshot: Pair<String, Map<String, String>>) {
        historyField = null
        working = snapshot.first
        automaticReadings = emptyMap()
        readingDrafts = snapshot.second
        selectedLine = null
        recompute(false)
    }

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
                if (configured != null) UtaTenFurigana.lookupUrl(url, configured, title.orEmpty(), artist.orEmpty()) else UtaTenFurigana.lookupUrl(url, title = title.orEmpty(), artist = artist.orEmpty())
            }
            if (!lookup.successful) {
                lookupUtaTenFromUrlWithWebView(context, url, title.orEmpty(), artist.orEmpty())?.let { lookup = it }
            }
            lookup = UtaTenFurigana.verify(lookup, result?.previewLines.orEmpty().map { it.original }.filterIndexed { i, text -> !TtmlDomEditor.isNonSungLine(text, title, artist, i) })
            if (lookup.successful) {
                onlineLookup = lookup
                val baseline = withContext(Dispatchers.Default) {
                    TtmlStudioEngine.convert(TtmlStudioRequest(working, title, artist, decodedCover, onlineReadings = lookup.entries, applyColors = coverRequested))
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
    val linesByKey = remember(current) { current?.previewLines.orEmpty().associateBy { it.lineKey } }
    val active = selectedLine?.let { linesByKey[it] }
    val dirty = active != null && (draftOriginal != active.original || draftTranslation != active.translation.orEmpty())
    val japanese = remember(current, title, artist) {
        TtmlDomEditor.hasJapaneseVocals(current?.previewLines.orEmpty().map { it.original }, title, artist)
    }
    LaunchedEffect(japanese, tab) { if (!japanese && tab == 0) tab = 1 }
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

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        MaterialTheme(colorScheme = materialScheme) {
            val paper by androidx.compose.animation.animateColorAsState(
                androidx.compose.ui.graphics.lerp(Color(0xFF191C22), parseColorOr(
                    current?.palette?.dominantHex ?: "", look.accent), 0.18f),
                label = "coverBackground"
            )
            val lyrics = tab == 1
            val ink = if (lyrics) Color.White else look.text
            val secondary = if (lyrics) Color(0xFFB5C0CC) else look.muted
            val warning = if (lyrics) Color(0xFFFFD08C) else Caution
            val lists = listOf(rememberLazyListState(), rememberLazyListState(), rememberLazyListState(), rememberLazyListState())
            var focusPending by remember(initialLineKey) { mutableStateOf(initialLineKey) }
            LaunchedEffect(current, focusPending) {
                val key = focusPending ?: return@LaunchedEffect
                val rows = current?.previewLines ?: return@LaunchedEffect
                val index = rows.indexOfFirst { it.lineKey == key }
                if (index >= 0) {
                    tab = 1
                    selectedLine = key
                    draftOriginal = rows[index].original
                    draftTranslation = rows[index].translation.orEmpty()
                    lists[1].scrollToItem(index + 1)
                }
                focusPending = null
            }
            Column(Modifier.fillMaxSize().background(if (lyrics) paper else look.background)
                .statusBarsPadding().navigationBarsPadding().imePadding()) {
                Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(title?.takeIf { it.isNotBlank() } ?: "歌词编辑", color = ink,
                            fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(artist?.takeIf { it.isNotBlank() } ?: "TTML Studio", color = secondary,
                            fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    PillButton("关闭", onDismiss, style = PillButtonDefaults.style(PillButtonSize.Large))
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (current == null) {
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Text(message ?: "正在读取歌词…", color = ink)
                    }
                } else {
                    val byLine = remember(current) { current.readings.groupBy { it.lineKey } }
                    val review = remember(current) { current.readings.count { it.review && it.resolved } }
                    val pendingGroups = remember(current, showAllReadings) {
                        current.readings.filter { showAllReadings || it.review || !it.resolved }
                            .sortedBy { if (!it.resolved) 0 else if (it.review) 1 else 2 }
                            .groupBy { it.lineKey }
                    }
                    val missing = current.unresolvedCount
                    val status = when {
                        busy -> if (onlineLookup == null) "正在比对歌词来源…" else "正在更新预览…"
                        !current.report.canExport -> "导出前请查看检查结果"
                        !japanese -> "无需假名 · " + if (coverRequested) "已配色" else "保留原色"
                        current.readings.isEmpty() -> if (current.timePrecision == TtmlTimePrecision.LINE_LEVEL) "仅有逐行时间" else "无可编辑汉字"
                        else -> "已填 ${current.readings.size - missing} / ${current.readings.size} 项    待补 $missing    复核 $review"
                    }
                    if (lyrics) Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)
                        .clip(RoundedCornerShape(18.dp)).background(look.accent)
                        .clickable(enabled = !busy && !dirty) {
                            selectedLine = null
                            oneTap = true
                            networkAttempt++
                        }.heightIn(min = 46.dp), contentAlignment = Alignment.Center) {
                        Text(if (busy) "正在处理…" else "一键编辑 TTML", color = look.onAccent, fontWeight = FontWeight.Bold)
                    }
                    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp)
                        .clip(RoundedCornerShape(18.dp)).background(ink.copy(alpha = 0.075f)).padding(4.dp)) {
                        listOf(1 to "预览", 0 to "假名", 2 to "配色", 3 to "结果").filter { japanese || it.first != 0 }.forEach { (index, label) ->
                            Box(Modifier.weight(1f).clip(RoundedCornerShape(15.dp))
                                .background(androidx.compose.animation.animateColorAsState(if (tab == index) look.accent else Color.Transparent, label = "studio-tab").value)
                                .clickable(enabled = !busy && !dirty) {
                                    selectedLine = null
                                    tab = index
                                }.heightIn(min = 44.dp), contentAlignment = Alignment.Center) {
                                Text(label, color = if (tab == index) look.onAccent else ink,
                                    fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth().clickable(enabled = !busy && !dirty) { tab = 3 }
                        .padding(horizontal = 18.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(status, Modifier.weight(1f), color = if (missing + review > 0) warning else secondary, fontSize = 13.sp)
                        Text(onlineLookup?.takeIf { it.successful }?.matchedPercent?.let { "来源 $it% ›" } ?: "结果 ›", color = secondary, fontSize = 13.sp)
                    }
                    message?.let { InfoBanner(it, if (lyrics) warning else Blocking) }
                    exportMessage?.let { InfoBanner(it, if (lyrics) ink else Positive) }
                    val edit: (TtmlReadingCandidate, String) -> Unit = { item, value ->
                        if (!busy && readingDrafts[item.id] != value) {
                            if (historyField != item.id) {
                                if (undo.size >= 12) undo.removeAt(0)
                                undo.add(working to currentOverrides())
                                historyField = item.id
                            }
                            redo.clear()
                            readingDrafts = readingDrafts + (item.id to value)
                        }
                    }
                    if (lyrics && japanese && missing + review > 0) {
                        val pendingLines = remember(current) {
                            current.readings.filter { !it.resolved || it.review }
                                .sortedBy { it.resolved }.map { it.lineKey }.distinct()
                        }
                        PillButton(if (selectedLine == null) "定位待校对歌词" else "下一处待校对", {
                            val next = (pendingLines.indexOf(selectedLine.orEmpty()) + 1) % pendingLines.size
                            val index = current.previewLines.indexOfFirst { it.lineKey == pendingLines[next] }
                            if (index >= 0) {
                                val line = current.previewLines[index]
                                draftOriginal = line.original
                                draftTranslation = line.translation.orEmpty()
                                selectedLine = line.lineKey
                                val offset = if (undo.isNotEmpty() || redo.isNotEmpty()) 2 else 1
                                scope.launch { lists[1].animateScrollToItem(index + offset) }
                            }
                        }, enabled = !busy && !dirty && pendingLines.isNotEmpty())
                    }
                    LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = lists[tab],
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(if (lyrics) 2.dp else 10.dp)) {
                        if (lyrics) {
                            item("tip") {
                                Text("点按编辑原文、翻译和注音 · 橙色待核对", color = secondary, fontSize = 12.sp,
                                    modifier = Modifier.padding(start = 6.dp, bottom = 10.dp))
                            }
                            if (undo.isNotEmpty() || redo.isNotEmpty()) item("history") {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    PillButton("撤销", {
                                        redo.add(working to currentOverrides())
                                        restoreDraft(undo.removeAt(undo.lastIndex))
                                    }, enabled = !busy && !dirty && undo.isNotEmpty())
                                    PillButton("重做", {
                                        undo.add(working to currentOverrides())
                                        restoreDraft(redo.removeAt(redo.lastIndex))
                                    }, enabled = !busy && !dirty && redo.isNotEmpty())
                                }
                            }
                            items(current.previewLines, key = { "line-${it.lineKey}" }) { line ->
                                val row = byLine[line.lineKey].orEmpty()
                                val open = selectedLine == line.lineKey
                                Column(Modifier.fillMaxWidth().animateContentSize().clip(RoundedCornerShape(14.dp))
                                    .background(if (open) look.surface else Color.Transparent)) {
                                    Box(Modifier.fillMaxWidth().clickable(enabled = !busy && !dirty) {
                                        draftOriginal = line.original
                                        draftTranslation = line.translation.orEmpty()
                                        selectedLine = if (open) null else line.lineKey
                                    }.background(if (open) Color(0xFF292D36) else Color.Transparent)) {
                                        RubyLine(line, row, readingDrafts, current.palette.copy(foregroundHex = normalizeHex(foregroundDraft) ?: current.palette.foregroundHex, glowHex = normalizeHex(glowDraft) ?: current.palette.glowHex))
                                    }
                                    if (open) {
                                        OutlinedTextField(draftOriginal, { draftOriginal = it }, Modifier.fillMaxWidth(),
                                            label = { Text("歌词原文") }, enabled = !busy, singleLine = true)
                                        OutlinedTextField(draftTranslation, { draftTranslation = it }, Modifier.fillMaxWidth(),
                                            label = { Text("翻译") }, enabled = !busy)
                                        if (dirty) PillButton("放弃本句文字更改", {
                                            draftOriginal = line.original
                                            draftTranslation = line.translation.orEmpty()
                                        }, enabled = !busy)
                                        if (draftOriginal == line.original) WordEditor(row, readingDrafts, !busy) { updates ->
                                            if (undo.size >= 12) undo.removeAt(0)
                                            undo.add(working to currentOverrides())
                                            redo.clear()
                                            readingDrafts = readingDrafts.filterKeys { k -> updates.keys.none { it.endsWith(":word") && k.startsWith(it.removeSuffix("word") + "k") } } + updates
                                            recompute(false)
                                        }
                                        if (draftOriginal == line.original) row.sortedBy { it.resolved }.forEach { item ->
                                            ReadingEditorRow(item, readingDrafts[item.id].orEmpty()) { edit(item, it) }
                                        }
                                        PillButton(if (dirty) "保存本句并更新注音" else "完成校对", {
                                            if (!dirty) {
                                                selectedLine = null
                                                recompute(false)
                                            } else {
                                                busy = true
                                                val edits = currentOverrides()
                                                scope.launch {
                                                    val saved = withContext(Dispatchers.Default) {
                                                        runCatching {
                                                            val base = TtmlStudioEngine.convert(TtmlStudioRequest(working, title, artist, applyColors = false))
                                                            require(base.report.canExport) { "原文件检查未通过" }
                                                            StudioDraft.edit(base.outputTtml, line, draftOriginal, draftTranslation)
                                                        }
                                                    }
                                                    busy = false
                                                    saved.onSuccess { xml ->
                                                        if (undo.size >= 12) undo.removeAt(0)
                                                        undo.add(working to edits)
                                                        redo.clear()
                                                        restoreDraft(xml to if (line.original == draftOriginal) edits
                                                            else edits.filterKeys { !it.startsWith(line.lineKey + ":") })
                                                    }.onFailure { message = it.message ?: "无法保存本句" }
                                                }
                                            }
                                        },
                                            Modifier.fillMaxWidth(), enabled = !busy, selected = true,
                                            style = PillButtonDefaults.style(PillButtonSize.Large))
                                    }
                                }
                            }
                        } else if (tab == 0) {
                            item("lookup") {
                                StudioCard {
                                    OutlinedTextField(value = searchTitle, onValueChange = { searchTitle = it }, label = { Text("搜索歌名") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                                    OutlinedTextField(value = searchArtist, onValueChange = { searchArtist = it }, label = { Text("搜索歌手") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                                    Text("优先 UtaTen，未匹配再查歌ロイド和 marumaru", color = look.muted, fontSize = 12.sp)
                                    PillButton("自动搜索假名", { networkAttempt++ }, enabled = !busy,
                                        style = PillButtonDefaults.style(PillButtonSize.Large))
                                    PillButton(if (offline) "关闭离线补全" else "用离线词典 IPADIC 补全空缺", {
                                        offline = !offline
                                        recompute(false)
                                    }, enabled = !busy)
                                    OutlinedTextField(value = manualUtaTenUrl, onValueChange = { manualUtaTenUrl = it },
                                        label = { Text("UtaTen / 歌ロイド / marumaru 歌词链接") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                                    PillButton("核对并使用此页", ::parseManualUtaTenUrl, enabled = !busy && manualUtaTenUrl.isNotBlank())
                                    val link = onlineLookup?.sourceUrl ?: onlineLookup?.attemptedUrl
                                    if (link != null) PillButton(if (onlineLookup?.successful == true) "在浏览器核对来源原页" else "查看未匹配的候选网页", {
                                        runCatching { uriHandler.openUri(link) }.onFailure { message = "没有可用的浏览器" }
                                    })
                                    Text(onlineLookup?.error ?: link ?: if (offline) "离线结果需复核" else "尚未搜索", color = look.text)
                                }
                            }
                            item("filter") {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Text(if (showAllReadings) "全部注音" else "待补与复核", Modifier.weight(1f), color = look.text,
                                        fontSize = 18.sp, fontWeight = FontWeight.Bold)
                                    PillButton(if (showAllReadings) "只看问题" else "展开全部", {
                                        showAllReadings = !showAllReadings
                                    }, style = PillButtonDefaults.style(PillButtonSize.Large))
                                }
                            }
                            if (pendingGroups.isEmpty()) item("nothing") {
                                Text("没有待处理的读音。可点展开全部检查原句。", color = look.text)
                            }
                            pendingGroups.forEach { (key, group) ->
                                item("context-$key") {
                                    Text(linesByKey[key]?.original.orEmpty(),
                                        color = look.text, fontSize = 17.sp, fontWeight = FontWeight.Medium)
                                }
                                items(group, key = { "editor-${it.id}" }) { item ->
                                    ReadingEditorRow(item, readingDrafts[item.id].orEmpty()) { edit(item, it) }
                                }
                            }
                        } else if (tab == 2) {
                            item("palette") {
                                ColorEditor(current, foregroundDraft, glowDraft, { foregroundDraft = it; coverRequested = true }, { glowDraft = it; coverRequested = true })
                            }
                            item("sample") {
                                val sample = current.previewLines.firstOrNull { byLine[it.lineKey]?.isNotEmpty() == true }
                                if (sample != null) Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(paper)) {
                                    RubyLine(sample, byLine[sample.lineKey].orEmpty(), readingDrafts,
                                        current.palette.copy(foregroundHex = foregroundDraft, glowHex = glowDraft))
                                }
                            }
                            item("reset") { PillButton("提取封面配色", {
                                coverRequested = true
                                scope.launch {
                                    busy = true
                                    decodedCover = withContext(Dispatchers.Default) { decodeCoverForTtmlStudio(coverBytes) }
                                    val palette = withContext(Dispatchers.Default) { TtmlStudioEngine.convert(TtmlStudioRequest(working, title, artist, decodedCover)).palette }
                                    coverPalette = palette
                                    foregroundDraft = palette.foregroundHex
                                    glowDraft = palette.glowHex
                                    busy = false
                                    recompute(true)
                                }
                            }, enabled = !busy,
                                style = PillButtonDefaults.style(PillButtonSize.Large)) }
                        } else {
                            item("summary") {
                                StudioCard {
                                    SectionTitle(if (current.report.canExport) "可以应用或导出" else "请先处理以下问题")
                                    Text(if (coverRequested) "已应用配色" else "保留原配色", color = look.text)
                                    if (japanese && current.report.reviews.any { it.code == "RUBY_NEEDS_WORD_TIMING" || it.code == "RUBY_UNTIMED" }) Text("部分歌词缺少逐字时间，已保留原文", color = look.text)
                                    if (japanese && missing + review > 0) {
                                        PillButton("校对读音 · 待补 $missing，复核 $review", { tab = 0 }, enabled = !busy)
                                    } else if (!japanese) Text("无需假名", color = look.text) else if (current.readings.isNotEmpty()) Text("无需校对", color = look.text)
                                    PillButton(if (advanced) "收起详情" else "查看来源与技术详情", { advanced = !advanced })
                                }
                            }
                            if (advanced && japanese) item("source") {
                                StudioCard {
                                    SectionTitle("读音来源")
                                    Text(onlineLookup?.sourceUrl ?: onlineLookup?.error ?: "尚无网页来源", color = look.text, fontSize = 14.sp)
                                    Text("匹配度衡量原文重合程度，不代表读音正确率。原有注音、音译差异和估算分字会在校对页标出。",
                                        color = MutedInk, fontSize = 13.sp)
                                    PillButton("重新匹配歌曲", { networkAttempt++ }, enabled = !busy,
                                        style = PillButtonDefaults.style(PillButtonSize.Large))
                                    OutlinedTextField(value = manualUtaTenUrl, onValueChange = { manualUtaTenUrl = it },
                                        label = { Text("UtaTen / 歌ロイド / marumaru 歌词链接") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                                    PillButton("核对并使用此页", ::parseManualUtaTenUrl, enabled = !busy && manualUtaTenUrl.isNotBlank(),
                                        style = PillButtonDefaults.style(PillButtonSize.Large))
                                }
                            }
                            if (advanced) item("report") { SectionTitle("导出检查 · ${current.report.blockers.size} 项阻止导出") }
                            items(if (advanced) current.report.checks else current.report.blockers, key = { "check-${it.code}" }) { CheckRow(it) }
                        }
                    }
                    Column(Modifier.fillMaxWidth().padding(12.dp)) {
                        if (tab == 0 || tab == 2) PillButton("重新生成并检查", { recompute(false) },
                            Modifier.fillMaxWidth().padding(bottom = 6.dp), enabled = !busy,
                            style = PillButtonDefaults.style(PillButtonSize.Large))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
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
                                    enabled = !busy && !dirty,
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
                                    enabled = !busy && !dirty,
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
        Text("切换到歌词或应用时，配色会自动更新。", color = MutedInk, fontSize = 12.sp)
    }
}

@Composable
private fun WordEditor(row: List<TtmlReadingCandidate>, drafts: Map<String, String>, enabled: Boolean,
    apply: (Map<String, String>) -> Unit) {
    val runs = remember(row) {
        val groups = mutableListOf<MutableList<TtmlReadingCandidate>>()
        for (c in row) {
            val prev = groups.lastOrNull()?.lastOrNull()
            if (prev == null || prev.position + prev.base.length != c.position) groups.add(mutableListOf())
            groups.last().add(c)
        }
        groups.filter { it.size > 1 && it.all { c -> c.base.length == 1 } }
    }
    for (group in runs) {
        val word = group.joinToString("") { it.base }
        var input by remember(group, drafts) { mutableStateOf(group.joinToString("") { drafts[it.id].orEmpty() }) }
        val pieces = JapaneseRubyPerKanjiResolver.partitionForDisplay(word, input.trim())
        OutlinedTextField(input, { input = it }, label = { Text("整词读音 · $word") }, singleLine = true,
            enabled = enabled, modifier = Modifier.fillMaxWidth())
        val single = group.map { it.sourceLeafId }.distinct().size == 1 && group.first().id.endsWith(":k0") &&
            group.all { it.coversWholeLeaf }
        PillButton("应用整词读音", {
            if (single) apply(mapOf(group.first().sourceLeafId + ":word" to input.trim()))
            else if (pieces != null) apply(group.mapIndexed { i, c -> c.id to pieces[i] }.toMap())
        }, enabled = enabled && (pieces != null || single && JapaneseScript.isReading(input.trim())))
        if (!single && pieces != null) Text("逐字时间对应 " + pieces.joinToString(" · "), color = Color.White)
        else if (!single && input.isNotEmpty()) Text("读音不足以分配到各时间段，请逐字校对", color = Color.White)
    }
}

@Composable
private fun ReadingEditorRow(item: TtmlReadingCandidate, value: String, onChange: (String) -> Unit) {
    val statusColor = if (item.resolved && !item.review) Positive else Caution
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
                        item.displaySplit != null -> "${item.evidence} · ${item.displaySplit} · 分界估算"
                        else -> item.evidence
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

private data class Glyph(val base: String, val note: String?, val review: Boolean)

private fun glyphs(text: String, row: List<TtmlReadingCandidate>, drafts: Map<String, String>): List<Glyph> {
    val indexed = row.associateBy { it.position }
    val out = mutableListOf<Glyph>()
    var i = 0
    while (i < text.length) {
        val first = indexed[i]
        if (first == null) {
            val start = i
            i += Character.charCount(text.codePointAt(i))
            if (text[start].isLetterOrDigit() && text[start].code < 128) {
                while (i < text.length && i !in indexed && text[i].code < 128 && text[i].isLetterOrDigit()) i++
            }
            out += Glyph(text.substring(start, i), null, false)
            continue
        }
        var end = (i + first.base.length).coerceAtMost(text.length)
        if (first.wordStart == i && first.word != null) {
            while (end < text.length && indexed[end]?.wordStart == i) end++
        }
        val members = (i until end).mapNotNull { indexed[it] }
        val note = members.joinToString("") {
            drafts[it.id]?.trim()?.takeIf(String::isNotEmpty) ?: it.reading ?: "?"
        }
        out += Glyph(text.substring(i, end), note, members.any { it.review || !it.resolved })
        i = end
    }
    return out
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RubyLine(line: TtmlPreviewLine, row: List<TtmlReadingCandidate>, drafts: Map<String, String>, palette: LyricColorPalette) {
    if (line.runs.isNotEmpty() && row.all { it.resolved && drafts.getOrDefault(it.id, it.reading.orEmpty()) == it.reading }) {
        com.lonx.lyrico.ui.screens.edit.StyledDraftLine(line, Color.White, true)
        return
    }
    val ink = parseColorOr(palette.foregroundHex, Color.White)
    val glow = parseColorOr(palette.glowHex, Color.White)
    val amber = Color(0xFFFFC77A)
    Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp)) {
        if (row.isEmpty()) {
            Text(line.original, color = ink, fontSize = 17.sp, lineHeight = 23.sp, fontWeight = FontWeight.Medium)
        } else FlowRow(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val notes = row.map { drafts[it.id] }
            val units = remember(line, row, notes) { glyphs(line.original, row, drafts) }
            for (unit in units) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(unit.note ?: " ", color = if (unit.review) amber else glow,
                        fontSize = 12.sp, lineHeight = 16.sp, maxLines = 1)
                    Text(unit.base, color = ink, fontSize = 17.sp, lineHeight = 23.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
        line.translation?.takeIf(com.lonx.lyrico.domain.ttmlstudio.LyricFusion::isTranslation)?.let {
            Text(it, color = Color(0xFFB9C1CD), fontSize = 14.sp, modifier = Modifier.padding(top = 5.dp))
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
