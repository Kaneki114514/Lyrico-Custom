package com.lonx.lyrico.ui.screens.edit

import androidx.compose.runtime.*
import com.lonx.lyrico.data.song.tag.LyricBackups
import com.lonx.lyrico.data.song.tag.isExtraLyric
import com.lonx.lyrico.ui.components.button.PillButton
import androidx.compose.ui.platform.LocalContext
import com.lonx.lyrico.domain.ttmlstudio.StudioDraft
import com.lonx.lyrico.domain.ttmlstudio.TtmlPreviewLine
import com.lonx.lyrico.ui.components.editor.rememberEditorTextFieldState
import com.lonx.lyrico.ui.components.sheet.ActionBottomSheet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun rememberStudioPreview(raw: String): List<TtmlPreviewLine>? {
    if (raw.isBlank()) return emptyList()
    return key(raw) {
        produceState<List<TtmlPreviewLine>?>(null) {
            value = withContext(Dispatchers.Default) {
                runCatching {
                    val display = if (raw.contains('[') && !raw.trimStart().startsWith("<")) {
                        val result = com.lonx.lyrico.domain.lyrics.LyricsFormatConverter.convert(
                            raw, com.lonx.lyrico.data.lyrics.LyricsFormat.TTML)
                        (result as? com.lonx.lyrico.domain.lyrics.LyricsProcessingResult.Changed)?.text ?: raw
                    } else raw
                    StudioDraft.displayLines(display)
                }.getOrElse { runCatching { StudioDraft.displayLines(raw) }.getOrDefault(emptyList()) }
            }
        }.value
    }
}

@Composable
internal fun EmbeddedTracks(state: EditMetadataUiState, update: (Int, String) -> Unit,
    remove: (String) -> Unit, restore: (String) -> Unit, load: (String) -> Unit, close: () -> Unit) {
    val context = LocalContext.current
    val sync = state.syncLyrics
    val uri = state.songInfo?.uriString
    val tracks = (state.originalTagData?.customFields.orEmpty() + state.editingTagData?.customFields.orEmpty())
        .filter { isExtraLyric(it.key) }.distinctBy { it.key.uppercase() }
    var visible by remember { mutableStateOf(true) }
    ActionBottomSheet(show = visible, title = "内嵌轨 · 请与标签分开保存",
        onDismissRequest = { visible = false }, onDismissFinished = close) {
        val backups by produceState<List<Pair<String, String>>?>(null, uri) {
            value = if (uri == null) emptyList() else listOf("" to "最近批量备份", "#external" to "外置 TTML 备份")
                .mapNotNull { (suffix, label) ->
                    runCatching { LyricBackups.latest(context, uri + suffix) }.getOrNull()?.takeUnless { it == state.editingTagData?.lyrics }
                        ?.let { label to it }
                }
        }
        if (sync == null && tracks.isEmpty() && backups?.isEmpty() == true)
            PillButton("没有其他歌词或备份，返回", { visible = false })
        backups?.forEach { (label, raw) ->
            PillButton("载入$label 到草稿", { load(raw); visible = false })
        }
        tracks.forEach { track ->
            key(track.key) {
                val current = state.editingTagData?.customFields?.firstOrNull { it.key.equals(track.key, true) }
                if (current == null) PillButton("撤销删除 · ${track.key}", { restore(track.key) })
                else {
                    var expanded by remember { mutableStateOf(false) }
                    PillButton("内嵌歌词 · ${track.key}", { expanded = !expanded }, selected = expanded)
                    if (expanded) {
                        rememberStudioPreview(current.value)?.take(5)?.forEach { line ->
                            StyledDraftLine(line, com.lonx.lyrico.ui.components.StudioColors.ink, true)
                        }
                        PillButton("载入主歌词草稿", { load(current.value); visible = false })
                        PillButton("删除本轨 · 保存后生效", { remove(track.key) })
                    }
                }
            }
        }
        sync ?: return@ActionBottomSheet
        sync.keys.forEachIndexed { index, label ->
            key(label, index) {
                var expanded by remember { mutableStateOf(index == 0) }
                PillButton(if (sync.draft[index].isEmpty()) "撤销删除" else "删除本轨 · 保存后生效",
                    { update(index, if (sync.draft[index].isEmpty()) sync.original[index] else "") })
                val field = rememberEditorTextFieldState(value = sync.draft[index], onValueChange = { update(index, it) })
                MetadataInputField(label, field, expanded, { expanded = it },
                    isModified = sync.draft[index] != sync.original[index],
                    onRevert = { update(index, sync.original[index]) })
            }
        }
    }
}
