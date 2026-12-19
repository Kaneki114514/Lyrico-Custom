package com.lonx.lyrico.ui.screens.edit

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import com.lonx.audiotag.model.frontCoverOrFallback
import com.lonx.lyrico.platform.artwork.decodeAlbumArtwork
import com.lonx.lyrico.domain.ttmlstudio.AmllCoverColor
import com.lonx.lyrico.data.song.tag.LyricBackups
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.res.stringResource
import com.lonx.audiotag.model.AudioTagData
import com.lonx.audiotag.model.CustomTagField
import com.lonx.lyrico.R
import com.lonx.lyrico.data.editfield.EditFieldBlock
import com.lonx.lyrico.data.editfield.EditFieldDefinition
import com.lonx.lyrico.data.editfield.EditFieldKind
import com.lonx.lyrico.data.editfield.EditFieldRegistry
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import com.lonx.lyrico.ui.components.editor.rememberEditorTextFieldState
import com.lonx.lyrico.ui.components.button.PillButton
import com.lonx.lyrico.ui.components.button.PillButtonDefaults
import com.lonx.lyrico.ui.components.button.PillButtonSize
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import com.lonx.lyrico.ui.theme.LocalUiEngine
import com.lonx.lyrico.data.settings.UiEngine
import com.moriafly.salt.ui.SaltTheme
import top.yukonga.miuix.kmp.theme.MiuixTheme
import com.lonx.lyrico.ui.components.editor.TagEditorFieldDefaults



internal class EditMetadataFieldsState(
    val uiState: EditMetadataUiState,
    val collapsedFields: Set<String>,
    val editingTagData: AudioTagData?,
    val originalTagData: AudioTagData?,
    val fieldBlocks: List<EditFieldBlock>,
    val simpleTextFields: Map<String, SimpleTextField>,
    val lyricsState: TextFieldState,
    val trackNumberState: TextFieldState,
    val discNumberState: TextFieldState,
    val picturePages: List<PicturePagerItem>,
    val coverPagerState: PagerState,
    val fieldUndo: EditMetadataUndoState,
)

internal class EditMetadataFieldsActions(
    val onFieldExpandedChange: (String, Boolean) -> Unit,
    val onCustomValueChange: (String, String) -> Unit,
    val onCustomRemove: (String) -> Unit,
    val onCustomRevert: (String, CustomTagField?, String) -> Unit,
    val onRatingChange: (Int) -> Unit,
    val onLyricsRevert: () -> Unit,
    val onTrackRevert: () -> Unit,
    val onDiscRevert: () -> Unit,
    val onSimpleRevert: (EditFieldDefinition, SimpleTextField) -> Unit,
    val onShowLyricsOptions: () -> Unit,
    val restoreLyrics: (String) -> Unit,
    val onSyncEdit: (Int, String) -> Unit,
)

internal fun LazyListScope.editMetadataFieldItems(
    state: EditMetadataFieldsState,
    actions: EditMetadataFieldsActions,
    replayGainHeader: @Composable () -> Unit,
    page: Int,
    selectPage: (Int) -> Unit,
) {
    state.fieldBlocks.filter { it.kind == EditFieldKind.Cover }.forEach { cover ->
        item(key = cover.key) { EditMetadataFieldBlock(state, actions, cover) }
    }
    val sections = state.fieldBlocks.filterNot { it.kind == EditFieldKind.Cover }.groupBy {
        when {
            it.kind == EditFieldKind.ReplayGain -> 2
            it.fields.first().code == "lyrics" -> 1
            else -> 0
        }
    }
    val active = page.takeIf { it in sections } ?: sections.keys.minOrNull() ?: return
    item(key = "editor-sections") {
        val bytes = state.editingTagData?.pictures?.frontCoverOrFallback()?.data
        val tint by produceState<Color?>(null, bytes) {
            value = withContext(Dispatchers.Default) {
                decodeAlbumArtwork(bytes)?.let(AmllCoverColor::dominant)?.let { Color(it) }
            }
        }
        val base = if (LocalUiEngine.current == UiEngine.SALT) SaltTheme.colors.highlight else MiuixTheme.colorScheme.primary
        val accent by androidx.compose.animation.animateColorAsState(tint ?: base, label = "albumAccent")
        val ink = if (accent.luminance() > 0.179f) Color.Black else Color.White
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)
            .clip(CircleShape).background(accent.copy(alpha = 0.12f)).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("数据", "歌词", "回放增益").forEachIndexed { i, label ->
                if (i in sections) PillButton(label, { selectPage(i) }, Modifier.weight(1f),
                    selected = active == i, colors = PillButtonDefaults.colors(selectedContainerColor = accent, selectedContentColor = ink), style = PillButtonDefaults.style(PillButtonSize.Small))
            }
        }
    }
    sections[active].orEmpty().forEach { block ->
        item(key = block.key) {
            Column {
                if (block.kind == EditFieldKind.ReplayGain) replayGainHeader()
                EditMetadataFieldBlock(state, actions, block)
            }
        }
    }
}

