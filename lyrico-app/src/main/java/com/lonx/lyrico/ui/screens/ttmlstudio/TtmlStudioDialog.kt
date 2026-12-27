package com.lonx.lyrico.ui.screens.ttmlstudio

import com.lonx.lyrico.ui.components.StudioColors
import com.lonx.lyrico.ui.components.fab.ExpandableFabMenu
import com.lonx.lyrico.ui.components.fab.FabMenuItem
import com.lonx.lyrico.ui.components.dialog.YesNoDialog
import com.lonx.lyrico.domain.ttmlstudio.UtaTenFurigana
import com.lonx.lyrico.domain.ttmlstudio.ReadingGroups
import com.lonx.lyrico.domain.ttmlstudio.StudioWork
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.lonx.lyrico.ui.components.StudioAction
import com.lonx.lyrico.ui.components.icons.LucideIcons
import com.lonx.lyrico.ui.components.sheet.ActionBottomSheet
import com.lonx.lyrico.ui.components.effect.LocalMiuixBackdrop
import com.lonx.lyrico.ui.screens.edit.DraftGlyph as Glyph
import com.lonx.lyrico.ui.screens.edit.StyledDraftLine
import com.lonx.lyrico.ui.screens.edit.lyricEdge
import com.lonx.lyrico.ui.screens.edit.lyricViewport
import com.lonx.lyrico.ui.screens.edit.readableInk
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.animation.animateContentSize
import androidx.compose.ui.platform.LocalUriHandler
import com.lonx.lyrico.domain.ttmlstudio.TtmlDomEditor
import com.lonx.lyrico.domain.ttmlstudio.CoverImage
import com.lonx.lyrico.domain.ttmlstudio.JapaneseScript
import com.lonx.lyrico.domain.ttmlstudio.JapaneseRubyPerKanjiResolver
import com.lonx.lyrico.domain.ttmlstudio.LyricColorPalette
import com.lonx.lyrico.domain.ttmlstudio.TtmlColorSource
import com.lonx.lyrico.domain.ttmlstudio.TtmlQaStatus
import com.lonx.lyrico.domain.ttmlstudio.TtmlQualityCheck
import com.lonx.lyrico.domain.ttmlstudio.TtmlReadingCandidate
import com.lonx.lyrico.domain.ttmlstudio.TtmlStudioRequest
import com.lonx.lyrico.domain.ttmlstudio.TtmlStudioResult
import com.lonx.lyrico.domain.ttmlstudio.TtmlTimePrecision
import com.lonx.lyrico.domain.ttmlstudio.UtaTenLookup
import com.lonx.lyrico.domain.ttmlstudio.normalizeHex
import com.lonx.lyrico.ui.components.button.PillButton
import com.lonx.lyrico.ui.components.input.QueryField
import com.lonx.lyrico.ui.components.StudioTabs
import androidx.compose.ui.text.input.ImeAction
import com.lonx.lyrico.ui.theme.LocalUiEngine
import kotlinx.coroutines.Job
import com.moriafly.salt.ui.SaltTheme
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.async
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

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
    val paper = StudioColors.background
    val ink = StudioColors.ink
    val dark = paper.luminance() < .3f
    val muted = lerp(ink, paper, .34f)
    val accent = StudioColors.accent
    val onAccent = if (salt) SaltTheme.colors.onHighlight else MiuixTheme.colorScheme.onPrimary
    return StudioLook(
        background = paper,
        surface = lerp(paper, ink, .065f),
        text = ink, muted = muted, accent = accent, onAccent = onAccent,
        divider = muted.copy(alpha = .22f),
        positive = if (dark) Color(0xFF8EDDB5) else Color(0xFF16684C),
        caution = if (dark) Color(0xFFFFD28A) else Color(0xFF8C5100),
        blocking = if (dark) Color(0xFFFF9AA6) else Color(0xFFAE2339),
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
    resume: StudioResume? = null,
    lookupOverride: (suspend (List<String>) -> UtaTenLookup)? = null,
    onApply: (String) -> Unit,
) {
    if (rawLyrics.isBlank() || (!rawLyrics.trimStart().removePrefix("\uFEFF").trimStart().startsWith("<") &&
        !rawLyrics.contains('['))) {
        var text by remember(rawLyrics) { mutableStateOf(rawLyrics) }
        com.lonx.lyrico.ui.components.dialog.YesNoDialog(
            show = true, title = "手动编辑歌词", onDismissRequest = onDismiss,
            confirmText = "应用到草稿", confirmEnabled = text.isNotBlank(), onConfirm = { onApply(text) },
            content = {
                OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), minLines = 6,
                    label = { Text("输入歌词或粘贴 LRC / TTML") })
            })
        return
    }
    val context = LocalContext.current
    val scope = androidx.compose.runtime.key(rawLyrics, title, artist, coverBytes) { rememberCoroutineScope() }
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
    var onlyMissing by remember(rawLyrics) { mutableStateOf(false) }
    var onlyIssues by remember(rawLyrics) { mutableStateOf(false) }
    var editingText by remember(rawLyrics) { mutableStateOf(false) }
    var settingsOpen by remember { mutableStateOf(false) }
    var searchJob by remember { mutableStateOf<Job?>(null) }
    var searching by remember { mutableStateOf<String?>(null) }
    var lookupUrl by remember { mutableStateOf<String?>(null) }
    fun cancelLookup() {
        searchJob?.cancel()
        searchJob = null
        searching = null
    }
    var exportMessage by remember { mutableStateOf<String?>(null) }
    var pendingExportTtml by remember { mutableStateOf<String?>(null) }
    var onlineLookup by remember { mutableStateOf<UtaTenLookup?>(null) }
    var manualUtaTenUrl by remember { mutableStateOf("") }
    var selectedLine by remember { mutableStateOf<String?>(null) }
    var paletteOpen by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<UtaTenLookup?>(null) }
    var approved by remember { mutableStateOf<UtaTenLookup?>(null) }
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
    val session = remember(sourceKey) { EditorSession(context, title, artist, coverBytes, lookupOverride) }
    fun rememberDraft(input: String, applied: Boolean) {
        val currentResult = result ?: return
        if (!currentResult.report.canExport) return
        resume?.saved = StudioResume.Snapshot(input, working, currentResult, onlineLookup,
            decodedCover, coverRequested, coverPalette, foregroundDraft, glowDraft,
            readingDrafts, automaticReadings, offline, if (applied) null else selectedLine,
            draftOriginal, draftTranslation)
    }
    fun closeEditor() {
        cancelLookup()
        rememberDraft(rawLyrics, false)
        onDismiss()
    }
    LaunchedEffect(sourceKey, networkAttempt) {
        busy = true
        message = null
        if (networkAttempt == 0) {
            val saved = resume?.saved?.takeIf { it.input == rawLyrics }
            if (saved != null) {
                working = saved.working
                result = saved.result
                onlineLookup = saved.lookup
                decodedCover = saved.cover
                coverRequested = saved.colored
                coverPalette = saved.originalPalette
                foregroundDraft = saved.foreground
                glowDraft = saved.glow
                readingDrafts = saved.drafts
                automaticReadings = saved.automatic
                offline = saved.offline
                selectedLine = saved.selected
                draftOriginal = saved.original
                draftTranslation = saved.translation
                coverReady = true
                busy = false
                return@LaunchedEffect
            }
            val baseline = session.initial(working)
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
        val url = lookupUrl
        lookupUrl = null
        val name = searchTitle.trim()
        val singer = searchArtist.trim()
        val job = requireNotNull(kotlinx.coroutines.currentCoroutineContext()[Job])
        searchJob = job
        busy = false
        try {
            val manualColors = coverRequested && coverPalette?.let {
                it.foregroundHex != foregroundDraft || it.glowHex != glowDraft
            } == true
            val cachedCover = decodedCover.takeIf { auto || coverRequested }
            val artwork = async { cachedCover ?: if (auto) session.artwork() else null }
            val rows = result?.previewLines.orEmpty().filterNot {
                it.lineKey + TtmlDomEditor.SKIP_RUBY in readingDrafts
            }
            val needKana = StudioWork.compute { com.lonx.lyrico.domain.ttmlstudio.StudioSong(title, artist, rows).needsReadings }
            searching = when {
                url != null -> "正在读取指定网页 · $name / $singer"
                needKana -> "正在搜索假名 · ${name.ifBlank { "未填歌名" }} / ${singer.ifBlank { "未填歌手" }}"
                else -> "正在处理封面"
            }
            val accepted = approved
            approved = null
            val fresh = accepted ?: session.lookup(rows, name, singer, refresh = !auto, url = url)
            val cover = artwork.await()
            job.ensureActive()
            if (!auto && !fresh.successful) {
                message = fresh.error ?: "未找到可注音的歌词，请检查原文或尝试其他网页"
                return@LaunchedEffect
            }
            if (!auto && accepted == null) {
                pending = fresh
                return@LaunchedEffect
            }
            if (fresh.successful || auto) offline = needKana && !fresh.successful && onlineLookup?.successful != true
            busy = true
            searching = null
            searchJob = null
            decodedCover = cover
            if (auto && cover != null) coverRequested = true
            val lookup = if (fresh.successful) fresh else onlineLookup?.takeIf { it.successful } ?: fresh
            if (needKana && !fresh.successful) message = if (lookup.successful) "刷新失败，已保留上次读音" else listOfNotNull(fresh.error, if (offline) "已转离线补全，请复核" else "保留原注和手动修改").joinToString(" · ")
            if (auto && !coverRequested) message = listOfNotNull(message, if (coverBytes == null || coverBytes.isEmpty()) "没有可用封面，保留原配色" else "封面解码失败，保留原配色").joinToString(" · ")
            val retained = StudioWork.compute {
                session.fillRepeats(result, session.overrides(readingDrafts, automaticReadings))
            }
            val request = TtmlStudioRequest(working, title, artist, cover, applyColors = coverRequested,
                readingOverrides = retained, onlineReadings = lookup.entries, offlineReadingsEnabled = offline,
                manualForegroundHex = if (manualColors) normalizeHex(foregroundDraft) else null,
                manualGlowHex = if (manualColors) normalizeHex(glowDraft) else null)
            val converted = session.convert(request)
            if (!manualColors && coverRequested) {
                coverPalette = converted.palette
                foregroundDraft = converted.palette.foregroundHex
                glowDraft = converted.palette.glowHex
            }
            automaticReadings = StudioWork.compute {
                converted.readings.filterNot { it.manual }.associate { it.id to it.reading.orEmpty() }
            }
            readingDrafts = automaticReadings + retained
            result = if (coverRequested) converted else converted.copy(palette = coverPalette ?: converted.palette)
            onlineLookup = lookup
        } finally {
            if (searchJob === job) { searchJob = null; searching = null }
            if (job.isActive) busy = false
        }
    }

    fun currentOverrides() = session.overrides(readingDrafts, automaticReadings)

    fun launchConversion(
        foreground: String?,
        glow: String?,
        onDone: ((TtmlStudioResult) -> Unit)? = null,
    ) {
        cancelLookup()
        val submitted = currentOverrides()
        val invalid = submitted.keys.firstOrNull {
            !it.endsWith(TtmlDomEditor.SKIP_RUBY) && !readingFlag(it) && submitted[it] != "Join" && !JapaneseScript.isReading(submitted.getValue(it))
        }
        if (invalid != null) {
            val item = result?.readings?.firstOrNull { it.id == invalid }
            message = "${item?.lineKey.orEmpty()}「${item?.base.orEmpty()}」请只填写假名，清空可恢复自动读音"
            return
        }
        busy = true
        message = null
        scope.launch {
            val overrides = StudioWork.compute { session.fillRepeats(result, submitted) }
            val filled = overrides.size - submitted.size
            val converted = session.convert(TtmlStudioRequest(working, title, artist, decodedCover,
                applyColors = coverRequested || foreground != null, readingOverrides = overrides,
                manualForegroundHex = foreground, manualGlowHex = glow,
                onlineReadings = onlineLookup?.entries.orEmpty(), offlineReadingsEnabled = offline))
            historyField = null
            if (filled > 0 && converted.report.canExport) {
                val count = converted.readings.count { it.manual && it.id in overrides && it.id !in submitted }
                if (count > 0) message = "已同步补全 $count 处重复歌词"
            }
            result = if (!coverRequested && foreground == null && glow == null && coverPalette != null)
                converted.copy(palette = requireNotNull(coverPalette)) else converted
            automaticReadings = converted.readings.filterNot { it.manual }.associate { it.id to it.reading.orEmpty() }
            readingDrafts = converted.readings.associate { item ->
                item.id to (if (item.manual) overrides[item.id].orEmpty().trim() else item.reading.orEmpty())
            } + overrides.mapValues { (id, note) -> if (note == "Join") converted.readings.firstOrNull { it.id == id }?.reading.orEmpty() else note }
            if (onDone != null && converted.report.canExport && tracks != null) {
                val output = runCatching { session.output(converted, tracks) }
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                busy = false
                output.onSuccess { onDone(it) }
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
            paletteOpen = true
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
            paletteOpen = true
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

    val current = result
    val linesByKey = remember(current) { current?.previewLines.orEmpty().associateBy { it.lineKey } }
    val active = selectedLine?.let { linesByKey[it] }
    val dirty = active != null && (draftOriginal != active.original || draftTranslation != active.translation.orEmpty())
    val japanese = current?.readings?.isNotEmpty() == true
    val look = studioLook()
    val materialScheme = (if (look.background.luminance() < .3f) darkColorScheme()
        else androidx.compose.material3.lightColorScheme()).copy(
        primary = readableInk(look.accent, look.background),
        background = look.background, surface = look.surface, onSurface = look.text,
        onSurfaceVariant = look.muted,
    )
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

    Dialog(onDismissRequest = ::closeEditor, properties = DialogProperties(
        usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        MaterialTheme(colorScheme = materialScheme) {
            val paper = look.background
            val entrance = remember { Animatable(0f) }
            LaunchedEffect(Unit) { entrance.animateTo(1f, tween(235)) }
            val view = androidx.compose.ui.platform.LocalView.current
            androidx.compose.runtime.SideEffect {
                (view.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window?.let { window ->
                    val bars = androidx.core.view.WindowCompat.getInsetsController(window, view)
                    bars.isAppearanceLightStatusBars = paper.luminance() > .3f
                    bars.isAppearanceLightNavigationBars = paper.luminance() > .3f
                }
            }
            val ink = look.text
            val secondary = look.muted
            val warning = look.caution
            val allList = rememberLazyListState()
            val issuesList = rememberLazyListState()
            val focusInset = with(androidx.compose.ui.platform.LocalDensity.current) { 16.dp.roundToPx() }
            var focusPending by remember(initialLineKey) { mutableStateOf(initialLineKey) }
            LaunchedEffect(current, focusPending) {
                val key = focusPending ?: return@LaunchedEffect
                val shown = current ?: return@LaunchedEffect
                val rows = shown.previewLines
                val index = rows.indexOfFirst { it.lineKey == key }
                if (index >= 0) {
                    onlyIssues = false
                    editingText = false
                    selectedLine = key
                    draftOriginal = rows[index].original
                    draftTranslation = rows[index].translation.orEmpty()
                    allList.scrollToItem(index + 1 + (if (shown.report.canExport) 0 else 1), -focusInset)
                }
                focusPending = null
            }
            val ready = current != null && !busy && coverReady && !dirty && searching == null
            val navigation: @Composable () -> Unit = {
                Row(Modifier.fillMaxWidth().padding(12.dp, 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    StudioAction(LucideIcons.ArrowLeft, "返回", onClick = ::closeEditor)
                    Text(title.orEmpty().ifBlank { "歌词编辑" }, Modifier.weight(1f).padding(horizontal = 8.dp),
                        maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, color = ink)
                    StudioAction(LucideIcons.Check, "应用到歌词草稿", enabled = ready) {
                        withLatestEdits { converted ->
                            if (converted.report.canExport) {
                                rememberDraft(converted.outputTtml, true)
                                onApply(converted.outputTtml)
                                onDismiss()
                            } else {
                                message = "生成后仍有阻止导出的检查项，请查看上方提示修改后再应用。"
                            }
                        }
                    }
                }
                if (busy || searching != null) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            Column(Modifier.fillMaxSize().background(paper).graphicsLayer {
                alpha = entrance.value
                translationX = (1f - entrance.value) * size.width * .075f
            }.statusBarsPadding().navigationBarsPadding().imePadding()) {
                if (current == null) {
                    navigation()
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Text(message ?: "正在读取歌词…", color = ink)
                    }
                } else {
                    val byLine = remember(current) { current.readings.groupBy { it.lineKey } }
                    val numbers = remember(current) {
                        current.previewLines.mapIndexed { index, line -> line.lineKey to index + 1 }.toMap()
                    }
                    val issues = remember(current, onlyMissing) {
                        current.previewLines.filter { line ->
                            byLine[line.lineKey].orEmpty().any { !it.resolved || (!onlyMissing && it.review) }
                        }
                    }
                    val review = remember(current) { current.readings.count { it.review && it.resolved } }
                    val missing = current.unresolvedCount
                    val status = when {
                        busy -> "正在更新预览…"
                        !current.report.canExport -> "请先处理下方导出问题"
                        !japanese -> "无需假名 · " + if (coverRequested) "已配色" else "保留原色"
                        current.readings.isEmpty() -> if (current.timePrecision == TtmlTimePrecision.LINE_LEVEL) "仅有逐行时间" else "无可编辑汉字"
                        else -> "待补 $missing 项 · 待复核 $review 项"
                    }
                    val edit: (TtmlReadingCandidate, String) -> Unit = { item, value ->
                        if (!busy && readingDrafts[item.id] != value) {
                            cancelLookup()
                            if (historyField != item.id) {
                                if (undo.size >= 12) undo.removeAt(0)
                                undo.add(working to currentOverrides())
                                historyField = item.id
                            }
                            redo.clear()
                            readingDrafts = readingDrafts + (item.id to value)
                        }
                    }
                    val displayPalette = current.palette.copy(
                        foregroundHex = normalizeHex(foregroundDraft) ?: current.palette.foregroundHex,
                        glowHex = normalizeHex(glowDraft) ?: current.palette.glowHex)
                    navigation()
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        PillButton("假名搜索", { menuOpen = false; settingsOpen = true }, enabled = ready)
                        Text(status, Modifier.weight(1f).padding(start = 8.dp),
                            color = if (missing + review > 0) warning else secondary, fontSize = 13.sp)
                        if (onlyIssues || issues.isNotEmpty()) TextButton({ onlyMissing = false; onlyIssues = !onlyIssues }, enabled = ready) {
                            Text(if (onlyIssues) "显示全部" else "校对 ${issues.size} 行")
                        }
                    }
                        searching?.let { query ->
                            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(query, modifier = Modifier.weight(1f), color = ink, fontSize = 13.sp)
                                TextButton(onClick = { cancelLookup() }) { Text("取消搜索", color = ink) }
                            }
                        }
                        message?.let { InfoBanner(it, if (it.startsWith("已同步补全")) Positive else warning) }
                        exportMessage?.let { InfoBanner(it, ink) }
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        val filtered = onlyIssues
                        val previewState = if (filtered) issuesList else allList
                        LazyColumn(Modifier.fillMaxSize().padding(horizontal = 12.dp).lyricViewport(previewState),
                            state = previewState, contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 96.dp)) {
                                if (!current.report.canExport) item("issues") {
                                    Column { current.report.blockers.forEach { CheckRow(it) } }
                                }
                                    item("tip") {
                                        if (filtered && issues.isEmpty()) Text("待校对已清空，可切回全部歌词", color = secondary,
                                            modifier = Modifier.padding(12.dp))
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
                                    val shown = if (filtered) issues else current.previewLines
                                    items(shown, key = { "line-${it.lineKey}" }, contentType = { "lyric" }) { line ->
                                        val row = byLine[line.lineKey].orEmpty()
                                        Box(Modifier.fillMaxWidth().lyricEdge(line == shown.first(), line == shown.last())
                                            .clickable(enabled = !busy && !dirty, onClickLabel = "校对本行") {
                                                cancelLookup()
                                                draftOriginal = line.original
                                                draftTranslation = line.translation.orEmpty()
                                                editingText = row.isEmpty() && line.lineKey + TtmlDomEditor.SKIP_RUBY !in readingDrafts
                                                selectedLine = line.lineKey
                                            }) {
                                            RubyLine(line, row, readingDrafts, displayPalette, numbers.getValue(line.lineKey))
                                        }
                                    }
                        }
                        ExpandableFabMenu(visible = true, expanded = menuOpen, enabled = ready, itemCount = 4,
                            onExpandedChange = { menuOpen = it }) {
                            FabMenuItem(label = "一键编辑 TTML", icon = LucideIcons.NotebookPen) {
                                menuOpen = false
                                oneTap = true
                                networkAttempt++
                            }
                            FabMenuItem(label = "配色", icon = LucideIcons.Palette) {
                                menuOpen = false
                                paletteOpen = true
                            }
                            FabMenuItem(label = "手工输入", icon = LucideIcons.Pencil) {
                                menuOpen = false
                                val shown = if (filtered) issues else current.previewLines
                                val offset = previewState.firstVisibleItemIndex - 1 -
                                    (if (undo.isNotEmpty() || redo.isNotEmpty()) 1 else 0) -
                                    (if (current.report.canExport) 0 else 1)
                                shown.getOrNull(offset.coerceAtLeast(0))?.let {
                                    selectedLine = it.lineKey
                                    draftOriginal = it.original
                                    draftTranslation = it.translation.orEmpty()
                                    editingText = false
                                }
                            }
                            FabMenuItem(label = "导出 .ttml", icon = LucideIcons.FileUp) {
                                menuOpen = false
                                withLatestEdits { converted ->
                                    if (converted.report.canExport) {
                                        pendingExportTtml = converted.outputTtml
                                        exportLauncher.launch(exportName)
                                    } else {
                                        message = "生成后仍有阻止导出的检查项，请查看上方提示修改后再导出。"
                                    }
                                }
                            }
                        }
                    }
                    CompositionLocalProvider(LocalMiuixBackdrop provides null) {
                        @Composable
                        fun KanaSearchSheet() {
                            var mode by remember { mutableStateOf(0) }
                            val candidate = pending
                            val percent = candidate?.matchedPercent ?: 0
                            val canSearch = ready && when (mode) {
                                0 -> searchTitle.isNotBlank() || searchArtist.isNotBlank()
                                1 -> manualUtaTenUrl.isNotBlank()
                                else -> true
                            }
                            fun closeSearch() {
                                cancelLookup()
                                pending = null
                                settingsOpen = false
                                message = null
                            }
                            fun openLink(url: String) {
                                runCatching { uriHandler.openUri(url) }.onFailure { message = "没有可用的浏览器" }
                            }
                            fun submit() {
                                if (!canSearch) return
                                when {
                                    candidate != null -> {
                                        if (percent <= 0) return
                                        approved = candidate
                                        pending = null
                                        settingsOpen = false
                                        networkAttempt++
                                    }
                                    mode == 2 -> {
                                        closeSearch()
                                        offline = !offline
                                        recompute(false)
                                    }
                                    else -> {
                                        lookupUrl = manualUtaTenUrl.trim().takeIf { mode == 1 }
                                        networkAttempt++
                                    }
                                }
                            }
                            val action = when {
                                searching != null -> "匹配中…"
                                candidate != null -> "应用注音"
                                mode == 1 -> "解析网页"
                                mode == 2 -> if (offline) "停用词典" else "离线补全"
                                else -> "在线匹配"
                            }
                            ActionBottomSheet(show = true, title = "假名搜索", onDismissRequest = ::closeSearch,
                                footer = {
                                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).imePadding(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        TextButton({
                                            if (candidate == null) closeSearch() else pending = null
                                        }) { Text(if (candidate == null) "取消" else "返回修改") }
                                        androidx.compose.material3.Button(
                                            onClick = ::submit, modifier = Modifier.weight(1f),
                                            enabled = canSearch && (candidate == null || percent > 0)
                                        ) { Text(action) }
                                    }
                                }) {
                                val focus = androidx.compose.ui.platform.LocalFocusManager.current
                                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text(status, color = secondary, style = MaterialTheme.typography.bodySmall)
                                    if (candidate != null) {
                                        Text(candidate.identity.ifBlank { "网页注音" },
                                            style = MaterialTheme.typography.titleMedium)
                                        Text("与当前歌词匹配 $percent%", color = ink)
                                        LinearProgressIndicator(progress = { percent / 100f }, modifier = Modifier.fillMaxWidth())
                                        Text(when {
                                            percent == 0 -> "没有匹配的歌词，请返回修改或尝试其他网页。"
                                            percent < 60 || !candidate.artistMatches -> "匹配较弱，请核对歌手和网页。仅补全能定位的读音。"
                                            else -> "仅补全匹配的歌词，保留手工修改和逐字时间。"
                                        }, color = if (percent < 60 || !candidate.artistMatches) warning else secondary)
                                        Text(candidate.entries.take(4).joinToString("  ") { "${it.surface}（${it.reading}）" })
                                        candidate.sourceUrl?.let { link ->
                                            TextButton({ openLink(link) }) { Text("查看候选网页 ↗") }
                                        }
                                    } else {
                                        StudioTabs(listOf("在线", "网址", "离线"), mode, Modifier.fillMaxWidth(), ready) {
                                            focus.clearFocus()
                                            mode = it
                                            message = null
                                        }
                                        when (mode) {
                                            0 -> {
                                                Text("在 UtaTen 查找，核对匹配度后再应用。", color = secondary)
                                                Column(Modifier.background(look.surface, RoundedCornerShape(16.dp))
                                                    .padding(horizontal = 14.dp)) {
                                                    QueryField(searchTitle, null, "歌名", ImeAction.Next, {
                                                        focus.moveFocus(androidx.compose.ui.focus.FocusDirection.Down)
                                                    }) { cancelLookup(); searchTitle = it }
                                                    HorizontalDivider(color = secondary.copy(alpha = .15f))
                                                    QueryField(searchArtist, null, "歌手", ImeAction.Search, {
                                                        focus.clearFocus()
                                                        submit()
                                                    }) { cancelLookup(); searchArtist = it }
                                                }
                                                onlineLookup?.sourceUrl?.let { link ->
                                                    TextButton({ openLink(link) }) {
                                                        Text("上次来源 · 匹配 ${onlineLookup?.matchedPercent ?: 0}% ↗")
                                                    }
                                                }
                                            }
                                            1 -> {
                                                Text("在浏览器复制带假名的歌词页链接，粘贴后预览。支持 UtaTen、歌ロイド 和 marumaru。", color = secondary)
                                                TextButton({ openLink(UtaTenFurigana.advancedSearchUrl(searchTitle, searchArtist)) }) {
                                                    Text("浏览器搜索 UtaTen ↗")
                                                }
                                                Column(Modifier.background(look.surface, RoundedCornerShape(16.dp))
                                                    .padding(horizontal = 14.dp)) {
                                                    QueryField(manualUtaTenUrl, null, "网址", ImeAction.Search, {
                                                        focus.clearFocus()
                                                        submit()
                                                    }) { cancelLookup(); manualUtaTenUrl = it }
                                                }
                                            }
                                            else -> Text("使用本机词典补全读音。多音字可能需要校对，返回歌词后点「校对」逐行检查。", color = secondary)
                                        }
                                    }
                                    if (candidate == null && missing > 0) {
                                        TextButton({
                                            closeSearch()
                                            onlyMissing = true
                                            onlyIssues = true
                                        }, enabled = ready) { Text("只校对未匹配的 $missing 项") }
                                    }
                                    searching?.let { Text(it, color = ink) }
                                    message?.let { Text(it, color = warning) }
                                }
                            }
                        }
                        if (settingsOpen) KanaSearchSheet()
                        if (paletteOpen) {
                            var fg by remember { mutableStateOf(foregroundDraft) }
                            var glow by remember { mutableStateOf(glowDraft) }
                            var autoPalette by remember { mutableStateOf(coverPalette) }
                            var chosenArtwork by remember { mutableStateOf(decodedCover) }
                            var extracting by remember { mutableStateOf(false) }
                            val dialogScope = rememberCoroutineScope()
                            val samplePalette = (autoPalette ?: current.palette).copy(
                                foregroundHex = normalizeHex(fg) ?: current.palette.foregroundHex,
                                glowHex = normalizeHex(glow) ?: current.palette.glowHex)
                            YesNoDialog(show = true, title = "歌词配色", onDismissRequest = { paletteOpen = false },
                                confirmEnabled = !extracting && normalizeHex(fg) != null && normalizeHex(glow) != null,
                                onConfirm = {
                                    coverRequested = true
                                    decodedCover = chosenArtwork
                                    coverPalette = autoPalette
                                    foregroundDraft = fg
                                    glowDraft = glow
                                    recompute(false)
                                }, content = {
                                    Column(Modifier.fillMaxWidth().heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                                        val sample = remember(current) { current.previewLines.firstOrNull { byLine[it.lineKey]?.isNotEmpty() == true }
                                            ?: current.previewLines.firstOrNull() }
                                        if (sample != null) RubyLine(sample, byLine[sample.lineKey].orEmpty(), readingDrafts, samplePalette)
                                        ColorEditor(samplePalette, fg, glow, { fg = it }, { glow = it })
                                        PillButton(if (extracting) "取色中…" else "提取封面配色", {
                                            extracting = true
                                            dialogScope.launch {
                                                val artwork = session.artwork()
                                                val next = session.palette(artwork)
                                                chosenArtwork = artwork
                                                autoPalette = next
                                                fg = next.foregroundHex
                                                glow = next.glowHex
                                                extracting = false
                                            }
                                        }, enabled = !extracting && coverBytes != null && coverBytes.isNotEmpty())
                                    }
                                })
                        }
                    }
                    if (active != null) {
                        val line = active
                        val row = byLine[line.lineKey].orEmpty()
                        val skip = line.lineKey + TtmlDomEditor.SKIP_RUBY
                        val number = numbers.getValue(line.lineKey)
                        var sheetVisible by remember(line.lineKey) { mutableStateOf(true) }
                        var saveText by remember(line.lineKey) { mutableStateOf(false) }
                        var timing by remember(line.lineKey, draftOriginal, draftTranslation) { mutableStateOf("") }
                        var inspected by remember(line.lineKey, draftOriginal, draftTranslation) { mutableStateOf<String?>(null) }
                        val notesAtOpen = remember(line.lineKey) { readingDrafts }
                        val automaticAtOpen = remember(line.lineKey) { automaticReadings }
                        val initialResult = remember(line.lineKey) { current }
                        val previousUndo = remember(line.lineKey) { undo.toList() }
                        val previousRedo = remember(line.lineKey) { redo.toList() }
                        val invalidNote = row.firstOrNull { candidate ->
                            val note = readingDrafts[candidate.id].orEmpty().trim()
                            note.isNotEmpty() && note != candidate.reading && (!JapaneseScript.isReading(note) ||
                                candidate.id.endsWith("Pair") && !candidate.coversWholeLeaf &&
                                    JapaneseRubyPerKanjiResolver.partitionForDisplay(candidate.base, note) == null)
                        }
                        val finishLine: () -> Unit = {
                            if (!saveText) {
                                selectedLine = null
                                if (historyField != null) recompute(false)
                            } else {
                                busy = true
                                val edits = currentOverrides()
                                scope.launch {
                                    val saved = runCatching {
                                        require(current.report.canExport) { "请先处理导出检查项" }
                                        inspected ?: StudioWork.compute {
                                            com.lonx.lyrico.domain.ttmlstudio.StudioDraft.edit(current.outputTtml, line, draftOriginal, draftTranslation)
                                        }
                                    }
                                    kotlinx.coroutines.currentCoroutineContext().ensureActive()
                                    busy = false
                                    saved.onSuccess { xml ->
                                        if (undo.size >= 12) undo.removeAt(0)
                                        undo.add(working to edits)
                                        redo.clear()
                                        restoreDraft(xml to edits.filterKeys { it.endsWith(TtmlDomEditor.SKIP_RUBY) })
                                    }.onFailure {
                                        sheetVisible = true
                                        saveText = false
                                        message = it.message ?: "无法保存本句"
                                    }
                                }
                            }
                        }
                        // The studio has its own window. The sheet belongs above that window.
                        CompositionLocalProvider(LocalMiuixBackdrop provides null) {
                            ActionBottomSheet(show = sheetVisible, allowDismiss = !busy && !dirty && invalidNote == null,
                                onDismissRequest = { sheetVisible = false }, onDismissFinished = finishLine,
                                tools = {
                                    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically) {
                                        StudioAction(LucideIcons.Close, "关闭校对", enabled = !busy) {
                                            if (readingDrafts != notesAtOpen || current !== initialResult || historyField != null) {
                                                readingDrafts = notesAtOpen
                                                automaticReadings = automaticAtOpen
                                                result = initialResult
                                                historyField = null
                                                undo.clear()
                                                undo.addAll(previousUndo)
                                                redo.clear()
                                                redo.addAll(previousRedo)
                                            }
                                            draftOriginal = line.original
                                            draftTranslation = line.translation.orEmpty()
                                            sheetVisible = false
                                        }
                                        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                                            Text("第 $number 行", color = ink, fontWeight = FontWeight.Medium, fontSize = 16.sp)
                                        }
                                        StudioAction(LucideIcons.Check, "保存本句", enabled = !busy && invalidNote == null) {
                                            saveText = dirty
                                            sheetVisible = false
                                        }
                                    }
                                }) {
                                Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp)
                                    .animateContentSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Box(Modifier.fillMaxWidth().lyricEdge(true, true)) {
                                        RubyLine(line, row, readingDrafts, displayPalette, number)
                                    }
                                    if (invalidNote != null) Text("「${invalidNote.base}」请填写假名，跨两个时间点时需至少两个音", color = warning)
                                    if (dirty && saveText.not() && message != null) Text(message.orEmpty(), color = warning)
                                    val hasReadings = row.isNotEmpty() || skip in readingDrafts
                                    if (hasReadings) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        TextButton(onClick = { if (historyField != null) recompute(false)
                                            editingText = !editingText }, enabled = !busy && !dirty && invalidNote == null) {
                                            Text(if (editingText) "返回注音" else "编辑原文和翻译", color = ink)
                                        }
                                        TextButton(onClick = {
                                            if (undo.size >= 12) undo.removeAt(0)
                                            undo.add(working to currentOverrides())
                                            redo.clear()
                                            readingDrafts = if (skip in readingDrafts) readingDrafts - skip
                                                else readingDrafts + (skip to "1")
                                            recompute(false)
                                        }, enabled = !busy && !dirty) {
                                            Text(if (skip in readingDrafts) "恢复本行注音" else "本行不注音", color = secondary)
                                        }
                                    }
                                    if (editingText || dirty || !hasReadings) {
                                        if (draftOriginal != line.original) Text(
                                            "保留匹配字的时间。增删处将自动估时，受影响的注音需重新校对。可撤销。", color = warning)
                                        OutlinedTextField(draftOriginal, { cancelLookup(); draftOriginal = it }, Modifier.fillMaxWidth(),
                                            label = { Text("歌词原文") }, enabled = !busy)
                                        if (draftOriginal != line.original) {
                                            if (timing.isNotEmpty()) Text(timing, color = secondary, fontSize = 12.sp)
                                            else TextButton(enabled = !busy, onClick = {
                                                busy = true
                                                scope.launch {
                                                    var clocks = ""
                                                    val preview = runCatching {
                                                        StudioWork.compute {
                                                            com.lonx.lyrico.domain.ttmlstudio.StudioDraft.edit(
                                                                current.outputTtml, line, draftOriginal, draftTranslation
                                                            ) { clocks = it }
                                                        }
                                                    }
                                                    kotlinx.coroutines.currentCoroutineContext().ensureActive()
                                                    busy = false
                                                    inspected = preview.getOrNull()
                                                    timing = preview.exceptionOrNull()?.message ?: clocks
                                                }
                                            }) { Text("校对估算时间") }
                                        }
                                        OutlinedTextField(draftTranslation, { cancelLookup(); draftTranslation = it }, Modifier.fillMaxWidth(),
                                            label = { Text("翻译") }, enabled = !busy)
                                    } else if (row.isNotEmpty()) {
                                        KanjiPicker(row, readingDrafts, !busy && invalidNote == null, edit, busy) { item, action ->
                                            val leaf = item.sourceLeafId ?: return@KanjiPicker
                                            if (undo.size >= 12) undo.removeAt(0)
                                            undo.add(working to currentOverrides())
                                            redo.clear()
                                            cancelLookup()
                                            val key = item.id.removeSuffix("Pair")
                                            val flag = leaf + JapaneseRubyPerKanjiResolver.SPLIT_LEAF
                                            val rest = readingDrafts - item.id
                                            readingDrafts = when {
                                                action.startsWith("group:") -> {
                                                    val end = action.substringAfter(":").toInt()
                                                    val id = ReadingGroups.id(item.lineKey, item.position, end)
                                                    (readingDrafts - (id + "Off")) + (id to "Join")
                                                }
                                                action == "split" && item.id.startsWith("${item.lineKey}:g") ->
                                                    rest + ((item.id + "Off") to "1") + (flag to "1")
                                                action == "off" -> rest + ((key + "Off") to "1")
                                                action == "reset" -> rest - (key + "Off")
                                                else -> (rest - (key + "Join")) + (flag to "1")
                                            }
                                            recompute(false)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ColorEditor(
    palette: LyricColorPalette,
    foregroundDraft: String,
    glowDraft: String,
    onForeground: (String) -> Unit,
    onGlow: (String) -> Unit,
) {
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
        Text("实时预览 · 确认后应用到全部歌词", color = MutedInk, fontSize = 12.sp)
    }
}

private fun readingFlag(key: String) = key.endsWith(JapaneseRubyPerKanjiResolver.SPLIT_LEAF) ||
    key.endsWith("Off") || key.endsWith("Join")

@Composable
private fun KanjiPicker(
    row: List<TtmlReadingCandidate>,
    drafts: Map<String, String>,
    enabled: Boolean,
    edit: (TtmlReadingCandidate, String) -> Unit,
    busy: Boolean,
    change: (TtmlReadingCandidate, String) -> Unit,
) {
    val initial = row.indexOfFirst { it.id.startsWith("${it.lineKey}:g") && !it.resolved }.takeIf { it >= 0 }
        ?: row.indexOfFirst { !it.resolved }.takeIf { it >= 0 }
        ?: row.indexOfFirst { it.review }.coerceAtLeast(0)
    var index by remember(row) { mutableStateOf(initial) }
    var selecting by remember(row) { mutableStateOf(false) }
    var stop by remember(row) { mutableStateOf(index) }
    val chosen = row[index]
    val look = studioLook()
    val state = rememberLazyListState(initialFirstVisibleItemIndex = initial)
    LazyRow(state = state, horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.fillMaxWidth()) {
        items(row.size) { i ->
            val item = row[i]
            val active = i == index || selecting && i in index..stop
            val color = if (!item.resolved || item.review) look.caution else look.text
            val swatch by androidx.compose.animation.animateColorAsState(
                if (active) look.accent else look.text.copy(alpha = .08f), label = "reading")
            Box(Modifier.clip(RoundedCornerShape(12.dp)).background(swatch)
                .clickable(enabled = enabled) {
                    if (!selecting || i < index) index = i
                    stop = i
                }
                .sizeIn(minWidth = 46.dp, minHeight = 44.dp).padding(horizontal = 8.dp),
                contentAlignment = Alignment.Center) {
                Text(item.base, fontSize = 18.sp, color = if (active) look.onAccent else color)
            }
        }
    }
    if (selecting) {
        Text("点选末字，合并所选范围内的全部文字和分隔符", color = look.muted, fontSize = 13.sp)
        Row {
            TextButton({ selecting = false }) { Text("取消") }
            TextButton({
                selecting = false
                change(chosen, "group:" + (row[stop].position + row[stop].base.length))
            }, enabled = enabled && stop > index) { Text("合并 ${stop - index + 1} 项") }
        }
        return
    }
    androidx.compose.runtime.key(chosen.id) {
        OutlinedTextField(drafts[chosen.id] ?: chosen.reading.orEmpty(), { edit(chosen, it) }, Modifier.fillMaxWidth(),
            label = { Text("「${chosen.base}」的读音") }, singleLine = true, enabled = !busy)
    }
    val next = row.getOrNull(index + 1)
    val single = chosen.id.contains(":k") && chosen.base.length == 1
    val off = chosen.id + "Off" in drafts
    Text(when {
        chosen.manual -> "手动读音"
        off -> "此字不使用离线词典"
        chosen.bestEffortGuess -> "自动补全 · 可直接改写读音"
        chosen.id.endsWith("Pair") -> "整词读音 · 可直接修改"
        chosen.resolved -> "可直接修改上方读音"
        else -> "未找到读音，请填写假名"
    }, color = look.text.copy(alpha = .72f), fontSize = 12.sp)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        if (chosen.id.startsWith("${chosen.lineKey}:g") || chosen.id.endsWith("Pair") || chosen.id.endsWith(":word") && chosen.base.length > 1 && chosen.base.all(JapaneseScript::isRubyBase)) {
            TextButton({ change(chosen, "split") }, enabled = enabled) { Text("拆开逐字改", color = look.text) }
        }
        if (next != null) TextButton({ stop = index + 1; selecting = true }, enabled = enabled) {
            Text("连续合读", color = look.text)
        }
        if (off || chosen.manual || drafts[chosen.id] != chosen.reading.orEmpty()) {
            TextButton({ change(chosen, "reset") }, enabled = enabled) { Text("恢复自动", color = look.text) }
        } else if (single && chosen.bestEffortGuess) {
            TextButton({ change(chosen, "off") }, enabled = enabled) { Text("此字不补", color = look.text) }
        }
    }
}


private fun glyphs(text: String, row: List<TtmlReadingCandidate>, drafts: Map<String, String>): List<Glyph> {
    val indexed = row.associateBy { it.position }
    val out = mutableListOf<Glyph>()
    var i = 0
    while (i < text.length) {
        val first = indexed[i]
        if (first == null || first.base.isEmpty()) {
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
            while (end < text.length) {
                val next = indexed[end]?.takeIf { it.wordStart == i && it.base.isNotEmpty() } ?: break
                end = (end + next.base.length).coerceAtMost(text.length)
            }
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

@Composable
private fun RubyLine(
    line: TtmlPreviewLine, row: List<TtmlReadingCandidate>, drafts: Map<String, String>,
    palette: LyricColorPalette, number: Int? = null,
) {
    val flagged = row.any { !it.resolved || it.review }
    val changed = row.any { drafts.getOrDefault(it.id, it.reading.orEmpty()) != it.reading.orEmpty() }
    val live = if (row.isNotEmpty() && (flagged || changed || line.rubies.isEmpty())) {
        val notes = row.map { drafts[it.id] }
        remember(line, row, notes) { glyphs(line.original, row, drafts) }
    } else null
    StyledDraftLine(line, Color.White, true, number, live, parseColorOr(palette.foregroundHex, Color.White),
        parseColorOr(palette.glowHex, Color.White), flagged)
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
        text, color = color, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 4.dp),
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
