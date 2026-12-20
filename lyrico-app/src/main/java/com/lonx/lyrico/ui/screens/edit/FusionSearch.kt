package com.lonx.lyrico.ui.screens.edit

import androidx.compose.ui.Alignment
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.lonx.lyrico.data.lyrics.LyricsResult
import com.lonx.lyrico.data.lyrics.FusionOrder
import com.lonx.lyrico.data.plugin.PluginSourceType
import com.lonx.lyrico.data.song.search.SearchSource
import com.lonx.lyrico.data.song.search.SongSearchResult
import com.lonx.lyrico.domain.ttmlstudio.LyricFusion
import com.lonx.lyrico.domain.ttmlstudio.TtmlDomEditor
import com.lonx.lyrico.domain.ttmlstudio.TtmlStudioEngine
import com.lonx.lyrico.domain.ttmlstudio.TtmlStudioRequest
import com.lonx.lyrico.domain.ttmlstudio.ReadingSources
import com.lonx.lyrico.domain.ttmlstudio.UtaTenPageReadings
import androidx.compose.ui.platform.LocalUriHandler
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

private data class Hit(val song: SongSearchResult, val payload: LyricsResult? = null)

private class Slot(val part: Part, keyword: String, initial: String?) {
    var query by mutableStateOf(keyword)
    var source by mutableStateOf(initial)
    var hits by mutableStateOf<List<Hit>>(emptyList())
    var selected by mutableStateOf<Hit?>(null)
    var enabled by mutableStateOf(initial != null)
    var status by mutableStateOf("")
    var busy by mutableStateOf(false)
    var region by mutableStateOf<String?>(null)
    var page by mutableStateOf(1)
    var expanded by mutableStateOf(false)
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
    tagsOnly: Boolean, dismiss: () -> Unit, apply: (SongSearchResult?, String?, Boolean, String) -> Unit,
) {
    val prefs = FusionOrder(LocalContext.current)
    val scope = rememberCoroutineScope()
    fun options(part: Part) = if (part == Part.Tags) metadata else lyrics
    val slots = remember(title, artist) {
        Part.entries.map { part ->
            val order = prefs.read(part.name, part.preferred)
            Slot(part, "$title $artist".trim(), order.firstOrNull().takeIf { tagsOnly == (part == Part.Tags) })
        }
    }
    val cache = remember { mutableMapOf<Pair<String, String>, Deferred<Result<List<Hit>>>>() }
    fun search(slot: Slot, automatic: Boolean = false, page: Int = 1) {
        slot.page = page
        val region = slot.region
        slot.reset()
        val keyword = slot.query.trim().takeIf { it.isNotEmpty() } ?: return
        val ids = if (automatic) prefs.read(slot.part.name, slot.part.preferred) else listOfNotNull(slot.source)
        val chain = ids.mapNotNull { id -> options(slot.part).firstOrNull { it.id == id } }
        if (chain.isEmpty()) {
            slot.status = "没有启用的首选插件，请选择来源或关闭此项"
            return
        }
        slot.busy = true
        slot.job = scope.launch {
            try {
                val issues = mutableListOf<String>()
                for (source in chain) {
                    ensureActive()
                    slot.source = source.id
                    val key = "${source.id}/$region/$page" to keyword
                    val request = cache.getOrPut(key) {
                        scope.async(Dispatchers.IO) {
                            runCatching {
                                withTimeout(if (source.id == APPLE) 24000L else 15000L) {
                                    if (tagsOnly || source.capabilities.usesSongSearchForLyricsCandidates()) {
                                        source.findVersions(keyword, title, artist, region, page).map { Hit(it) }
                                    } else {
                                        val seed = SongSearchResult("", source.id, source.name,
                                            if (keyword == "$title $artist".trim()) title else keyword, artist)
                                        source.getLyricsCandidates(seed, page = page).map { Hit(it.song, it.lyrics) }
                                    }
                                }
                            }
                        }
                    }
                    val response = request.await()
                    ensureActive()
                    val hits = response.getOrNull().orEmpty()
                    if (hits.isEmpty()) {
                        cache.remove(key, request)
                        val reason = when (response.exceptionOrNull()) {
                            null -> "无结果"
                            is TimeoutCancellationException -> "超时"
                            else -> "请求失败"
                        }
                        issues += "${source.name} $reason"
                        slot.status = issues.joinToString(" · ")
                        continue
                    }
                    slot.hits = hits
                    slot.status = ""
                    if (keyword == "$title $artist".trim() && title.isNotBlank() && artist.isNotBlank()) {
                        slot.selected = hits.singleOrNull {
                            it.song.title.trim().equals(title.trim(), true) && it.song.artist.trim().equals(artist.trim(), true)
                        }
                    }
                    if (slot.selected == null) slot.status = "请选择对应版本"
                    break
                }
            } finally {
                if (isActive) slot.busy = false
            }
        }
    }
    LaunchedEffect(slots) { slots.filter { it.enabled }.forEach { search(it, automatic = true) } }
    val tag = slots[0].selected?.song.takeIf { slots[0].enabled }
    val original = slots[1].selected.takeIf { slots[1].enabled }
    val translation = slots[2].selected.takeIf { slots[2].enabled }
    val lyricsReady = slots.drop(1).all { !it.enabled || it.selected != null }
    var assigned by remember(original, translation) { mutableStateOf<Map<Int, Int>>(emptyMap()) }
    var pendingLine by remember(original, translation) { mutableStateOf<Int?>(null) }
    var plan by remember(original, translation, local, lyricsReady) { mutableStateOf<LyricFusion.Plan?>(null) }
    var preview by remember(original, translation, assigned, lyricsReady) { mutableStateOf<LyricFusion.Preview?>(null) }
    var problem by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    val ready = slots.all { !it.enabled || it.selected != null }
    val needsLyrics = !tagsOnly && (slots[1].enabled || slots[2].enabled || local.isNotBlank())
    val payloads = remember { java.util.concurrent.ConcurrentHashMap<Pair<String, String>, LyricsResult>() }
    LaunchedEffect(original, translation, needsLyrics, lyricsReady, assigned) {
        preview = null
        loading = false
        problem = ""
        if (!needsLyrics || !lyricsReady) return@LaunchedEffect
        loading = true
        try {
            val currentPlan = plan ?: withContext(Dispatchers.IO) {
                suspend fun load(hit: Hit): LyricsResult {
                    hit.payload?.let { return it }
                    val song = hit.song
                    val key = song.pluginId to (song.id + "/" + song.internal[REGION_KEY])
                    payloads[key]?.let { return it }
                    val source = lyrics.firstOrNull { it.id == song.pluginId } ?: error("来源已停用")
                    val result = withTimeout(18000L) { source.getLyricsCandidates(song).firstOrNull()?.lyrics }
                        ?: error("该版本没有可用歌词")
                    ensureActive()
                    payloads[key] = result
                    return result
                }
                val base = original?.let { LyricFusion.render(load(it), false) } ?: local
                require(base.isNotBlank()) { "请指定带时间轴的原文" }
                val donor = translation?.let { LyricFusion.render(load(it), true) }
                LyricFusion.prepare(base, donor, title, artist)
            }
            plan = currentPlan
            preview = withContext(Dispatchers.Default) { currentPlan.applyEdits(assigned) }
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            problem = if (e is TimeoutCancellationException) "歌词获取超时" else e.message ?: "暂时无法合并"
        } finally {
            if (currentCoroutineContext().isActive) loading = false
        }
    }
    val web = LocalUriHandler.current
    val client: okhttp3.OkHttpClient = koinInject()
    val japanese = remember(preview) {
        TtmlDomEditor.hasJapaneseVocals(preview?.lines.orEmpty().map { it.original }, title, artist)
    }
    var kanaMode by remember { mutableStateOf(0) }
    var kanaQuery by remember { mutableStateOf(title) }
    var kanaArtist by remember { mutableStateOf(artist) }
    var lookupId by remember { mutableStateOf(0) }
    var annotated by remember(preview, kanaMode, lookupId) { mutableStateOf<LyricFusion.Preview?>(null) }
    var kanaMessage by remember(preview, kanaMode, lookupId) { mutableStateOf("") }
    var site by remember(preview, kanaMode, lookupId) { mutableStateOf("自动") }
    var pageLink by remember(preview, kanaMode, lookupId) { mutableStateOf<String?>(null) }
    LaunchedEffect(preview, kanaMode, lookupId) {
        val draft = preview ?: return@LaunchedEffect
        if (!japanese || kanaMode == 0 || draft.review.isNotEmpty()) return@LaunchedEffect
        val mode = kanaMode
        val query = kanaQuery
        val singer = kanaArtist
        val lines = draft.lines.map { it.original }.filterIndexed { i, line ->
            !TtmlDomEditor.isNonSungLine(line, title, artist, i)
        }
        kanaMessage = "正在核对日语唱词…"
        try {
            val lookup = if (mode == 1) withContext(Dispatchers.IO) {
                ReadingSources.lookup(query, singer, client, lines)
            } else null
            if (lookup != null && !lookup.successful) {
                kanaMessage = lookup.error ?: "未匹配到假名"
                return@LaunchedEffect
            }
            val output = withContext(Dispatchers.Default) {
                TtmlStudioEngine.convert(TtmlStudioRequest(draft.xml, title, artist,
                    onlineReadings = lookup?.entries.orEmpty(), offlineReadingsEnabled = mode == 2, applyColors = false))
            }
            require(output.report.canExport) { "注音结构需要核对" }
            site = (lookup?.entries as? UtaTenPageReadings)?.sourceName ?: "离线"
            pageLink = lookup?.sourceUrl
            kanaMessage = "待补 ${output.unresolvedCount} · 待复核 ${output.readings.count { it.resolved && it.review }}"
            annotated = draft.copy(xml = output.outputTtml, lines = output.previewLines)
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            kanaMessage = e.message ?: "注音处理失败"
        }
    }
    val result = annotated ?: preview
    val kanaReady = !japanese || kanaMode == 0 || annotated != null
    val valid = ready && kanaReady && !loading && (if (needsLyrics) result != null && result.review.isEmpty() else tag != null)
    val summary = if (tagsOnly) tag?.pluginName.orEmpty() else listOfNotNull(
        "原文 · " + (original?.song?.pluginName ?: "本地"),
        translation?.let { "翻译 · " + it.song.pluginName },
        if (japanese) listOf(null, "假名 · $site", "假名 · 离线")[kanaMode] else null
    ).joinToString("    ")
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
                    LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        slots.filter { tagsOnly == (it.part == Part.Tags) }.forEach { slot ->
                            val choices = options(slot.part)
                            val name = choices.firstOrNull { it.id == slot.source }?.name ?: "选择来源"
                            item(slot.part.name) {
                                val off = if (slot.part == Part.Original) "用本地原文" else "不使用翻译"
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Text(slot.part.label, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                                    Box {
                                        var menu by remember { mutableStateOf(false) }
                                        TextButton(onClick = { menu = true }) {
                                            Text((if (slot.enabled || tagsOnly) name else off) + " ▾")
                                        }
                                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                            if (!tagsOnly) DropdownMenuItem(text = { Text(off) }, onClick = {
                                                menu = false
                                                slot.reset()
                                                slot.enabled = false
                                            })
                                            choices.forEach { source ->
                                                DropdownMenuItem(text = { Text(source.name) }, onClick = {
                                                    menu = false
                                                    slot.source = source.id
                                                    slot.region = null
                                                    slot.enabled = true
                                                    search(slot)
                                                })
                                            }
                                        }
                                    }
                                }
                                if (choices.isEmpty()) Text("请先启用对应的搜索插件")
                                if (slot.enabled) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        OutlinedTextField(slot.query, { slot.reset(); slot.query = it }, Modifier.weight(1f),
                                            label = { Text("歌名或歌手") }, maxLines = 2)
                                        TextButton(onClick = { search(slot) }, enabled = !slot.busy) { Text("搜索") }
                                    }
                                    val regions = choices.firstOrNull { it.id == slot.source }?.storefronts().orEmpty()
                                    if (regions.isNotEmpty()) {
                                        var countries by remember { mutableStateOf(false) }
                                        Box {
                                            TextButton(onClick = { countries = true }) {
                                                Text("地区 · " + (slot.region?.uppercase() ?: "自动跨区") + " ▾")
                                            }
                                            DropdownMenu(expanded = countries, onDismissRequest = { countries = false }) {
                                                (listOf<String?>(null) + regions).forEach { code ->
                                                    DropdownMenuItem(text = { Text(code?.uppercase() ?: "自动跨区") }, onClick = {
                                                        countries = false
                                                        slot.region = code
                                                        search(slot)
                                                    })
                                                }
                                            }
                                        }
                                    }
                                    if (slot.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                                    if (slot.status.isNotEmpty()) Text(slot.status, style = MaterialTheme.typography.bodySmall)
                                    if (slot.selected != null && slot.hits.size > 1) {
                                        TextButton(onClick = { slot.expanded = !slot.expanded }) {
                                            Text(if (slot.expanded) "收起其他版本" else "更换版本（${slot.hits.size}）")
                                        }
                                    }
                                }
                            }
                            val shown = if (slot.selected == null || slot.expanded) slot.hits else listOfNotNull(slot.selected)
                            items(shown) { hit ->
                                val song = hit.song
                                val selected = hit == slot.selected
                                Surface(Modifier.fillMaxWidth().clickable {
                                    slot.selected = hit
                                    slot.status = ""
                                    slot.expanded = false
                                }, shape = MaterialTheme.shapes.large,
                                    color = if (selected) MaterialTheme.colorScheme.secondaryContainer
                                        else MaterialTheme.colorScheme.surfaceVariant) {
                                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Text((if (selected) "✓  " else "") + song.title.ifBlank { "未提供歌名" },
                                            style = MaterialTheme.typography.titleMedium)
                                        Text(song.artist.ifBlank { "未知歌手" })
                                        val seconds = song.duration / 1000
                                        val detail = listOf(song.album, song.date, song.internal[REGION_KEY]?.uppercase().orEmpty(),
                                            if (seconds > 0) "%d:%02d".format(seconds / 60, seconds % 60) else ""
                                        ).filter { it.isNotBlank() }.joinToString(" · ")
                                        if (detail.isNotEmpty()) Text(detail, style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                            if (slot.enabled && !slot.busy && (slot.page > 1 || shown.size >= 20)) item {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    TextButton(onClick = { search(slot, page = slot.page - 1) }, enabled = slot.page > 1) { Text("上一页") }
                                    Text("第 ${slot.page} 页")
                                    TextButton(onClick = { search(slot, page = slot.page + 1) }, enabled = slot.hits.isNotEmpty()) { Text("下一页") }
                                }
                            }
                        }
                        if (loading) item { Text("正在按原文时间轴合并…") }
                        if (problem.isNotBlank()) item { Text(problem) }
                        if (result != null) {
                            item {
                                if (japanese) {
                                    Text("假名", fontSize = 17.sp)
                                    OutlinedTextField(kanaQuery, { kanaQuery = it; kanaMode = 0 },
                                        label = { Text("假名搜索歌名") }, singleLine = true)
                                    OutlinedTextField(kanaArtist, { kanaArtist = it; kanaMode = 0 },
                                        label = { Text("假名搜索歌手") }, singleLine = true)
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        listOf("跳过", "自动", "离线").forEachIndexed { i, name ->
                                            PillButton(name, { kanaMode = i; lookupId++ }, selected = kanaMode == i,
                                                enabled = result.review.isEmpty() || i == 0)
                                        }
                                    }
                                    Text("优先 UtaTen，未匹配再查歌ロイド和 marumaru。离线使用 IPADIC。", style = MaterialTheme.typography.bodySmall)
                                    if (kanaMessage.isNotEmpty()) Text(kanaMessage)
                                    pageLink?.let { link ->
                                        PillButton("核对 $site 原页", {
                                            runCatching { web.openUri(link) }.onFailure { kanaMessage = "无法打开浏览器" }
                                        })
                                    }
                                }
                                Text("合并预览")
                            }
                            if (result.review.isNotEmpty()) item {
                                Text("未匹配 ${result.review.size} 行 · 选译句后点对应原文，或只合并已匹配的译文")
                                TextButton(onClick = {
                                    assigned = assigned + result.review.associate { it.index to LyricFusion.SKIP }
                                    pendingLine = null
                                }) { Text("跳过全部未匹配行") }
                            }
                            if (assigned.isNotEmpty()) item {
                                PillButton("重置手动对齐", { assigned = emptyMap(); pendingLine = null })
                            }
                            items(result.review) { issue ->
                                Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium,
                                    color = if (pendingLine == issue.index) MaterialTheme.colorScheme.secondaryContainer
                                        else MaterialTheme.colorScheme.surfaceVariant) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(issue.description, Modifier.weight(1f).clickable {
                                            pendingLine = issue.index
                                        }.padding(12.dp))
                                        TextButton(onClick = {
                                            assigned = assigned + (issue.index to LyricFusion.SKIP)
                                            pendingLine = null
                                        }) { Text("跳过") }
                                    }
                                }
                            }
                            itemsIndexed(result.lines) { index, line ->
                                Column(Modifier.fillMaxWidth().clickable(enabled = pendingLine != null) {
                                    pendingLine?.let { assigned = assigned + (it to index) }
                                    pendingLine = null
                                }.padding(vertical = 4.dp)) {
                                    if (line.rubies.isNotEmpty()) Text(
                                        line.rubies.joinToString("  ") { "${it.base}（${it.reading}）" },
                                        fontSize = 12.sp, color = MaterialTheme.colorScheme.secondary
                                    )
                                    Text(line.original)
                                    line.translation?.takeIf(LyricFusion::isTranslation)?.let { Text(it, fontSize = 13.sp, color = MaterialTheme.colorScheme.primary) }
                                }
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PillButton("应用到草稿", { apply(tag, result?.xml, false, summary) }, enabled = valid)
                        if (needsLyrics) PillButton("继续编辑", { apply(tag, result?.xml, true, summary) }, enabled = valid)
                    }
                }
            }
        }
    }
}