@Composable
private fun EditMetadataFieldBlock(
    state: EditMetadataFieldsState,
    actions: EditMetadataFieldsActions,
    block: EditFieldBlock,
) {
    val uiState = state.uiState
    val editingTagData = state.editingTagData
    val originalTagData = state.originalTagData
    val definition = block.fields.first()
    when {
        definition.custom -> {
            val key = requireNotNull(EditFieldRegistry.customTagKeyOf(definition.code))
            val field = editingTagData?.customFields.orEmpty()
                .firstOrNull { it.key.equals(key, ignoreCase = true) }?.copy(key = key)
                ?: CustomTagField(key = key, value = "")
            val originalField = originalTagData?.customFields.orEmpty()
                .firstOrNull { it.key.equals(key, ignoreCase = true) }?.copy(key = key)
            val previousField = editingTagData?.customFields.orEmpty()
                .firstOrNull { it.key.equals(key, ignoreCase = true) }?.copy(key = key)
            CustomMetadataFieldEditor(
                field = field,
                expanded = definition.code !in state.collapsedFields,
                onExpandedChange = { actions.onFieldExpandedChange(definition.code, it) },
                label = definition.customTagTitle,
                isModified = originalField?.let { field != it } ?: field.value.isNotEmpty(),
                onValueChange = { newValue -> actions.onCustomValueChange(key, newValue) },
                onRemove = { actions.onCustomRemove(key) },
                onRevert = { actions.onCustomRevert(key, previousField, definition.code) },
                onCancelUndo = state.fieldUndo.restoreAction(definition.code),
            )
        }
        block.kind == EditFieldKind.Cover -> CoverSection(
            coverUri = uiState.coverUri,
            title = editingTagData?.title
                ?: uiState.songInfo?.tagData?.fileName?.substringBeforeLast(".") ?: "",
            artist = editingTagData?.artist ?: "",
            pages = state.picturePages,
            pagerState = state.coverPagerState,
        )
        definition.code == "rating" -> RatingField(
            rating = editingTagData?.rating,
            onRatingChange = actions.onRatingChange,
        )
        definition.code == "lyrics" -> {
            val ctx = LocalContext.current
            val songUri = uiState.songInfo?.uriString
            val backup by produceState<String?>(null, songUri) {
                value = null
                if (songUri != null) value = runCatching { LyricBackups.latest(ctx, songUri) }.getOrNull()
            }
            backup?.takeIf { it != editingTagData?.lyrics }?.let { old ->
                PillButton("载入最近批量备份到草稿", { actions.restoreLyrics(old) },
                    style = PillButtonDefaults.style(PillButtonSize.Small))
            }
            var embedded by rememberSaveable(uiState.songInfo?.uriString) { mutableStateOf(false) }
            uiState.syncLyrics?.let { sync ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    PillButton("主歌词", { embedded = false }, selected = !embedded)
                    PillButton("内嵌轨 · ${sync.draft.size}", { embedded = true }, selected = embedded)
                }
                if (embedded)
                sync.draft.forEachIndexed { index, text ->
                    androidx.compose.runtime.key(uiState.songInfo?.uriString, sync.keys[index], index) {
                        PillButton(if (text.isEmpty()) "撤销删除" else "删除本轨 · 保存后生效",
                            { actions.onSyncEdit(index, if (text.isEmpty()) sync.original[index] else "") },
                            style = PillButtonDefaults.style(PillButtonSize.Small))
                        val expanded = remember { mutableStateOf(false) }
                        val track = sync.keys[index]
                        val language = track.substringBefore('/')
                        val description = track.substringAfter('/').substringAfter('/').take(40)
                        val plain = track.substringAfter('/').startsWith("USLT/")
                        val unit = if (sync.keys[index].substringAfter('/').startsWith("2/")) "毫秒" else "帧"
                        val number = if (sync.draft.size > 1) " ${index + 1}" else ""
                        MetadataInputField(
                            label = if (plain) "文本歌词$number · USLT · $language $description"
                                else "同步歌词$number · SYLT（$unit）· $language $description",
                            state = rememberEditorTextFieldState(value = text,
                                onValueChange = { actions.onSyncEdit(index, it) }),
                            expanded = expanded.value,
                            onExpandedChange = { expanded.value = it },
                            textStyle = TagEditorFieldDefaults.compactTextStyle(),
                            isModified = text != sync.original[index],
                            onRevert = { actions.onSyncEdit(index, sync.original[index]) },
                        )
                    }
                }
            }
            if (!embedded || uiState.syncLyrics == null) MetadataInputField(
            expanded = definition.code !in state.collapsedFields,
            onExpandedChange = { actions.onFieldExpandedChange(definition.code, it) },
            label = stringResource(R.string.label_lyrics),
            state = state.lyricsState,
            textStyle = TagEditorFieldDefaults.compactTextStyle(),
            isModified = !editingTagData?.lyrics.isEqualIgnoringBlank(originalTagData?.lyrics),
            onRevert = actions.onLyricsRevert,
            onCancelUndo = state.fieldUndo.restoreAction(definition.code),
            actionButtons = {
                if (LocalUiEngine.current == UiEngine.SALT) {
                    PillButton(
                        text = "歌词编辑",
                        onClick = actions.onShowLyricsOptions,
                        colors = PillButtonDefaults.colors(
                            containerColor = SaltTheme.colors.highlight,
                            contentColor = SaltTheme.colors.onHighlight,
                        ),
                        style = PillButtonDefaults.style(PillButtonSize.Small),
                    )
                } else {
                    Box(Modifier.clip(CircleShape).background(MiuixTheme.colorScheme.primary)
                        .clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = actions.onShowLyricsOptions)
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                        contentAlignment = Alignment.Center) {
                        top.yukonga.miuix.kmp.basic.Text("歌词编辑", color = MiuixTheme.colorScheme.onPrimary,
                            fontWeight = FontWeight.Medium, fontSize = 11.sp)
                    }
                }
            },
        )
        }
        definition.code == "track_number" -> MetadataInputField(
            expanded = definition.code !in state.collapsedFields,
            onExpandedChange = { actions.onFieldExpandedChange(definition.code, it) },
            label = stringResource(R.string.label_track_number),
            state = state.trackNumberState,
            isModified = !editingTagData?.trackNumber.isEqualIgnoringBlank(originalTagData?.trackNumber),
            onRevert = actions.onTrackRevert,
            onCancelUndo = state.fieldUndo.restoreAction(definition.code),
        )
        definition.code == "disc_number" -> MetadataInputField(
            expanded = definition.code !in state.collapsedFields,
            onExpandedChange = { actions.onFieldExpandedChange(definition.code, it) },
            label = stringResource(R.string.label_disc_number),
            state = state.discNumberState,
            isModified = editingTagData?.discNumber != originalTagData?.discNumber,
            onRevert = actions.onDiscRevert,
            onCancelUndo = state.fieldUndo.restoreAction(definition.code),
        )
        definition.simpleTextInput -> block.fields.forEach { textDefinition ->
            val field = state.simpleTextFields.getValue(textDefinition.code)
            MetadataInputField(
                expanded = textDefinition.code !in state.collapsedFields,
                onExpandedChange = { actions.onFieldExpandedChange(textDefinition.code, it) },
                label = stringResource(textDefinition.titleRes),
                state = field.state,
                isModified = !editedValue(editingTagData, field)
                    .isEqualIgnoringBlank(editedValue(originalTagData, field)),
                onRevert = { actions.onSimpleRevert(textDefinition, field) },
                onCancelUndo = state.fieldUndo.restoreAction(textDefinition.code),
            )
        }
    }
}
