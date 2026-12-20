package com.lonx.lyrico.ui.screens.edit

import androidx.compose.ui.Alignment
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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
import com.lonx.lyrico.domain.ttmlstudio.FusionPipeline
import com.lonx.lyrico.domain.ttmlstudio.StudioTracks
import com.lonx.lyrico.platform.artwork.decodeAlbumArtwork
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
    var expanded by mutableStateOf(false)
    var job: Job? = null
    var explicitVersion by mutableStateOf(false)
    fun reset() {
        job?.cancel()
        explicitVersion = false
        selected = null
        expanded = false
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
    val cache = remember(title, artist, tracks, tagsOnly) { StudioCache<Triple<String, String, String>, List<Hit>>(16) }
    fun search(slot: Slot, automatic: Boolean = false, page: Int = 1) {
        slot.page = page
        val region = slot.region
        slot.reset()
        val (queryTitle, queryArtist) = slot.query
        val keyword = "$queryTitle $queryArtist".trim().takeIf { it.isNotEmpty() } ?: return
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
                var fallback: Pair<String, List<Hit>>? = null
                for (source in chain) {
                    ensureActive()
                    slot.source = source.id
                    val role = if (source.id == FusionCandidates.QQ && !tagsOnly) Part.Original else slot.part
                    val key = Triple("$role/${source.id}/$region/$page", queryTitle, queryArtist)
                    val response = runCatching {
                        cache.get(key, { it.isNotEmpty() }) {
                            withTimeout(if (source.id == APPLE || slot.part == Part.Translation) 26000L else 15000L) {
                                FusionCandidates.search(source, keyword, queryTitle, queryArtist, region, page,
                                    tagsOnly || source.capabilities.usesSongSearchForLyricsCandidates(),
                                    role == Part.Translation, verifyTranslations = role == Part.Translation)
                            }
                        }
                    }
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
        slots.filter { it.enabled && !it.busy && it.hits.isEmpty() && options(it.part).isNotEmpty() }
            .forEach { search(it, automatic = true) }
    }
    val tag = slots[0].selected?.song.takeIf { slots[0].enabled }
    val original = slots[1].selected.takeIf { slots[1].enabled }
    val right = slots[2]
    val follow = original != null && right.enabled && !right.explicitVersion &&
        right.source == original.song.pluginId && right.query == slots[1].query &&
        right.region == slots[1].region && right.page == slots[1].page
    val translation = if (follow) original else right.selected.takeIf { right.enabled }
    val localOnly = !tagsOnly && !slots[1].enabled && !right.enabled && local.isNotBlank()
    val canAddCredits = original?.song?.pluginId == APPLE && translation?.song?.pluginId == FusionCandidates.QQ
    var keepCredits by remember(title, artist) { mutableStateOf(true) }
    val lyricsReady = original != null || translation != null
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
    val client: okhttp3.OkHttpClient = koinInject()
    var available by remember(preview, tracks) { mutableStateOf<String?>(null) }
    var finished by remember(preview, tracks, coverBytes) { mutableStateOf<FusionPipeline.Result?>(null) }
    var finishing by remember(preview) { mutableStateOf(false) }
    val resources = remember(title, artist, coverBytes) { FusionPipeline.Resources() }
    LaunchedEffect(preview, tracks, coverBytes) {
        val draft = preview ?: return@LaunchedEffect
        finishing = true
        try {
            available = StudioWork.compute { tracks.output(draft.xml) }
            delay(180L)
            val cover = StudioWork.compute { resources.artwork { decodeAlbumArtwork(coverBytes) } }
            finished = FusionPipeline.finish(draft, title, artist, client, cover, tracks, resources)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            problem = e.message ?: "合并失败"
        } finally { if (currentCoroutineContext().isActive) finishing = false }
    }
    val result = preview
    val draftXml = if (localOnly) local else finished?.xml ?: available
    val valid = if (tagsOnly) tag != null else draftXml != null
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
                    LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        slots.filter { tagsOnly == (it.part == Part.Tags) && (it.part != Part.Translation || tracks.translated) }.forEach { slot ->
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
                                if (slot === right && follow && !slot.expanded) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text("沿用原文版本的完整歌词", Modifier.weight(1f))
                                        TextButton(onClick = { slot.expanded = true }) { Text("更换版本") }
                                    }
                                } else if (slot.enabled) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        OutlinedTextField(slot.name, { slot.reset(); slot.name = it }, Modifier.weight(1.25f),
                                            label = { Text("歌名") }, singleLine = true)
                                        Spacer(Modifier.width(6.dp))
                                        OutlinedTextField(slot.singer, { slot.reset(); slot.singer = it }, Modifier.weight(1f),
                                            label = { Text("歌手") }, singleLine = true)
                                        TextButton(onClick = { search(slot) }, enabled = !slot.busy &&
                                            (slot.name.isNotBlank() || slot.singer.isNotBlank())) { Text("搜索") }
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
                                    if (slot.part == Part.Translation && !slot.busy && slot.status.isNotEmpty() && slot.hits.isEmpty()) {
                                        choices.filter { it.id != slot.source }.take(3).forEach { other ->
                                            TextButton(onClick = { slot.source = other.id; slot.region = null; search(slot) }) {
                                                Text("改用${other.name}搜索")
                                            }
                                        }
                                    }
                                    if (slot.selected != null && slot.hits.size > 1) {
                                        TextButton(onClick = { slot.expanded = !slot.expanded }) {
                                            Text(if (slot.expanded) "收起其他版本" else "更换版本（${slot.hits.size}）")
                                        }
                                    }
                                }
                            }
                            val shown = if (slot === right && follow && !slot.expanded) emptyList()
                                else if (slot.selected == null || slot.expanded) slot.hits else listOfNotNull(slot.selected)
                            items(shown) { hit ->
                                val song = hit.song
                                val selected = if (slot === right && follow) hit == original else hit == slot.selected
                                Surface(Modifier.fillMaxWidth().clickable {
                                    slot.selected = hit
                                    slot.explicitVersion = true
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
                        if (canAddCredits) item("qq-credits") {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text("保留 QQ 音乐片头")
                                    Text("歌名、歌手和词曲署名", style = MaterialTheme.typography.bodySmall)
                                }
                                Switch(checked = keepCredits, onCheckedChange = { keepCredits = it })
                            }
                        }
                        if (loading) item { Text("正在按原文时间轴合并…") }
                        if (problem.isNotBlank()) item { Text(problem) }
                        if (finishing) item {
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                            if (available != null) Text("假名和配色处理中，可先使用当前歌词", style = MaterialTheme.typography.bodySmall)
                        }
                        if (result != null && result.review.isNotEmpty()) {
                            item { Text("未合并 · ${result.review.size} 句（继续时跳过）", style = MaterialTheme.typography.titleMedium) }
                            items(result.review) { issue ->
                                Surface(Modifier.fillMaxWidth().clickable { pendingLine = issue.index },
                                    shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceVariant) {
                                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f)) {
                                            Text("$donorName · 匹配用原文", style = MaterialTheme.typography.labelSmall)
                                            Text(issue.description.substringBefore("\n"))
                                            Text(issue.description.substringAfter("\n"), color = MaterialTheme.colorScheme.primary)
                                        }
                                        Text("编辑 ›", color = MaterialTheme.colorScheme.primary)
                                    }
                                }
                            }
                        }
                        if (assigned.isNotEmpty()) item {
                            TextButton(onClick = { assigned = emptyMap(); edits = emptyMap(); pendingLine = null }) {
                                Text("撤销手动合并")
                            }
                        }
                        finished?.let { final ->
                            final.message?.let { note -> item { Text(note, style = MaterialTheme.typography.bodySmall) } }
                            if (final.pending.isNotEmpty()) {
                                item { Text("待补假名 · ${final.pending.size} 句") }
                                items(final.pending) { line ->
                                    TextButton(onClick = { apply(tag, final.xml, true, summary, line.lineKey) }) {
                                        Text(line.original, Modifier.weight(1f))
                                        Text("编辑 ›")
                                    }
                                }
                            } else if (final.message == null) item { Text("已合并 · ${result?.lines?.size ?: 0} 行") }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PillButton("应用到草稿", { apply(tag, draftXml, false, summary, null) }, Modifier.weight(1f), enabled = valid)
                        if (!tagsOnly) PillButton(if (draftXml == null && local.isBlank()) "手动编辑" else "继续编辑", {
                            apply(null, if (localOnly) null else draftXml, true, if (draftXml == null) "" else summary, null)
                        }, Modifier.weight(1f), selected = true)
                    }
                }
            }
        }
    }
}
