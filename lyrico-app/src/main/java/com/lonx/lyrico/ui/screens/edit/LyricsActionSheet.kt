package com.lonx.lyrico.ui.screens.edit

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.lonx.lyrico.R
import com.lonx.lyrico.data.lyrics.LyricsOperation
import com.lonx.lyrico.ui.components.editor.EditorSheet
import com.lonx.lyrico.ui.components.icons.LucideIcons
import com.lonx.lyrico.ui.components.icons.PreferenceIconTone
import com.lonx.lyrico.ui.components.lyrics.LyricsOrganizationMenu
import com.lonx.lyrico.ui.components.sheet.ItemMenuAction


@Composable
internal fun LyricsActionSheet(
    show: Boolean,
    onDismissRequest: () -> Unit,
    hasLyricsSearchSources: Boolean,
    onSearchLyrics: () -> Unit,
    onImportLyrics: () -> Unit,
    hasLyrics: Boolean,
    onExportLyrics: () -> Unit,
    onConvertSimplifiedToTraditional: () -> Unit,
    onConvertTraditionalToSimplified: () -> Unit,
    onAdjustOffset: () -> Unit,
    onConvertFormat: () -> Unit,
    onOrganizeLyrics: (LyricsOperation) -> Unit,
    onViewPlainLyrics: () -> Unit,
    onOpenTtmlStudio: () -> Unit,
    toolsOnly: Boolean = false,
) {
    EditorSheet(
        show = show,
        enableNestedScroll = false,
        title = if (toolsOnly) "格式、偏移与整理" else stringResource(R.string.action_lyrics_options),
        onDismissRequest = onDismissRequest,
    ) {
        Column(modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
            EditorMenuGroup {
                LyricsActionItems(
                    hasLyricsSearchSources, onSearchLyrics, onImportLyrics, hasLyrics,
                    onExportLyrics, onConvertSimplifiedToTraditional, onConvertTraditionalToSimplified,
                    onAdjustOffset, onConvertFormat, onOrganizeLyrics, onViewPlainLyrics,
                    onOpenTtmlStudio, toolsOnly,
                )
            }
        }
    }
}

@Composable
internal fun LyricsActionItems(
    hasLyricsSearchSources: Boolean,
    onSearchLyrics: () -> Unit,
    onImportLyrics: () -> Unit,
    hasLyrics: Boolean,
    onExportLyrics: () -> Unit,
    onConvertSimplifiedToTraditional: () -> Unit,
    onConvertTraditionalToSimplified: () -> Unit,
    onAdjustOffset: () -> Unit,
    onConvertFormat: () -> Unit,
    onOrganizeLyrics: (LyricsOperation) -> Unit,
    onViewPlainLyrics: () -> Unit,
    onOpenTtmlStudio: () -> Unit,
    toolsOnly: Boolean = false,
) {
    if (!toolsOnly && hasLyricsSearchSources) {
        ItemMenuAction(
            icon = LucideIcons.Search, tone = PreferenceIconTone.Appearance,
            title = stringResource(R.string.action_search_lyrics), onClick = onSearchLyrics,
        )
    }
    if (!toolsOnly) ItemMenuAction(
        icon = LucideIcons.FileDown, tone = PreferenceIconTone.Tools,
        title = stringResource(R.string.action_import_lyrics), onClick = onImportLyrics,
    )
    if (hasLyrics) {
        if (!toolsOnly) ItemMenuAction(
            icon = LucideIcons.Convert, tone = PreferenceIconTone.Pink,
            title = stringResource(R.string.ttml_studio_entry), onClick = onOpenTtmlStudio,
        )
        if (!toolsOnly) ItemMenuAction(
            icon = LucideIcons.FileUp, tone = PreferenceIconTone.Library,
            title = stringResource(R.string.action_export_lyrics), onClick = onExportLyrics,
        )
        ItemMenuAction(
            icon = LucideIcons.Languages, tone = PreferenceIconTone.Lyrics,
            title = stringResource(R.string.chinese_conversion_mode_simplified_to_traditional),
            onClick = onConvertSimplifiedToTraditional,
        )
        ItemMenuAction(
            icon = LucideIcons.Languages, tone = PreferenceIconTone.Pink,
            title = stringResource(R.string.chinese_conversion_mode_traditional_to_simplified),
            onClick = onConvertTraditionalToSimplified,
        )
        ItemMenuAction(
            icon = LucideIcons.Timing, tone = PreferenceIconTone.Teal,
            title = stringResource(R.string.offset_adjust_hint), onClick = onAdjustOffset,
        )
        ItemMenuAction(
            icon = LucideIcons.Convert, tone = PreferenceIconTone.Orange,
            title = stringResource(R.string.lyrics_convert), onClick = onConvertFormat,
        )
        LyricsOrganizationMenu(onSelect = onOrganizeLyrics) { open ->
            ItemMenuAction(
                icon = LucideIcons.Sort, tone = PreferenceIconTone.Appearance,
                title = stringResource(R.string.lyrics_organize), onClick = open,
            )
        }
        ItemMenuAction(
            icon = LucideIcons.Captions, tone = PreferenceIconTone.Tools,
            title = stringResource(R.string.action_view_plain_lyrics), onClick = onViewPlainLyrics,
        )
    }
}
