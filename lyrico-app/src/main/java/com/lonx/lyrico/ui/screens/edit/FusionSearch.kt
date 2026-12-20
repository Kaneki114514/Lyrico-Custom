package com.lonx.lyrico.ui.screens.edit

import androidx.compose.ui.Alignment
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
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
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
            if (expanded) {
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
                    val role = if (source.id == FusionCandidates.QQ && !tagsOnly) Part.Original else slot.part
                    val key = Triple("$role/${source.id}/$region/$page", queryTitle, queryArtist)
                    return runCatching {
                        cache.get(key, { it.isNotEmpty() }) {
                            withTimeout(if (source.id == APPLE || slot.part == Part.Translation) 26000L else 15000L) {
                                FusionCandidates.search(source, keyword, queryTitle, queryArtist, region, page,
                                    tagsOnly || source.id == APPLE || source.capabilities.usesSongSearchForLyricsCandidates(),
                                    role == Part.Translation, verifyTranslations = role == Part.Translation)
                            }
                        }
                    }
                }
                if (slot.all) {
                    val hits = chain.map { source -> async { request(source).getOrNull().orEmpty() } }
                        .awaitAll().flatten().sortedByDescending { FusionCandidates.sameSong(it.song, queryTitle, queryArtist) }
                    ensureActive()
                    slot.hits = hits
                    slot.selected = FusionCandidates.select(hits, queryTitle, queryArtist)
                    slot.status = when {
                        hits.isEmpty() -> "没有可用结果，请调整关键词"
                        slot.selected == null -> "请选择对应版本"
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
                            null -> if (slot.part == Part.Translation) "未找到可用译文" else "无结果"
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
                        slot.selected = FusionCandidates.select(hits, queryTitle, queryArtist)
                    }
                    if (slot.selected == null) slot.status = "请选择对应版本"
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
    LaunchedEffect(slots, metadata.map { it.id }, lyrics.map { it.id }) {
        slots.filter { it.enabled && !(it === right && together) && !it.busy && it.hits.isEmpty() && options(it.part).isNotEmpty() }
            .forEach { search(it, automatic = true) }
    }
    val picked = slots[0].selected?.song
    val fields = remember(picked) { picked?.normalizedFields().orEmpty() - "lyrics" }
    var chosen by remember(picked) { mutableStateOf(fields.keys - "cover_url") }
    val tag = picked?.takeIf { tagsOnly }?.copy(title = "", artist = "", album = "", date = "", trackNumber = "", picUrl = "",
        fields = fields.filterKeys { it in chosen })
    val original = main.selected.takeIf { main.enabled }
    val follow = together && main.enabled
    val translation = if (follow) original else right.selected.takeIf { right.enabled }
    val localOnly = !tagsOnly && !main.enabled && !right.enabled && local.isNotBlank()
    val canAddCredits = original?.song?.pluginId == APPLE && translation?.song?.pluginId == FusionCandidates.QQ
    var keepCredits by remember(title, artist) { mutableStateOf(true) }
    val lyricsReady = (original != null || translation != null) &&
        (!main.enabled || original != null) && (!right.enabled || translation != null)
    var assigned by remember(original, translation, keepCredits) { mutableStateOf<Map<Int, Int>>(emptyMap()) }
    var edits by remember(original, translation, keepCredits) { mutableStateOf<Map<Int, String>>(emptyMap()) }
    var pendingLine by remember(original, translation, keepCredits) { mutableStateOf<Int?>(null) }
    var plan by remember(original, translation, keepCredits, local, lyricsReady, tracks) { mutableStateOf<LyricFusion.Plan?>(null) }
    var preview by remember(original, translation, keepCredits, assigned, edits, lyricsReady, tracks, local) { mutableStateOf<LyricFusion.Preview?>(null) }
    var problem by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    val primaryName = original?.song?.pluginName ?: if (local.isNotBlank()) "本地" else "手动输入"
    val donorName = translation?.song?.pluginName ?: "翻译来源"
    val needsLyrics = !tagsOnly && (slots[1].enabled || slots[2].enabled || local.isNotBlank())
    val session = remember(lyrics, title, artist) { FusionSession(lyrics) }
    LaunchedEffect(original, translation, keepCredits, needsLyrics, lyricsReady, assigned, edits, tracks, local) {
        preview = null
        loading = false
        problem = ""
        if (!needsLyrics || !lyricsReady) return@LaunchedEffect
        loading = true
        try {
            val currentPlan = plan ?: session.prepare(original, translation, local, title, artist, tracks, keepCredits)
            currentCoroutineContext().ensureActive()
            plan = currentPlan
            problem = currentPlan.notice
            preview = StudioWork.compute { currentPlan.applyEdits(assigned, edits) }
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            problem = if (e is TimeoutCancellationException) "歌词获取超时" else e.message ?: "暂时无法合并"
        } finally {
            if (currentCoroutineContext().isActive) loading = false
        }
    }
    var corrected by remember(preview) { mutableStateOf<LyricFusion.Preview?>(null) }
    val result = corrected ?: preview
    var draftXml by remember(result, tracks, localOnly, local) { mutableStateOf<String?>(if (localOnly) local else null) }
    var showing by remember(preview) { mutableStateOf(false) }
    var versions by remember(slots) { mutableStateOf<Slot?>(null) }
    LaunchedEffect(result, tracks, localOnly) {
        val merged = result ?: return@LaunchedEffect
        try {
            draftXml = StudioWork.compute { tracks.output(merged.xml) }
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            problem = e.message ?: "歌词输出失败"
        }
    }
    val valid = if (tagsOnly) tag != null && chosen.isNotEmpty() else draftXml != null &&
        (!main.enabled || original != null) && (!right.enabled || translation != null) &&
        !main.busy && (follow || !right.busy) && !loading
    val summary = if (tagsOnly) tag?.pluginName.orEmpty() else listOfNotNull(
        if (original == null && local.isBlank()) null else "原文 · $primaryName",
        translation?.let { if (follow) "沿用同版歌词" else "翻译 · " + it.song.pluginName }
    ).joinToString("    ")
    val repair = result?.review?.firstOrNull { it.index == pendingLine }
    if (result != null && repair != null) TranslationRepair(repair, result.lines, primaryName, donorName, { pendingLine = null }) { dest, text ->
        assigned = assigned + (repair.index to dest)
        if (dest != LyricFusion.SKIP) edits = edits + (repair.index to text)
        pendingLine = null
    }
    val dark = isDarkTheme
    val salt = com.lonx.lyrico.ui.theme.LocalUiEngine.current == com.lonx.lyrico.data.settings.UiEngine.SALT
    val accent = if (salt) com.moriafly.salt.ui.SaltTheme.colors.highlight else top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme.primary
    val background = if (salt) com.moriafly.salt.ui.SaltTheme.colors.background else top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme.background
    val scheme = if (dark) darkColorScheme() else lightColorScheme()
    Dialog(onDismissRequest = dismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        MaterialTheme(colorScheme = scheme.copy(
            surface = background, primary = androidx.compose.ui.graphics.lerp(accent, scheme.onSurface, .23f),
            secondaryContainer = androidx.compose.ui.graphics.lerp(background, accent, .2f),
            surfaceVariant = androidx.compose.ui.graphics.lerp(background, scheme.onSurface, .065f)
        )) {
            Surface(Modifier.fillMaxSize()) {
                Column(Modifier.safeDrawingPadding().imePadding().padding(14.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (tagsOnly) "搜索歌曲数据" else "搜索歌词", Modifier.weight(1f),
                            style = MaterialTheme.typography.titleLarge)
                        TextButton(onClick = dismiss) { Text("取消") }
                    }
                    if (!tagsOnly && tracks.translated) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(main, right).forEach { side ->
                                val text = when {
                                    side === right && follow -> "跟随原文"
                                    !side.enabled -> if (side === main) "本地" else "关闭"
                                    side.selected != null -> side.selected?.song?.pluginName.orEmpty()
                                    side.all -> "全部"
                                    else -> lyrics.firstOrNull { it.id == side.source }?.name ?: "待选"
                                }
                                FilterChip(active === side, { active = side }, {
                                    Text((if (side === main) "原文 · " else "翻译 · ") + text,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }, modifier = Modifier.weight(1f))
                            }
                        }
                    }
                    val slot = active
                    val choices = options(slot.part)
                    fun link(value: Boolean) {
                        together = value
                        if (value) {
                            right.reset()
                            right.enabled = true
                            right.source = main.source
                            right.all = false
                            active = main
                        } else {
                            active = right
                            if (right.enabled && right.hits.isEmpty()) search(right)
                        }
                    }
                    fun choose(id: String?, all: Boolean = false) {
                        slot.reset()
                        slot.enabled = id != null || all
                        slot.region = null
                        slot.all = all
                        slot.source = id
                        if (!slot.enabled) {
                            if (together && slot === main) {
                                together = false
                                if (right.enabled) search(right)
                            } else together = false
                            return
                        }
                        if (!tagsOnly && tracks.translated && !all && main.enabled && right.enabled &&
                            !main.all && !right.all && main.source == right.source && main.query == right.query) {
                            link(true)
                            if (slot === right) return
                        } else if (slot === right) together = false
                        if (slot === main && together) right.source = main.source
                        search(slot)
                    }
                    key(slot) {
                        LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            item {
                                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    FilterChip(slot.all && !(slot === right && follow), { choose(null, true) }, { Text("全部") })
                                    choices.forEach { source ->
                                        FilterChip(slot.enabled && !slot.all && slot.source == source.id && !(slot === right && follow),
                                            { choose(source.id) }, { Text(source.name) })
                                    }
                                    if (!tagsOnly) FilterChip(!slot.enabled, { choose(null) },
                                        { Text(if (slot === main) "本地原文" else "不翻译") })
                                }
                                if (!tagsOnly && tracks.translated && main.enabled) {
                                    Row(Modifier.fillMaxWidth().clickable { link(!together) },
                                        verticalAlignment = Alignment.CenterVertically) {
                                        Text("原文和翻译用同一版本", Modifier.weight(1f))
                                        Switch(together, { link(it) })
                                    }
                                }
                                if (slot.enabled && !(follow && slot === right)) {
                                    OutlinedTextField(slot.name, { slot.reset(); slot.name = it }, Modifier.fillMaxWidth(),
                                        label = { Text("歌名") }, minLines = 1, maxLines = 5,
                                        trailingIcon = { if (slot.name.isNotEmpty()) TextButton({ slot.reset(); slot.name = "" }) { Text("清空") } })
                                    OutlinedTextField(slot.singer, { slot.reset(); slot.singer = it }, Modifier.fillMaxWidth(),
                                        label = { Text("歌手") }, minLines = 1, maxLines = 5,
                                        trailingIcon = { if (slot.singer.isNotEmpty()) TextButton({ slot.reset(); slot.singer = "" }) { Text("清空") } })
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
                                        Spacer(Modifier.weight(1f))
                                        Button({ search(slot) }, enabled = !slot.busy && (slot.name.isNotBlank() || slot.singer.isNotBlank())) {
                                            Text("搜索")
                                        }
                                    }
                                    if (slot.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                                    if (slot.status.isNotBlank()) Text(slot.status, style = MaterialTheme.typography.bodySmall)
                                    if (!slot.busy && slot.region == "jp" && slot.hits.isEmpty() && slot.status.isNotBlank()) {
                                        TextButton({ slot.region = null; search(slot) }) { Text("日区未命中，改用自动跨区") }
                                    }
                                }
                            }
                            if (slot.hits.isNotEmpty() && !(follow && slot === right)) item {
                                val state = androidx.compose.foundation.lazy.rememberLazyListState()
                                LaunchedEffect(slot.hits, slot.selected) {
                                    state.scrollToItem(slot.hits.indexOfFirst { it == slot.selected }.coerceAtLeast(0))
                                }
                                LazyRow(Modifier.fillMaxWidth(), state = state, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    items(slot.hits) { hit ->
                                        VersionCard(hit, slot.selected == hit, Modifier.fillParentMaxWidth(.82f)) {
                                            slot.selected = hit
                                            slot.status = ""
                                        }
                                    }
                                }
                            }
                            if (tagsOnly && picked != null) {
                                item {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text("写入字段 · ${chosen.size}", Modifier.weight(1f))
                                        TextButton({ chosen = fields.keys }) { Text("全选") }
                                        TextButton({ chosen = emptySet() }) { Text("清空") }
                                    }
                                }
                                items(fields.keys.toList()) { field ->
                                    Row(Modifier.fillMaxWidth().clickable {
                                        chosen = if (field in chosen) chosen - field else chosen + field
                                    }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Checkbox(field in chosen, null)
                                        Column(Modifier.padding(start = 12.dp).weight(1f)) {
                                            Text(fieldTitles[field] ?: field, style = MaterialTheme.typography.labelSmall)
                                            Text(fields[field].orEmpty(), maxLines = 3, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                }
                            }
                            if (canAddCredits) item {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Text("保留 QQ 音乐歌名及制作署名", Modifier.weight(1f))
                                    Switch(keepCredits, { keepCredits = it })
                                }
                            }
                            if (loading) item { Text("正在合并歌词…") }
                            if (problem.isNotBlank()) item { Text(problem, style = MaterialTheme.typography.bodySmall) }
                            if (result != null) {
                                item {
                                    Text("歌词预览 · ${result.lines.size} 行", style = MaterialTheme.typography.titleMedium)
                                    result.lines.take(3).forEach { line ->
                                        Text(line.original)
                                        line.translation?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
                                    }
                                }
                                if (result.review.isNotEmpty()) {
                                    item { Text("未合并 · ${result.review.size} 句，点按调整") }
                                    items(result.review) { issue ->
                                        TextButton({ pendingLine = issue.index }) { Text(issue.description) }
                                    }
                                }
                            }
                            if (assigned.isNotEmpty()) item {
                                TextButton({ assigned = emptyMap(); edits = emptyMap(); pendingLine = null }) { Text("撤销手动合并") }
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (!tagsOnly) PillButton("预览与校对", { showing = true }, Modifier.weight(1f), enabled = result != null)
                        PillButton("应用到草稿", { apply(tag, draftXml, false, summary, null) },
                            Modifier.weight(1f), enabled = valid, selected = true)
                    }
                    versions?.let { side ->
                        Dialog({ versions = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
                            Surface(Modifier.fillMaxSize()) {
                                Column(Modifier.safeDrawingPadding().padding(14.dp)) {
                                    Text("选择版本 · ${side.hits.size}", style = MaterialTheme.typography.titleLarge)
                                    LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        items(side.hits) { hit ->
                                            VersionCard(hit, side.selected == hit, Modifier.fillMaxWidth()) {
                                                side.selected = hit
                                                side.status = ""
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
                    if (showing && result != null) MergedPreview(result, title, artist, tracks.translated,
                        { showing = false }, { corrected = it })
                }
            }
        }
    }
}

private val fieldTitles = mapOf("title" to "歌名", "artist" to "歌手", "album" to "专辑",
    "album_artist" to "专辑歌手", "track_number" to "音轨序号", "disc_number" to "碟片序号",
    "date" to "发行日期", "year" to "年份", "genre" to "流派", "composer" to "作曲",
    "lyricist" to "作词", "arranger" to "编曲", "copyright" to "版权", "label" to "唱片公司",
    "comment" to "备注", "cover_url" to "封面", "track_total" to "音轨总数", "disc_total" to "碟片总数")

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
private fun MergedPreview(result: LyricFusion.Preview, title: String, artist: String, translated: Boolean,
                          dismiss: () -> Unit, update: (LyricFusion.Preview) -> Unit) {
    val lines = result.lines
    val missing = remember(lines, title, artist) {
        lines.indices.filter { i ->
            val line = lines[i]
            line.translation.isNullOrBlank() &&
                !TtmlDomEditor.isNonSungLine(line.original, title, artist, i) &&
                (JapaneseScript.containsHan(line.original) || JapaneseScript.containsKana(line.original))
        }
    }
    var gaps by remember { mutableStateOf(false) }
    var edit by remember { mutableStateOf<Int?>(null) }
    val scope = rememberCoroutineScope()
    Dialog(dismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding().padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("歌词预览", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    TextButton(dismiss) { Text("完成") }
                }
                if (translated) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(!gaps, { gaps = false }, { Text("全部 · ${lines.size}") })
                        FilterChip(gaps, { gaps = true }, { Text("待补译 · ${missing.size}") })
                    }
                    Text(if (gaps) "已略过署名和纯英文行，点按可与上一行一起调整" else "点按唱词可调整相邻两行的译文",
                        style = MaterialTheme.typography.bodySmall)
                }
                key(gaps) {
                    LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(if (gaps) missing else lines.indices.toList()) { i ->
                            val row = lines[i]
                            Surface(Modifier.fillMaxWidth().clickable(enabled = translated) {
                                edit = if (row.translation.isNullOrBlank() && i > 0 &&
                                    !lines[i-1].translation.isNullOrBlank() &&
                                    !TtmlDomEditor.isNonSungLine(lines[i-1].original, title, artist, i-1)) i-1 else i
                            }, shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceVariant) {
                                Column(Modifier.padding(12.dp)) {
                                    if (gaps && i > 0) Text("上一句 · " + lines[i-1].translation.orEmpty(),
                                        style = MaterialTheme.typography.bodySmall)
                                    Text(row.original)
                                    row.translation?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
                                }
                            }
                        }
                    }
                }
            }
        }
        edit?.let { start ->
            val first = lines[start]
            val second = lines.getOrNull(start+1)
            var left by remember(start) { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(first.translation.orEmpty())) }
            var right by remember(start) { mutableStateOf(second?.translation.orEmpty()) }
            var saving by remember { mutableStateOf(false) }
            var error by remember { mutableStateOf<String?>(null) }
            AlertDialog(onDismissRequest = { if (!saving) edit = null }, title = { Text("调整译文") }, text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(first.original)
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
                            edit = null
                        } catch (e: Exception) {
                            currentCoroutineContext().ensureActive()
                            error = e.message ?: "无法调整此译轨"
                        } finally { saving = false }
                    }
                }, enabled = !saving) { Text("保存") }
            }, dismissButton = { TextButton({ edit = null }, enabled = !saving) { Text("取消") } })
        }
    }
}
