package com.lonx.lyrico.ui.screens.edit

import com.lonx.lyrico.ui.components.GlassAction
import com.lonx.lyrico.ui.components.Workbench
import com.lonx.lyrico.ui.components.icons.LucideIcons
import com.lonx.lyrico.ui.components.sheet.ActionBottomSheet
import com.lonx.lyrico.domain.ttmlstudio.StudioAssembly
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.sp
import androidx.compose.animation.animateContentSize
import androidx.compose.ui.draw.blur
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.selection.selectable
import com.lonx.lyrico.ui.components.image.PreviewableImage
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.draw.clip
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
import com.lonx.lyrico.domain.ttmlstudio.StudioCache
import com.lonx.lyrico.domain.ttmlstudio.StudioWork
import com.lonx.lyrico.domain.ttmlstudio.FusionSession
import com.lonx.lyrico.data.lyrics.FusionOrder
import com.lonx.lyrico.data.plugin.PluginSourceType
import com.lonx.lyrico.data.song.search.SearchSource
import com.lonx.lyrico.data.song.search.SongSearchResult
import com.lonx.lyrico.domain.ttmlstudio.LyricFusion
import com.lonx.lyrico.domain.ttmlstudio.CatalogDetails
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



private class Slot(val part: Part, val title: String, val artist: String, val album: String, initial: String?) {
    var name by mutableStateOf(title)
    var singer by mutableStateOf(artist)
    var record by mutableStateOf(album)
    var manual = false
    val query get() = Triple(name.trim(), singer.trim(), record.trim())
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
        manual = true
        selected = if (selected == hit) null else hit
        status = ""
    }
    fun reset() {
        job?.cancel()
        manual = false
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
                    Text("来源顺序用于搜索和展示，点按移到首位", color = com.lonx.lyrico.ui.components.Workbench.ink.copy(alpha = .72f))
                    order.forEachIndexed { i, id ->
                        Row(Modifier.fillMaxWidth()) {
                            PillButton("${i + 1}  ${names[id] ?: id}", {
                                save(listOf(id) + (order - id))
                            }, Modifier.weight(1f), enabled = i > 0)
                            if (i > 0) PillButton("上移", {
                                save(order.toMutableList().apply { add(i - 1, removeAt(i)) })
                            })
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
    title: String, artist: String, album: String, local: String, metadata: List<SearchSource>, lyrics: List<SearchSource>,
    tracks: StudioTracks, coverBytes: ByteArray?,
    tagsOnly: Boolean, dismiss: () -> Unit, apply: (SongSearchResult?, String?, Boolean, String, String?) -> Unit,
) {
    val prefs = FusionOrder(LocalContext.current)
    val scope = androidx.compose.runtime.key(title, artist, album, tracks, tagsOnly) { rememberCoroutineScope() }
    val ordered = remember(metadata, lyrics) {
        Part.entries.associateWith { part ->
            val order = prefs.read(part.name, part.preferred)
            (if (part == Part.Tags) metadata else lyrics).distinctBy { it.id }.sortedBy {
                order.indexOf(it.id).takeIf { index -> index >= 0 } ?: Int.MAX_VALUE
            }
        }
    }
    fun options(part: Part) = ordered.getValue(part)
    val slots = remember(title, artist, album, tracks, tagsOnly) {
        Part.entries.map { part ->
            val order = prefs.read(part.name, part.preferred)
            Slot(part, title, artist, album, order.firstOrNull().takeIf { tagsOnly == (part == Part.Tags) && (part != Part.Translation || tracks.translated) })
        }
    }
    val main = slots[1]
    val right = slots[2]
    // A fresh search uses the complete selected version. Source preferences for
    // the second slot become relevant only after explicitly separating the tracks.
    var together by remember(slots) { mutableStateOf(!tagsOnly && tracks.translated && main.enabled) }
    var active by remember(slots) { mutableStateOf(if (tagsOnly) slots[0] else main) }
    val cache = remember(title, artist, album, tracks, tagsOnly) { StudioCache<Triple<String, String, String>, List<Hit>>(16) }
    fun search(slot: Slot, automatic: Boolean = false, page: Int = 1) {
        slot.page = page
        val region = slot.region
        slot.reset()
        val (queryTitle, queryArtist, queryAlbum) = slot.query
        val keyword = "$queryTitle $queryArtist".trim().ifBlank { queryAlbum }.takeIf { it.isNotEmpty() } ?: return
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
                            withTimeout(if (source.id == APPLE) 30000L else 26000L) {
                                FusionCandidates.search(source, keyword, queryTitle, queryArtist, region, page,
                                    tagsOnly || source.id == APPLE || source.capabilities.usesSongSearchForLyricsCandidates(),
                                    translation = false)
                            }
                        }.filter { queryAlbum.isBlank() || queryAlbum == album.trim() ||
                            it.song.album.contains(queryAlbum, ignoreCase = true) }
                            .sortedWith(compareByDescending<Hit> { FusionCandidates.rank(it.song, queryTitle, queryArtist) }
                                .thenByDescending { queryAlbum.isNotBlank() && it.song.album.equals(queryAlbum, true) })
                    }
                }
                if (slot.all) {
                    val groups = mutableMapOf<String, List<Hit>>()
                    coroutineScope {
                        chain.forEach { source ->
                            launch {
                                val response = request(source)
                                ensureActive()
                                if (response.isFailure) issues += source.name
                                groups[source.id] = response.getOrNull().orEmpty()
                                slot.hits = chain.flatMap { groups[it.id].orEmpty() }
                            }
                        }
                    }
                    ensureActive()
                    val failures = issues.joinToString("、")
                    val hits = slot.hits
                    if (tagsOnly && !slot.manual) slot.selected = FusionCandidates.select(hits, queryTitle, queryArtist, queryAlbum)
                    slot.status = when {
                        failures.isNotBlank() -> "$failures 请求失败，可切换到该来源重试"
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
        peer.record = slot.record
        search(peer)
    }
    LaunchedEffect(slots, metadata.map { it.id }, lyrics.map { it.id }) {
        slots.filter { it.enabled && !(it === right && together) && !it.busy && it.hits.isEmpty() && options(it.part).isNotEmpty() }
            .forEach { search(it, automatic = true) }
    }
    val picked = slots[0].selected?.song
    val detailCache = remember(slots, lyrics) { StudioCache<SongSearchResult, Map<String,String>>(12) }
    var details by remember(picked) { mutableStateOf<Map<String,String>?>(null) }
    val detailSource = lyrics.firstOrNull { it.id == picked?.pluginId }
    LaunchedEffect(picked, detailSource) {
        if (!tagsOnly || picked == null) return@LaunchedEffect
        delay(220)
        val extra = detailCache.get(picked, { it.isNotEmpty() }) { CatalogDetails.load(picked, detailSource) }
        ensureActive()
        details = extra
    }
    val basic = remember(picked) { picked?.normalizedFields().orEmpty() - "lyrics" }
    val fields = remember(basic, details) {
        details?.let { basic + it.filterKeys { field -> field !in basic } }.orEmpty()
    }
    // Field choices follow field IDs across versions, even when one source lacks a field.
    val choicesByField = remember(slots) { mutableStateMapOf<String, Boolean>() }
    var defaultAll by remember(slots) { mutableStateOf<Boolean?>(null) }
    val chosen = fields.keys.filterTo(linkedSetOf<String>()) { choicesByField[it] ?: defaultAll ?: (it != "cover_url") }
    fun toggleField(field: String) { choicesByField[field] = field !in chosen }
    fun toggleAll() {
        defaultAll = chosen.size != fields.size
        choicesByField.clear()
    }
    val tag = picked?.takeIf { tagsOnly }?.copy(title = "", artist = "", album = "", date = "", trackNumber = "", picUrl = "",
        fields = fields.filterKeys { it in chosen })
    val original = main.selected.takeIf { main.enabled }
    val follow = together && main.enabled
    val translation = if (follow) original else right.selected.takeIf { right.enabled }
    val useLocal = !tagsOnly && main.local && local.isNotBlank()
    val hasOriginal = original != null || useLocal
    val same = original != null && translation != null && (follow || FusionCandidates.sameVersion(original, translation))
    val canAddCredits = StudioAssembly.canAddCredits(hasOriginal, same, translation?.song?.pluginId)
    var keepCredits by remember(title, artist) { mutableStateOf(true) }
    val credits = canAddCredits && keepCredits
    val session = remember(lyrics.map { it.id }, title, artist) { FusionSession(lyrics) }
    val types = remember(session) { mutableStateMapOf<SongSearchResult, String>() }
    val appleHits = remember(active.hits) { active.hits.filter { it.song.pluginId == APPLE }.take(3) }
    LaunchedEffect(session, appleHits, tagsOnly) {
        if (!tagsOnly) for (hit in appleHits) {
            if (hit.song in types) continue
            delay(180)
            val payload = runCatching { session.load(hit, false) }.getOrNull()
            ensureActive()
            if (payload != null) types[hit.song] = payload.timingLabel()
        }
    }
    val mainHit = if (same && original?.payload == null && translation?.payload != null) translation else original
    LaunchedEffect(session, mainHit) {
        if (mainHit != null && mainHit.song.pluginId == APPLE && mainHit.song !in types) {
            val payload = runCatching { session.load(mainHit, false) }.getOrNull()
            ensureActive()
            if (payload != null) types[mainHit.song] = payload.timingLabel()
        }
    }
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
    val valid = if (tagsOnly) tag != null && details != null && !slots[0].busy && chosen.isNotEmpty() else !draftXml.isNullOrBlank() &&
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
    var finish by remember { mutableStateOf<(() -> Unit)?>(null) }
    fun close() {
        when {
            versions != null -> versions = null
            finish == null -> finish = dismiss
        }
    }
    ActionBottomSheet(show = finish == null, panelTint = background, onDismissRequest = { if (finish == null) finish = dismiss },
        onDismissFinished = { finish?.invoke() }, scrollContent = false) {
        MaterialTheme(colorScheme = scheme.copy(
            surface = background, primary = androidx.compose.ui.graphics.lerp(accent, scheme.onSurface, .23f),
            secondaryContainer = androidx.compose.ui.graphics.lerp(background, accent, .2f),
            surfaceVariant = androidx.compose.ui.graphics.lerp(background, scheme.onSurface, .065f)
        )) {
            Surface(Modifier.fillMaxWidth().height(LocalWindowInfo.current.containerDpSize.height * .81f)
                .imePadding().clip(RoundedCornerShape(22.dp)), color = background,
                contentColor = Workbench.ink) {
                Box(Modifier.fillMaxSize()) {
                    if (!tagsOnly && coverBytes != null) AsyncImage(
                        model = coverBytes, contentDescription = null, contentScale = ContentScale.Crop,
                        modifier = Modifier.matchParentSize().blur(38.dp)
                    )
                }
                Column(Modifier.fillMaxSize().background(background.copy(alpha = .74f))
                    .padding(horizontal = 10.dp, vertical = 5.dp)) {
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
                                main.record = right.record
                                main.all = right.all
                                main.source = right.source
                                main.region = right.region
                                main.page = right.page
                                main.hits = right.hits
                                main.selected = right.selected
                            }
                            right.job?.cancel()
                            right.busy = false
                            right.selected = null
                            active = main
                        } else {
                            if (right.enabled && !right.customized && right.selected == null && right.query != main.query) {
                                right.reset()
                                right.name = main.name
                                right.singer = main.singer
                                right.record = main.record
                            }
                            if (right.hits.isEmpty() && !right.busy && right.enabled) search(right)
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
                    val lists = slots.map { rememberLazyListState() }
                    val sourceLists = slots.map { rememberLazyListState() }
                    val list = lists[slot.part.ordinal]
                    LaunchedEffect(slot, slot.page, slot.source, slot.all, versions) {
                        if (versions == null && !tagsOnly) {
                            val target = if (slot.selected == null) 0 else 1
                            if (list.layoutInfo.visibleItemsInfo.isEmpty()) list.scrollToItem(target)
                            else list.animateScrollToItem(target)
                        }
                    }
                    val sources = sourceLists[slot.part.ordinal]
                    val versionsFor = versions
                    if (versionsFor != null) {
                        VersionsPane(versionsFor, types, !tagsOnly, { versions = null }) { next -> search(versionsFor, page = next) }
                    } else {
                        LaunchedEffect(slot, slot.source, slot.all, choices) {
                            val at = if (slot.all) 0 else choices.indexOfFirst { it.id == slot.source } + 1
                            val info = sources.layoutInfo
                            if (at >= 0 && info.visibleItemsInfo.none { it.index == at &&
                                    it.offset >= 0 && it.offset + it.size <= info.viewportEndOffset }) {
                                sources.animateScrollToItem(at)
                            }
                        }
                        GlassHeader(Modifier.weight(1f).fillMaxWidth(), header = {
                            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                GlassAction(LucideIcons.Close, "取消搜索", onClick = ::close)
                                LazyRow(Modifier.weight(1f).height(44.dp).workbenchGlass(22.dp)
                                    .clip(RoundedCornerShape(22.dp)), state = sources,
                                    verticalAlignment = Alignment.CenterVertically, contentPadding = PaddingValues(3.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                    item { SourceChip("全部", slot.all) { choose(null, true) } }
                                    items(choices) { source ->
                                        SourceChip(source.name, slot.enabled && !slot.all && slot.source == source.id) {
                                            choose(source.id)
                                        }
                                    }
                                    if (!tagsOnly && (slot !== main || local.isNotBlank())) item {
                                        SourceChip(if (slot === main) "本地原文" else "不翻译",
                                            !slot.enabled && (slot !== main || main.local)) { choose(null) }
                                    }
                                }
                                GlassAction(LucideIcons.Check, "应用到草稿", enabled = valid && finish == null,
                                    tint = MaterialTheme.colorScheme.primary) {
                                    focusManager.clearFocus()
                                    val xml = draftXml
                                    finish = { apply(tag, xml, false, summary, null) }
                                }
                            }
                            AnimatedVisibility(visible = !tagsOnly && tracks.translated && !together) {
                                WorkbenchTabs(listOf("原文 · $primaryName", "翻译 · $donorName"),
                                    if (active === main) 0 else 1, Modifier.padding(top = 6.dp, bottom = 4.dp)) { index ->
                                    focusManager.clearFocus()
                                    active = if (index == 0) main else right
                                }
                            }
                        }) { headerHeight ->
                        LazyColumn(Modifier.fillMaxSize().padding(top = headerHeight + 6.dp).clip(RoundedCornerShape(16.dp)),
                            contentPadding = PaddingValues(bottom = 12.dp),
                            state = list) {
                            item("query-${slot.part}") {
                                if (slot.enabled) {
                                    QueryBlock(slot) { focusManager.clearFocus(); searchPair(slot) }
                                }
                                if (!tagsOnly && tracks.translated && (main.enabled || slot === right && right.enabled && right.hits.isNotEmpty())) {
                                    Row(Modifier.fillMaxWidth().clickable { link(!together) }.heightIn(min = 48.dp),
                                        verticalAlignment = Alignment.CenterVertically) {
                                        Text(if (together) "同一版本 · 原文和翻译" else "原文和翻译用同一版本", Modifier.weight(1f), fontSize = 14.sp)
                                        Switch(together, null)
                                    }
                                }
                                if (slot.enabled) {
                                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                        verticalAlignment = Alignment.CenterVertically) {
                                        val regions = choices.firstOrNull { it.id == slot.source }?.storefronts().orEmpty()
                                        if (regions.isNotEmpty()) Box {
                                            var open by remember { mutableStateOf(false) }
                                            TextButton({ open = true }) { Text(if (slot.region == "jp") "日本 · 日文 ▾" else slot.region?.uppercase() ?: "自动跨区 ▾") }
                                            DropdownMenu(open, { open = false }) {
                                                (listOf<String?>(null) + regions).forEach { region ->
                                                    DropdownMenuItem({ Text(if (region == "jp") "日本 · 日文" else region?.uppercase() ?: "自动跨区") }, {
                                                        open = false
                                                        slot.region = region
                                                        search(slot)
                                                    })
                                                }
                                            }
                                        }
                                        if (slot.hits.isNotEmpty()) TextButton({ focusManager.clearFocus(); versions = slot }) { Text("全部版本 (${slot.hits.size})") }
                                    }
                                    Column {
                                        AnimatedVisibility(visible = slot.busy) {
                                            LinearProgressIndicator(Modifier.fillMaxWidth()
                                                .padding(horizontal = 6.dp, vertical = 12.dp).clip(RoundedCornerShape(3.dp)))
                                        }
                                    }
                                    if (slot.status.isNotBlank()) Text(slot.status, style = MaterialTheme.typography.bodySmall)
                                    if (!slot.busy && slot.region == "jp" && slot.hits.isEmpty() && slot.status.isNotBlank()) {
                                        TextButton({ slot.region = null; search(slot) }) { Text("日区未命中，改用自动跨区") }
                                    }
                                }
                            }
                            if (slot.hits.isNotEmpty()) item("versions-${slot.part}") {
                                val state = androidx.compose.foundation.lazy.rememberLazyListState()
                                LaunchedEffect(slot, slot.selected, slot.hits.indexOfFirst { it == slot.selected }) {
                                    val index = slot.hits.indexOfFirst { it == slot.selected }
                                    val layout = state.layoutInfo
                                    if (index == -1) state.scrollToItem(0)
                                    else if (layout.visibleItemsInfo.none { it.index == index &&
                                        it.offset >= 0 && it.offset + it.size <= layout.viewportEndOffset })
                                        state.animateScrollToItem(index)
                                }
                                LazyRow(Modifier.fillMaxWidth(), state = state, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    items(slot.hits) { hit ->
                                        VersionCard(hit, types[hit.song] ?: if (!tagsOnly) "未确认" else null, slot.selected == hit, Modifier.fillParentMaxWidth(.91f)) {
                                            focusManager.clearFocus()
                                            slot.toggle(hit)
                                        }
                                    }
                                }
                            }
                            if (tagsOnly && picked != null) {
                                item {
                                    if (details == null || slot.busy) {
                                        Text("正在核对歌曲数据…", Modifier.padding(vertical = 6.dp))
                                    } else FieldHeader(chosen.size, fields.size, ::toggleAll)
                                }
                                if (!slot.busy) items(fields.keys.toList(), key = { "field-$it" }) { field ->
                                    Box(Modifier.padding(bottom = 6.dp)) {
                                        TagRow(field, fields.getValue(field), field in chosen) { toggleField(field) }
                                    }
                                }
                            }
                            if (canAddCredits) item {
                                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { keepCredits = !keepCredits },
                                    verticalAlignment = Alignment.CenterVertically) {
                                    Text("保留 QQ 音乐片头署名", Modifier.weight(1f))
                                    Switch(keepCredits, null)
                                }
                            }
                            if (loading) item { LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 12.dp).clip(RoundedCornerShape(3.dp))) }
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
                                        Text(if (onlyTranslation) "仅译文" else if (original?.song?.pluginId == APPLE && translation == null)
                                            "仅原文 · ${types[original.song] ?: "未确认"}"
                                        else if (translation == null) "仅原文" else "歌词预览",
                                            Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                                        if (showReview && missing.isNotEmpty()) {
                                            FilterChip(!showingGaps, { gaps = false }, { Text("全部 ${result.lines.size}") })
                                            FilterChip(showingGaps, { gaps = true }, { Text("待补译 ${missing.size}") })
                                        } else Text("${result.lines.size} 行")
                                    }
                                }
                                val visible = if (showingGaps) missing else result.lines.indices.toList()
                                items(visible, key = { "lyric-$it" }) { i ->
                                    PreviewRow(result.lines[i], i, i == visible.first(), i == visible.last(),
                                        onlyTranslation, showReview || onlyTranslation && !loading) {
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

private fun com.lonx.lyrico.data.lyrics.LyricsResult.timingLabel(): String {
    val timed = original.any { it.start > 0 || it.end > it.start }
    return when {
        original.any { line -> line.isWordByWord && line.words.any { it.end > it.start } } -> "逐字"
        timed -> "逐行"
        original.any { it.words.any { word -> word.text.isNotBlank() } } -> "纯文本"
        rawTtml.contains(Regex("""<span\b[^>]*\bbegin\s*=""")) -> "逐字"
        rawTtml.contains(Regex("""<p\b[^>]*\bbegin\s*=""")) -> "逐行"
        else -> "未确认"
    }
}

private val fieldTitles = mapOf("title" to "歌名", "artist" to "歌手", "album" to "专辑",
    "album_artist" to "专辑歌手", "track_number" to "音轨序号", "disc_number" to "碟片序号",
    "date" to "发行日期", "year" to "年份", "genre" to "流派", "composer" to "作曲",
    "lyricist" to "作词", "arranger" to "编曲", "copyright" to "版权", "label" to "唱片公司",
    "language" to "语言", "comment" to "注释", "rating" to "评分",
    "replaygain_track_gain" to "单曲增益", "replaygain_track_peak" to "单曲峰值",
    "replaygain_album_gain" to "专辑增益", "replaygain_album_peak" to "专辑峰值",
    "replaygain_reference_loudness" to "参考响度", "cover_url" to "封面", "track_total" to "音轨总数", "disc_total" to "碟片总数")

@Composable
private fun VersionCard(hit: Hit, timing: String?, selected: Boolean, modifier: Modifier, choose: () -> Unit) {
    val song = hit.song
    val seconds = song.duration / 1000
    val duration = if (seconds > 0) "%d:%02d".format(seconds / 60, seconds % 60) else "时长未知"
    val image = song.picUrl.ifBlank { song.fields["cover_url"].orEmpty() }
    val shape = RoundedCornerShape(18.dp)
    val ink = MaterialTheme.colorScheme.onSurface
    val tint = MaterialTheme.colorScheme.primary
    Surface(modifier.clip(shape).selectable(selected, onClick = choose), shape = shape,
        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceVariant) {
        Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SearchArtwork(image, Modifier.size(68.dp), preview = false)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(song.title.ifBlank { "未提供歌名" }, Modifier.weight(1f), color = ink,
                        fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(duration, color = tint, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
                Text(song.artist.ifBlank { "未知歌手" }, color = ink, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(song.album.ifBlank { "未知专辑" }, color = ink.copy(alpha = .76f), fontSize = 13.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text((if (selected) "✓  " else "") + listOf(song.pluginName, song.internal[REGION_KEY]?.uppercase().orEmpty(),
                    if (song.pluginId == APPLE && timing != null) "仅原文 · $timing" else "", song.date).filter { it.isNotBlank() }.joinToString(" · "),
                    color = if (selected) tint else ink.copy(alpha = .68f), fontSize = 12.sp, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
            }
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
private fun PreviewRow(line: TtmlPreviewLine, index: Int, first: Boolean, last: Boolean,
                       translatedOnly: Boolean, editable: Boolean, edit: () -> Unit) {
    Box(Modifier.fillMaxWidth().animateContentSize().lyricEdge(first, last)
        .clickable(enabled = editable, onClickLabel = "编辑第 ${index + 1} 行", onClick = edit)) {
        StyledDraftLine(line, if (translatedOnly) MaterialTheme.colorScheme.primary else Workbench.ink,
            colored = true, number = index + 1, onArtwork = true)
    }
}

@Composable
private fun FieldHeader(count: Int, total: Int, toggleAll: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("$count/$total", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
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
            if (field == "cover_url") {
                Spacer(Modifier.weight(1f))
                SearchArtwork(value, Modifier.size(58.dp))
            } else Text(value, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun VersionsPane(side: Slot, types: Map<SongSearchResult, String>, lyrics: Boolean, done: () -> Unit, go: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        GlassAction(LucideIcons.ArrowLeft, "返回", onClick = done)
        Text("全部版本 · ${side.hits.size}", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        TextButton({ go(side.page - 1) }, enabled = side.page > 1 && !side.busy) { Text("上一页") }
        TextButton({ go(side.page + 1) }, enabled = !side.busy && side.hits.size >= 20) { Text("下一页") }
    }
    if (side.busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 12.dp).clip(RoundedCornerShape(3.dp)))
    if (side.status.isNotBlank()) Text(side.status)
    val state = rememberLazyListState()
    LaunchedEffect(side, side.page, side.hits.indexOfFirst { it == side.selected }) {
        state.scrollToItem(side.hits.indexOfFirst { it == side.selected }.coerceAtLeast(0))
    }
    LazyColumn(Modifier.fillMaxSize(), state = state, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(side.hits) { hit ->
            VersionCard(hit, types[hit.song] ?: if (lyrics) "未确认" else null, side.selected == hit, Modifier.fillMaxWidth()) {
                side.toggle(hit)
                done()
            }
        }
    }
}

@Composable
private fun QueryBlock(slot: Slot, search: () -> Unit) {
    val focus = LocalFocusManager.current
    val enabled = !slot.busy && (slot.name.isNotBlank() || slot.singer.isNotBlank() || slot.record.isNotBlank())
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
        .padding(start = 14.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            QueryField(slot.name, slot.title, "歌名", ImeAction.Next, {
                focus.moveFocus(androidx.compose.ui.focus.FocusDirection.Down)
            }) { slot.reset(); slot.customized = true; slot.name = it }
            HorizontalDivider(color = Workbench.ink.copy(alpha = .08f))
            QueryField(slot.singer, slot.artist, "歌手", ImeAction.Next, {
                focus.moveFocus(androidx.compose.ui.focus.FocusDirection.Down)
            }) { slot.reset(); slot.customized = true; slot.singer = it }
            HorizontalDivider(color = Workbench.ink.copy(alpha = .08f))
            QueryField(slot.record, slot.album, "专辑", ImeAction.Search, {
                if (enabled) search()
            }) { slot.reset(); slot.customized = true; slot.record = it }
        }
        GlassAction(LucideIcons.Search, "搜索", Modifier.padding(start = 6.dp), enabled = enabled,
            tint = MaterialTheme.colorScheme.primary, onClick = search)
    }
}

@Composable
private fun QueryField(value: String, initial: String, label: String, action: ImeAction, onAction: () -> Unit, change: (String) -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = if (focused) MaterialTheme.colorScheme.primary else Workbench.ink.copy(alpha = .66f),
            style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(end = 12.dp))
        var edit by remember { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(value)) }
        val current = if (edit.text == value) edit else androidx.compose.ui.text.input.TextFieldValue(value)
        BasicTextField(current, {
            edit = it
            if (it.text != value) change(it.text)
        }, Modifier.weight(1f).onFocusChanged { focused = it.isFocused }
            .semantics { contentDescription = label }.padding(vertical = 10.dp),
            singleLine = true, textStyle = MaterialTheme.typography.bodyLarge.copy(color = Workbench.ink),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            keyboardOptions = KeyboardOptions(imeAction = action),
            keyboardActions = KeyboardActions(onNext = { onAction() }, onSearch = { onAction() }))
        if (value != initial) TextButton({ change(initial) }) { Text("恢复") }
        if (focused && value.isNotEmpty()) IconButton(onClick = { change("") }) {
            Icon(LucideIcons.Close, "清空$label", Modifier.size(16.dp))
        }
    }
}

@Composable
private fun SourceChip(label: String, selected: Boolean, choose: () -> Unit) {
    val color by androidx.compose.animation.animateColorAsState(
        if (selected) MaterialTheme.colorScheme.secondaryContainer else androidx.compose.ui.graphics.Color.Transparent,
        label = "source selection")
    Box(Modifier.height(38.dp).clip(RoundedCornerShape(19.dp)).background(color)
        .selectable(selected = selected, role = androidx.compose.ui.semantics.Role.Tab, onClick = choose)
        .padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
        Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
    }
}

@Composable
private fun SearchArtwork(url: String, modifier: Modifier, preview: Boolean = true) {
    var failed by remember(url) { mutableStateOf(false) }
    val frame = RoundedCornerShape(10.dp)
    Box(modifier.clip(frame).background(Workbench.ink.copy(alpha = .06f))
        .border(1.dp, Workbench.ink.copy(alpha = .11f), frame), contentAlignment = Alignment.Center) {
        Icon(LucideIcons.Image, if (failed) "封面加载失败" else null, tint = Workbench.ink.copy(alpha = .4f))
        if (!failed && url.isNotBlank()) PreviewableImage(model = url, contentDescription = "预览封面",
            modifier = Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop,
            previewEnabled = preview, onError = { failed = true })
    }
}
