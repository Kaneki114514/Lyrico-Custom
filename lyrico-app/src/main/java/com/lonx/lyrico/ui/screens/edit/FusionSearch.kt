package com.lonx.lyrico.ui.screens.edit

import com.lonx.lyrico.ui.components.GlassHeader
import com.lonx.lyrico.ui.components.workbenchGlass
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import com.lonx.lyrico.domain.ttmlstudio.TtmlPreviewLine
import com.lonx.lyrico.ui.components.WorkbenchTabs
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.text.style.TextOverflow
import com.lonx.lyrico.domain.ttmlstudio.StudioDraft
import com.lonx.lyrico.domain.ttmlstudio.TtmlDomEditor
import com.lonx.lyrico.domain.ttmlstudio.JapaneseScript
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.lonx.lyrico.domain.ttmlstudio.StudioCache
import com.lonx.lyrico.domain.ttmlstudio.StudioWork
import com.lonx.lyrico.domain.ttmlstudio.FusionSession
import com.lonx.lyrico.data.lyrics.FusionOrder
import com.lonx.lyrico.data.plugin.PluginSourceType
import com.lonx.lyrico.data.song.search.SearchSource
import com.lonx.lyrico.data.song.search.SongSearchResult
import com.lonx.lyrico.domain.ttmlstudio.LyricFusion
import com.lonx.lyrico.domain.ttmlstudio.FusionCandidates
import com.lonx.lyrico.domain.ttmlstudio.FusionHit as Hit
import com.lonx.lyrico.domain.ttmlstudio.StudioTracks
import com.lonx.lyrico.plugin.source.*
import com.lonx.lyrico.ui.components.button.PillButton
import com.lonx.lyrico.ui.screens.search.usesSongSearchForLyricsCandidates
import com.lonx.lyrico.ui.theme.isDarkTheme
import kotlinx.coroutines.*
import org.koin.compose.koinInject

private enum class Part(val label: String, val preferred: String) {
    Tags("歌曲数据", "com.applemusic.source"),
    Original("原文与时间轴", "com.applemusic.source"),
    Translation("翻译", "com.qqmusic.source")
}



private class Slot(val part: Part, title: String, artist: String, initial: String?) {
    var name by mutableStateOf(title)
    var singer by mutableStateOf(artist)
    val query get() = name.trim() to singer.trim()
    var source by mutableStateOf(initial)
    var hits by mutableStateOf<List<Hit>>(emptyList())
    var selected by mutableStateOf<Hit?>(null)
    var enabled by mutableStateOf(initial != null)
    var status by mutableStateOf("")
    var busy by mutableStateOf(false)
    var region by mutableStateOf<String?>(null)
    var page by mutableStateOf(1)
    var all by mutableStateOf(part == Part.Tags && initial != null)
    var job: Job? = null
    var local by mutableStateOf(false)
    var customized = false
    fun toggle(hit: Hit) {
        selected = if (selected == hit) null else hit
        status = ""
    }
    fun reset() {
        job?.cancel()
        selected = null
        hits = emptyList()
        status = ""
        busy = false
    }
}

@Composable
internal fun FusionDefaults() {
    val provider: SearchSourceProvider = koinInject()
    val metadata by remember(provider) { provider.observeSources(PluginSourceType.METADATA) }.collectAsState(emptyList())
    val lyrics by remember(provider) { provider.observeSources(PluginSourceType.LYRICS) }.collectAsState(emptyList())
    val prefs = FusionOrder(LocalContext.current)
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Part.entries.forEach { part ->
            val options = if (part == Part.Tags) metadata else lyrics
            var order by remember(part) { mutableStateOf(prefs.read(part.name, part.preferred)) }
            val names = options.associate { it.id to it.name }
            var expanded by remember(part) { mutableStateOf(false) }
            fun save(next: List<String>) {
                prefs.write(part.name, next)
                order = next
            }
            val summary = order.joinToString(" → ") { names[it] ?: "不可用" }.ifEmpty { "关闭" }
            PillButton("${part.label} · $summary", { expanded = !expanded }, Modifier.fillMaxWidth())
            AnimatedVisibility(visible = expanded) {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("点按来源设为首选", color = com.lonx.lyrico.ui.components.Workbench.ink.copy(alpha = .72f))
                    order.forEachIndexed { i, id ->
                        Row(Modifier.fillMaxWidth()) {
                            PillButton("${i + 1}  ${names[id] ?: id}", {
                                save(listOf(id) + (order - id))
                            }, Modifier.weight(1f), enabled = i > 0)
                            PillButton("移除", { save(order - id) })
                        }
                    }
                    Column(Modifier.fillMaxWidth()) {
                        options.filterNot { it.id in order }.forEach { source ->
                            PillButton("＋ ${source.name}", { save(order + source.id) })
                        }
                    }
                    PillButton("恢复默认", { save(listOf(part.preferred)) })
                }
            }
        }
    }
}

@Composable
internal fun FusionSearch(
    title: String, artist: String, local: String, metadata: List<SearchSource>, lyrics: List<SearchSource>,
    tracks: StudioTracks, coverBytes: ByteArray?,
    tagsOnly: Boolean, dismiss: () -> Unit, apply: (SongSearchResult?, String?, Boolean, String, String?) -> Unit,
) {
    val prefs = FusionOrder(LocalContext.current)
    val scope = androidx.compose.runtime.key(title, artist, tracks, tagsOnly) { rememberCoroutineScope() }
    fun options(part: Part) = if (part == Part.Tags) metadata else lyrics
    val slots = remember(title, artist, tracks, tagsOnly) {
        Part.entries.map { part ->
            val order = prefs.read(part.name, part.preferred)
            Slot(part, title, artist, order.firstOrNull().takeIf { tagsOnly == (part == Part.Tags) && (part != Part.Translation || tracks.translated) })
        }
    }
    val main = slots[1]
    val right = slots[2]
    var together by remember(slots) { mutableStateOf(!tagsOnly && tracks.translated && main.enabled &&
        right.enabled && main.source == right.source) }
    var active by remember(slots) { mutableStateOf(if (tagsOnly) slots[0] else main) }
    val cache = remember(title, artist, tracks, tagsOnly) { StudioCache<Triple<String, String, String>, List<Hit>>(16) }
    fun search(slot: Slot, automatic: Boolean = false, page: Int = 1) {
        slot.page = page
        val region = slot.region
        slot.reset()
        val (queryTitle, queryArtist) = slot.query
        val keyword = "$queryTitle $queryArtist".trim().takeIf { it.isNotEmpty() } ?: return
        val ids = if (slot.all) options(slot.part).map { it.id } else if (automatic) prefs.read(slot.part.name, slot.part.preferred) else listOfNotNull(slot.source)
        val chain = ids.mapNotNull { id -> options(slot.part).firstOrNull { it.id == id } }
        if (chain.isEmpty()) {
            slot.status = "没有启用的首选插件，请选择来源或关闭此项"
            return
        }
        slot.busy = true
        slot.job = scope.launch {
            try {
                val issues = mutableListOf<String>()
                var fallback: Pair<String, List<Hit>>? = null
                suspend fun request(source: SearchSource): Result<List<Hit>> {
                    val role = if (tagsOnly) Part.Tags else Part.Original
                    val key = Triple("$role/${source.id}/$region/$page", queryTitle, queryArtist)
                    return runCatching {
                        cache.get(key, { it.isNotEmpty() }) {
                            withTimeout(26000L) {
                                FusionCandidates.search(source, keyword, queryTitle, queryArtist, region, page,
                                    tagsOnly || source.id == APPLE || source.capabilities.usesSongSearchForLyricsCandidates(),
                                    translation = false)
                            }
                        }
                    }
                }
                if (slot.all) {
                    val hits = chain.map { source -> async { request(source).getOrNull().orEmpty() } }
                        .awaitAll().flatten().sortedByDescending { FusionCandidates.sameSong(it.song, queryTitle, queryArtist) }
                    ensureActive()
                    slot.hits = hits
                    if (tagsOnly) slot.selected = FusionCandidates.select(hits, queryTitle, queryArtist)
                    slot.status = when {
                        hits.isEmpty() -> "没有可用结果，请调整关键词"
                        tagsOnly && slot.selected == null -> "请选择对应版本"
                        else -> ""
                    }
                    return@launch
                }
                for (source in chain) {
                    ensureActive()
                    slot.source = source.id
                    val response = request(source)
                    ensureActive()
                    val hits = response.getOrNull().orEmpty()
                    if (hits.isEmpty()) {
                        val reason = when (response.exceptionOrNull()) {
                            null -> "无结果"
                            is TimeoutCancellationException -> "超时"
                            else -> "请求失败"
                        }
                        issues += "${source.name} $reason"
                        slot.status = issues.joinToString(" · ")
                        continue
                    }
                    if (automatic && slot.part == Part.Translation && hits.none {
                            FusionCandidates.sameSong(it.song, queryTitle, queryArtist)
                        }) {
                        if (fallback == null) fallback = source.id to hits
                        continue
                    }
                    slot.hits = hits
                    slot.status = ""
                    if (queryTitle.isNotBlank() && queryArtist.isNotBlank()) {
                        if (tagsOnly) slot.selected = FusionCandidates.select(hits, queryTitle, queryArtist)
                    }
                    if (tagsOnly && slot.selected == null) slot.status = "请选择对应版本"
                    break
                }
                if (slot.hits.isEmpty()) fallback?.let { (id, alternatives) ->
                    slot.source = id
                    slot.hits = alternatives
                    slot.status = "未找到完全匹配的版本，请核对歌手"
                }
            } finally {
                if (isActive) slot.busy = false
            }
        }
    }
    // An explicit query starts both searches. Preserve a hand-edited alias or a
    // selected version on the other side. Shared plugin queries use the same cache.
    fun searchPair(slot: Slot) {
        search(slot)
        if (tagsOnly || together) return
        val peer = if (slot === main) right else main
        if (!peer.enabled || peer.selected != null || peer.customized || peer.local) return
        if (peer.query == slot.query && (peer.busy || peer.hits.isNotEmpty())) return
        peer.name = slot.name
        peer.singer = slot.singer
        search(peer)
    }
    LaunchedEffect(slots, metadata.map { it.id }, lyrics.map { it.id }) {
        slots.filter { it.enabled && !(it === right && together) && !it.busy && it.hits.isEmpty() && options(it.part).isNotEmpty() }
            .forEach { search(it, automatic = true) }
    }
    val picked = slots[0].selected?.song
    val fields = remember(picked) { picked?.normalizedFields().orEmpty() - "lyrics" }
    // Field choices follow field IDs across versions, even when one source lacks a field.
    val choicesByField = remember(slots) { mutableStateMapOf<String, Boolean>() }
    var defaultAll by remember(slots) { mutableStateOf<Boolean?>(null) }
    val chosen = fields.keys.filterTo(linkedSetOf<String>()) { choicesByField[it] ?: defaultAll ?: (it != "cover_url") }
    fun toggleField(field: String) { choicesByField[field] = field !in chosen }
    fun toggleAll() {
        defaultAll = chosen.size != fields.size
        choicesByField.clear()
    }
    var choosingFields by remember { mutableStateOf(false) }
    val tag = picked?.takeIf { tagsOnly }?.copy(title = "", artist = "", album = "", date = "", trackNumber = "", picUrl = "",
        fields = fields.filterKeys { it in chosen })
    val original = main.selected.takeIf { main.enabled }
    val follow = together && main.enabled
    val translation = if (follow) original else right.selected.takeIf { right.enabled }
    val useLocal = !tagsOnly && main.local && local.isNotBlank()
    val hasOriginal = original != null || useLocal
    val same = original != null && translation != null && FusionCandidates.sameVersion(original, translation)
    val canAddCredits = !same && original?.song?.pluginId == APPLE && translation?.song?.pluginId == FusionCandidates.QQ
    var keepCredits by remember(title, artist) { mutableStateOf(true) }
    val credits = canAddCredits && keepCredits
    val session = remember(lyrics.map { it.id }, title, artist) { FusionSession(lyrics) }
    val mainHit = if (same && original?.payload == null && translation?.payload != null) translation else original
    val left = rememberVersion(session, mainHit, if (useLocal) local else "", title, artist, tracks.roman)
    val other = rememberVersion(session, translation.takeUnless { same }, "", title, artist, tracks.roman)
    val rightVersion = if (same) left.version else other.version
    val onlyTranslation = !hasOriginal && translation != null
    val primaryName = original?.song?.pluginName ?: if (useLocal) "本地" else "未选择"
    val donorName = translation?.song?.pluginName ?: "未选择"
    val summary = if (tagsOnly) tag?.pluginName.orEmpty() else listOfNotNull(
        if (hasOriginal) "原文 · $primaryName" else null,
        translation?.let { "翻译 · $donorName" }
    ).joinToString("    ")

    val selection = remember(session, original, translation, useLocal, credits, local, tracks) { Any() }
    var assigned by remember(selection) { mutableStateOf<Map<Int, Int>>(emptyMap()) }
    var edits by remember(selection) { mutableStateOf<Map<Int, String>>(emptyMap()) }
    var corrected by remember(selection) { mutableStateOf<Map<String, LyricFusion.Correction>>(emptyMap()) }
    var pendingLine by remember(selection) { mutableStateOf<Int?>(null) }
    var gaps by remember(selection) { mutableStateOf(false) }
    var editIndex by remember(selection) { mutableStateOf<Int?>(null) }
    var versions by remember(slots) { mutableStateOf<Slot?>(null) }
    val primary = left.version
    val instant = when {
        same -> primary?.full
        hasOriginal -> primary?.original
        else -> null
    }
    val align = primary != null && rightVersion != null && (rightVersion.translated || credits) && !same
    val renderKey = remember(selection, primary, rightVersion, assigned, edits) { Any() }
    var failed by remember(renderKey) { mutableStateOf(false) }
    var problem by remember(renderKey) { mutableStateOf("") }
    var preview by remember(renderKey) { mutableStateOf(instant?.let { LyricFusion.Preview(it.xml, it.lines, emptyList()) }) }
    var processing by remember(renderKey) { mutableStateOf(align || onlyTranslation && rightVersion?.translated == true) }
    LaunchedEffect(renderKey) {
        if (!processing) return@LaunchedEffect
        try {
            val plan = if (onlyTranslation) StudioWork.compute { requireNotNull(rightVersion).translation }
                else session.combine(requireNotNull(primary), requireNotNull(rightVersion), title, artist, credits)
            val prepared = StudioWork.compute { plan.applyEdits(assigned, edits, corrected) }
            currentCoroutineContext().ensureActive()
            problem = plan.notice
            preview = prepared
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            failed = true
            problem = e.message ?: "暂时无法读取歌词"
        } finally {
            if (currentCoroutineContext().isActive) processing = false
        }
    }
    val loading = left.loading || other.loading || processing
    val result = preview
    val noTranslation = translation != null && rightVersion?.translated == false
    val warning = listOfNotNull(left.error, other.error, if (noTranslation)
        "该版本没有可用译文" else null, problem.takeIf { it.isNotBlank() }).joinToString(" · ")
    // Use the selected projection for preview and apply. Never apply the
    // intermediate original while a newly selected translation is loading.
    val outputOnly = tracks.translationOnly && hasOriginal && translation != null && !noTranslation
    var draftXml by remember(result, loading, outputOnly) {
        mutableStateOf(result?.xml?.takeUnless { loading || outputOnly })
    }
    LaunchedEffect(result, loading, outputOnly) {
        if (result == null || loading || !outputOnly) return@LaunchedEffect
        try {
            draftXml = StudioWork.compute { tracks.output(result.xml) }
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            problem = e.message ?: "歌词输出失败"
        }
    }
    val valid = if (tagsOnly) tag != null && chosen.isNotEmpty() else !draftXml.isNullOrBlank() &&
        !loading && !failed && left.error == null && other.error == null && (!noTranslation || same || credits)
    val showReview = hasOriginal && translation != null && !loading && !noTranslation && !failed && other.error == null
    val missing = remember(result, title, artist, showReview) {
        if (!showReview || result == null) emptyList() else result.lines.indices.filter { i ->
            val line = result.lines[i]
            line.translation.isNullOrBlank() && !line.lineKey.startsWith("QQCredit") &&
                !TtmlDomEditor.isNonSungLine(line.original, title, artist, i) &&
                (JapaneseScript.containsHan(line.original) || JapaneseScript.containsKana(line.original))
        }
    }
    val showingGaps = showReview && gaps && missing.isNotEmpty()
    val repair = result?.review?.firstOrNull { it.index == pendingLine }
    if (result != null && repair != null) TranslationRepair(repair, result.lines, primaryName, donorName, { pendingLine = null }) { dest, text ->
        assigned = assigned + (repair.index to dest)
        if (dest != LyricFusion.SKIP) {
            edits = edits + (repair.index to text)
        }
        pendingLine = null
    }
    val dark = isDarkTheme
    val accent = com.lonx.lyrico.ui.components.Workbench.accent
    val background = com.lonx.lyrico.ui.components.Workbench.background
    val scheme = if (dark) darkColorScheme() else lightColorScheme()
    Dialog(onDismissRequest = dismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        MaterialTheme(colorScheme = scheme.copy(
            surface = background, primary = androidx.compose.ui.graphics.lerp(accent, scheme.onSurface, .23f),
            secondaryContainer = androidx.compose.ui.graphics.lerp(background, accent, .2f),
            surfaceVariant = androidx.compose.ui.graphics.lerp(background, scheme.onSurface, .065f)
        )) {
            Surface(Modifier.fillMaxSize()) {
                Column(Modifier.safeDrawingPadding().imePadding().padding(14.dp)) {
                    val focusManager = LocalFocusManager.current
                    val slot = active
                    val choices = options(slot.part)
                    fun link(value: Boolean) {
                        if (value) {
                            if (slot === right && (right.selected != null || main.selected == null && right.hits.isNotEmpty())) {
                                main.reset()
                                main.enabled = true
                                main.local = false
                                main.customized = right.customized
                                main.name = right.name
                                main.singer = right.singer
                                main.all = right.all
                                main.source = right.source
                                main.region = right.region
                                main.page = right.page
                                main.hits = right.hits
                                main.selected = right.selected
                            }
                            right.job?.cancel()
                            right.busy = false
                            if (slot === right) right.selected = null
                            active = main
                        } else {
                            if (right.hits.isEmpty() && right.enabled) search(right)
                        }
                        together = value
                    }
                    fun choose(id: String?, all: Boolean = false) {
                        if (slot.enabled && slot.all == all && slot.source == id && slot.hits.isNotEmpty()) return
                        slot.reset()
                        slot.enabled = id != null || all
                        slot.local = !slot.enabled && slot === main && local.isNotBlank()
                        slot.region = null
                        slot.all = all
                        slot.source = id
                        if (!slot.enabled) {
                            if (together) link(false)
                            together = false
                            return
                        }
                        search(slot)
                    }
                    key(slot) {
                        val list = rememberLazyListState()
                        val sources = rememberLazyListState()
                        LaunchedEffect(slot.source, slot.all, choices) {
                            val at = choices.indexOfFirst { it.id == slot.source }
                            if (at >= 0 && !slot.all) sources.scrollToItem(at + 1)
                        }
                        GlassHeader(Modifier.weight(1f).fillMaxWidth(), header = {
                            Row(Modifier.fillMaxWidth().workbenchGlass(24.dp), verticalAlignment = Alignment.CenterVertically) {
                                TextButton(onClick = dismiss) { Text("取消") }
                                Text(if (tagsOnly) "搜索歌曲数据" else "搜索歌词", Modifier.weight(1f),
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                    style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                TextButton(onClick = { focusManager.clearFocus(); searchPair(slot) },
                                    enabled = slot.enabled && !slot.busy && (slot.name.isNotBlank() || slot.singer.isNotBlank())) {
                                    Text("搜索", fontWeight = FontWeight.SemiBold)
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                    if (!tagsOnly && tracks.translated && !together) {
                        WorkbenchTabs(
                            listOf("原文 · $primaryName", "翻译 · $donorName"),
                            if (active === main) 0 else 1,
                            onSelect = { index ->
                                focusManager.clearFocus()
                                active = if (index == 0) main else right
                            }
                        )
                    }
                            LazyRow(Modifier.fillMaxWidth().workbenchGlass(24.dp), state = sources,
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                item { SourceChip("全部", slot.all) { choose(null, true) } }
                                items(choices) { source ->
                                    SourceChip(source.name, slot.enabled && !slot.all && slot.source == source.id) { choose(source.id) }
                                }
                                if (!tagsOnly && (slot !== main || local.isNotBlank())) item {
                                    SourceChip(if (slot === main) "本地原文" else "不翻译",
                                        !slot.enabled && (slot !== main || main.local)) { choose(null) }
                                }
                            }
                        }) { headerHeight ->
                        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = headerHeight + 6.dp),
                            state = list, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            item {
                                if (!tagsOnly && tracks.translated && main.enabled) {
                                    Row(Modifier.fillMaxWidth().clickable { link(!together) }.heightIn(min = 48.dp),
                                        verticalAlignment = Alignment.CenterVertically) {
                                        Text(if (together) "同一版本 · 原文和翻译" else "原文和翻译用同一版本", Modifier.weight(1f))
                                        Switch(together, null)
                                    }
                                }
                                if (slot.enabled) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        QueryField(slot.name, "歌名", Modifier.weight(1.2f)) {
                                            slot.reset()
                                            slot.customized = true
                                            slot.name = it
                                        }
                                        QueryField(slot.singer, "歌手", Modifier.weight(1f)) {
                                            slot.reset()
                                            slot.customized = true
                                            slot.singer = it
                                        }
                                    }
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                        val regions = choices.firstOrNull { it.id == slot.source }?.storefronts().orEmpty()
                                        if (regions.isNotEmpty()) Box {
                                            var open by remember { mutableStateOf(false) }
                                            TextButton({ open = true }) { Text(slot.region?.uppercase() ?: "自动跨区 ▾") }
                                            DropdownMenu(open, { open = false }) {
                                                (listOf<String?>(null) + regions).forEach { region ->
                                                    DropdownMenuItem({ Text(region?.uppercase() ?: "自动跨区") }, {
                                                        open = false
                                                        slot.region = region
                                                        search(slot)
                                                    })
                                                }
                                            }
                                        }
                                        if (slot.hits.isNotEmpty()) TextButton({ versions = slot }) { Text("全部版本 (${slot.hits.size})") }
                                    }
                                    if (slot.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                                    if (slot.status.isNotBlank()) Text(slot.status, style = MaterialTheme.typography.bodySmall)
                                    if (!slot.busy && slot.region == "jp" && slot.hits.isEmpty() && slot.status.isNotBlank()) {
                                        TextButton({ slot.region = null; search(slot) }) { Text("日区未命中，改用自动跨区") }
                                    }
                                }
                            }
                            if (slot.hits.isNotEmpty()) item {
                                val state = androidx.compose.foundation.lazy.rememberLazyListState()
                                LaunchedEffect(slot.hits, slot.selected) {
                                    val index = slot.hits.indexOfFirst { it == slot.selected }
                                    if (index >= 0) state.animateScrollToItem(index)
                                }
                                LazyRow(Modifier.fillMaxWidth(), state = state, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    items(slot.hits) { hit ->
                                        VersionCard(hit, slot.selected == hit, Modifier.fillParentMaxWidth(.82f)) {
                                            focusManager.clearFocus()
                                            slot.toggle(hit)
                                        }
                                    }
                                }
                            }
                            if (tagsOnly && picked != null) {
                                item { FieldHeader(chosen.size, fields.size, ::toggleAll) }
                                items(fields.keys.toList(), key = { "field-$it" }) { field ->
                                    TagRow(field, fields.getValue(field), field in chosen) { toggleField(field) }
                                }
                            }
                            if (canAddCredits) item {
                                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { keepCredits = !keepCredits },
                                    verticalAlignment = Alignment.CenterVertically) {
                                    Text("保留 QQ 音乐片头署名", Modifier.weight(1f))
                                    Switch(keepCredits, null)
                                }
                            }
                            if (loading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                            if (warning.isNotBlank()) item {
                                Text(warning, style = MaterialTheme.typography.bodySmall)
                                if (!loading && !tagsOnly && !same) {
                                    if (primary != null && (failed || noTranslation || other.error != null)) {
                                        TextButton({ right.reset(); right.enabled = false; active = main }) {
                                            Text("仅使用原文")
                                        }
                                    }
                                    if (rightVersion?.translated == true && (failed || left.error != null)) {
                                        TextButton({
                                            main.reset()
                                            main.local = false
                                            main.enabled = false
                                            active = right
                                        }) { Text("仅使用译文") }
                                    }
                                }
                            }
                            if (result != null) {
                                if (result.review.isNotEmpty()) {
                                    item { Text("待匹配 · ${result.review.size}", style = MaterialTheme.typography.titleSmall) }
                                    items(result.review, key = { "issue-${it.index}" }) { issue ->
                                        Surface(
                                            onClick = { pendingLine = issue.index }, enabled = !loading,
                                            modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
                                            color = MaterialTheme.colorScheme.surfaceVariant
                                        ) {
                                            Column(Modifier.padding(12.dp)) {
                                                Text(issue.description.substringBefore("\n"))
                                                Text(issue.description.substringAfter("\n"),
                                                    color = MaterialTheme.colorScheme.primary)
                                            }
                                        }
                                    }
                                }
                                if (assigned.isNotEmpty()) item {
                                    TextButton({
                                        assigned = emptyMap()
                                        edits = emptyMap()
                                        corrected = corrected.mapValues { it.value.copy(included = emptySet()) }
                                        pendingLine = null
                                    }, enabled = !loading) { Text("撤销手动匹配") }
                                }
                                item("preview-title") {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text(if (onlyTranslation) "仅译文" else if (translation == null) "仅原文" else "歌词预览",
                                            Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                                        if (showReview && missing.isNotEmpty()) {
                                            FilterChip(!showingGaps, { gaps = false }, { Text("全部 ${result.lines.size}") })
                                            FilterChip(showingGaps, { gaps = true }, { Text("待补译 ${missing.size}") })
                                        } else Text("${result.lines.size} 行")
                                    }
                                }
                                items(if (showingGaps) missing else result.lines.indices.toList(),
                                    key = { "lyric-$it" }) { i ->
                                    PreviewRow(result.lines[i], i, onlyTranslation, showReview || onlyTranslation && !loading) {
                                        val previous = result.lines.getOrNull(i - 1)
                                        editIndex = if (result.lines[i].translation.isNullOrBlank() && previous != null &&
                                            !previous.translation.isNullOrBlank() &&
                                            !TtmlDomEditor.isNonSungLine(previous.original, title, artist, i - 1)) i - 1 else i
                                    }
                                }
                            }
                        }
                    }
                    }
                    if (outputOnly) Text("按歌词设置优先写入译文", style = MaterialTheme.typography.labelSmall)
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (tagsOnly && picked != null) PillButton("选字段  ${chosen.size}/${fields.size}", {
                            choosingFields = true
                        }, Modifier.weight(1f), style = com.lonx.lyrico.ui.components.button.PillButtonDefaults.style(
                            com.lonx.lyrico.ui.components.button.PillButtonSize.Large))
                        PillButton("应用到草稿", { apply(tag, draftXml, false, summary, null) },
                            Modifier.weight(1f), enabled = valid, selected = true,
                            style = com.lonx.lyrico.ui.components.button.PillButtonDefaults.style(
                                com.lonx.lyrico.ui.components.button.PillButtonSize.Large))
                    }
                    if (choosingFields && picked != null) FieldsSheet(fields, chosen, ::toggleField, ::toggleAll) {
                        choosingFields = false
                    }
                    versions?.let { side ->
                        Dialog({ versions = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
                            Surface(Modifier.fillMaxSize()) {
                                Column(Modifier.safeDrawingPadding().padding(14.dp)) {
                                    Text("选择版本 · ${side.hits.size}", style = MaterialTheme.typography.titleLarge)
                                    LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        items(side.hits) { hit ->
                                            VersionCard(hit, side.selected == hit, Modifier.fillMaxWidth()) {
                                                side.toggle(hit)
                                                versions = null
                                            }
                                        }
                                    }
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        TextButton({ search(side, page = side.page-1) }, enabled = side.page > 1 && !side.busy) { Text("上一页") }
                                        Button({ versions = null }) { Text("完成") }
                                        TextButton({ search(side, page = side.page+1) }, enabled = !side.busy && side.hits.size >= 20) { Text("下一页") }
                                    }
                                }
                            }
                        }
                    }
                    if (result != null) editIndex?.let { start ->
                        EditTranslation(result, start, onlyTranslation, { editIndex = null }) { next ->
                            if (!onlyTranslation && align) {
                                val changed = next.lines.indices.filter { i ->
                                    result.lines[i].translation != next.lines[i].translation
                                }.associate { i -> next.lines[i].lineKey to LyricFusion.Correction(
                                    next.lines[i].translation.orEmpty(), assigned.filterValues { it == i }.keys.toSet()
                                ) }
                                corrected = corrected + changed
                            }
                            preview = next
                            editIndex = null
                        }
                    }
                }
            }
        }
    }
}

private val fieldTitles = mapOf("title" to "歌名", "artist" to "歌手", "album" to "专辑",
    "album_artist" to "专辑歌手", "track_number" to "音轨序号", "disc_number" to "碟片序号",
    "date" to "发行日期", "year" to "年份", "genre" to "流派", "composer" to "作曲",
    "lyricist" to "作词", "arranger" to "编曲", "copyright" to "版权", "label" to "唱片公司",
    "language" to "语言", "comment" to "备注", "cover_url" to "封面", "track_total" to "音轨总数", "disc_total" to "碟片总数")

@Composable
private fun VersionCard(hit: Hit, selected: Boolean, modifier: Modifier, choose: () -> Unit) {
    val song = hit.song
    val seconds = song.duration / 1000
    Surface(modifier.clickable(onClick = choose), shape = MaterialTheme.shapes.large,
        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceVariant) {
        Column(Modifier.padding(12.dp)) {
            Text((if (selected) "✓  " else "") + song.title.ifBlank { "未提供歌名" },
                style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(song.artist, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(listOf(song.pluginName, song.internal[REGION_KEY]?.uppercase().orEmpty(), song.album, song.date,
                if (seconds > 0) "%d:%02d".format(seconds / 60, seconds % 60) else "")
                .filter { it.isNotBlank() }.joinToString(" · "), style = MaterialTheme.typography.bodySmall,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun EditTranslation(result: LyricFusion.Preview, start: Int, onlyTranslation: Boolean, dismiss: () -> Unit,
                            update: (LyricFusion.Preview) -> Unit) {
    val lines = result.lines
    val scope = rememberCoroutineScope()
    val first = lines[start]
    val second = lines.getOrNull(start+1).takeUnless { onlyTranslation }
    var left by remember(start) { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(if (onlyTranslation) first.original else first.translation.orEmpty())) }
    var right by remember(start) { mutableStateOf(second?.translation.orEmpty()) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(onDismissRequest = { if (!saving) dismiss() }, title = { Text("调整译文") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            if (!onlyTranslation) Text(first.original)
            OutlinedTextField(left, { left = it }, enabled = !saving, modifier = Modifier.fillMaxWidth())
            if (second != null) {
                val cut = left.selection.start
                TextButton({
                    right = left.text.drop(cut).trimStart()
                    left = androidx.compose.ui.text.input.TextFieldValue(left.text.take(cut).trimEnd())
                }, enabled = !saving && right.isBlank() && cut in 1 until left.text.length) {
                    Text("从光标处拆到下一句")
                }
                Text(second.original)
                OutlinedTextField(right, { right = it }, enabled = !saving, modifier = Modifier.fillMaxWidth())
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }, confirmButton = {
        TextButton({
            saving = true
            val values = listOf(left.text.trim(), right.trim())
            scope.launch {
                try {
                    val next = StudioWork.compute {
                        val rows = lines.toMutableList()
                        var xml = result.xml
                        if (onlyTranslation) {
                            require(values.first().isNotBlank()) { "译文不能为空" }
                            xml = StudioDraft.edit(xml, first, values.first(), "")
                            return@compute result.copy(xml = xml, lines = StudioDraft.displayLines(xml))
                        }
                        for ((offset, value) in values.withIndex()) {
                            val i = start + offset
                            val row = rows.getOrNull(i) ?: continue
                            if (row.translation.orEmpty() == value) continue
                            xml = StudioDraft.edit(xml, row, row.original, value)
                            rows[i] = row.copy(translation = value.takeIf(String::isNotBlank))
                        }
                        result.copy(xml = xml, lines = rows)
                    }
                    update(next)
                } catch (e: Exception) {
                    currentCoroutineContext().ensureActive()
                    error = e.message ?: "无法调整此译轨"
                } finally { saving = false }
            }
        }, enabled = !saving) { Text("保存") }
    }, dismissButton = { TextButton({ dismiss() }, enabled = !saving) { Text("取消") } })
}

private data class SourceLoad(val version: FusionSession.Version? = null,
                              val loading: Boolean = false, val error: String? = null)

@Composable
private fun rememberVersion(session: FusionSession, hit: Hit?, local: String, title: String,
                            artist: String, roman: Boolean): SourceLoad {
    val requested = hit != null || local.isNotBlank()
    var state by remember(session, hit, local, title, artist, roman) { mutableStateOf(SourceLoad(loading = requested)) }
    LaunchedEffect(session, hit, local, title, artist, roman) {
        if (!requested) return@LaunchedEffect
        state = try {
            val ready = session.version(hit, local, title, artist, roman)
            currentCoroutineContext().ensureActive()
            SourceLoad(ready)
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            SourceLoad(error = if (e is TimeoutCancellationException) "歌词获取超时，请重选版本"
                else e.message ?: "获取歌词失败，请重选版本")
        }
    }
    return state
}

@Composable
private fun PreviewRow(line: TtmlPreviewLine, index: Int, translatedOnly: Boolean, editable: Boolean, edit: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), color = colors.surfaceVariant) {
        Box(Modifier.clickable(enabled = editable, onClickLabel = "编辑第 ${index + 1} 行", onClick = edit)) {
            StyledDraftLine(line, if (translatedOnly) colors.primary else colors.onSurface,
                colored = true, number = index + 1)
        }
    }
}

@Composable
private fun FieldHeader(count: Int, total: Int, toggleAll: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("写入字段  $count / $total", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        TextButton(toggleAll, enabled = total > 0) { Text(if (count == total) "取消全选" else "全选") }
    }
}

@Composable
private fun TagRow(field: String, value: String, checked: Boolean, toggle: () -> Unit) {
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
        color = if (checked) MaterialTheme.colorScheme.secondaryContainer.copy(alpha = .45f)
            else MaterialTheme.colorScheme.surfaceVariant) {
        Row(Modifier.fillMaxWidth().clickable(onClick = toggle).heightIn(min = 54.dp)
            .padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked, null)
            Text(fieldTitles[field] ?: field, Modifier.padding(horizontal = 10.dp).widthIn(max = 100.dp),
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(if (field == "cover_url") android.net.Uri.parse(value).host ?: "专辑封面" else value,
                Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FieldsSheet(fields: Map<String, String>, chosen: Set<String>, toggle: (String) -> Unit,
                        toggleAll: () -> Unit, dismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = dismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).navigationBarsPadding().padding(bottom = 12.dp)) {
            FieldHeader(chosen.size, fields.size, toggleAll)
            LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(fields.keys.toList().chunked(3)) { group ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        group.forEach { field ->
                            val checked = field in chosen
                            Surface(Modifier.weight(1f), shape = RoundedCornerShape(16.dp),
                                color = if (checked) MaterialTheme.colorScheme.secondaryContainer
                                    else MaterialTheme.colorScheme.surfaceVariant) {
                                Column(Modifier.clickable { toggle(field) }.heightIn(min = 64.dp).padding(9.dp)) {
                                    Text((if (checked) "✓ " else "") + (fieldTitles[field] ?: field),
                                        style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                                    val value = fields.getValue(field)
                                    Text(if (field == "cover_url") android.net.Uri.parse(value).host ?: "封面" else value,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                        repeat(3 - group.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
            Button(dismiss, Modifier.fillMaxWidth().padding(top = 12.dp).heightIn(min = 48.dp)) { Text("完成选择") }
        }
    }
}


@Composable
private fun QueryField(value: String, label: String, modifier: Modifier, change: (String) -> Unit) {
    var focused by remember { mutableStateOf(false) }
    TextField(value, change, modifier.onFocusChanged { focused = it.isFocused },
        label = { Text(label) }, shape = RoundedCornerShape(18.dp), maxLines = 3,
        colors = TextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
            focusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
            unfocusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent),
        trailingIcon = if (focused && value.isNotEmpty()) {
            { IconButton(onClick = { change("") }, modifier = Modifier.semantics { contentDescription = "清空$label" }) {
                Text("×", style = MaterialTheme.typography.titleLarge)
            } }
        } else null)
}


@Composable
private fun SourceChip(label: String, selected: Boolean, choose: () -> Unit) {
    val color by androidx.compose.animation.animateColorAsState(
        if (selected) MaterialTheme.colorScheme.secondaryContainer else androidx.compose.ui.graphics.Color.Transparent,
        label = "source selection")
    Surface(selected = selected, onClick = choose, shape = RoundedCornerShape(24.dp), color = color) {
        Box(Modifier.heightIn(min = 40.dp).padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
            Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
        }
    }
}
