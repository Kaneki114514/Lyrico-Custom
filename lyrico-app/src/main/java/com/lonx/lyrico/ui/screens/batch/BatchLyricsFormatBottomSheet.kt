package com.lonx.lyrico.ui.screens.batch

import androidx.compose.runtime.Composable
import com.lonx.lyrico.data.settings.UiEngine
import com.lonx.lyrico.ui.theme.LocalUiEngine


@Composable
fun BatchLyricsFormatBottomSheet(
    batchLyricsFormatUiState: BatchLyricsFormatUiState,
    onDismissRequest: () -> Unit,
    onDismissFinished: () -> Unit,
    onAbort: () -> Unit,
    onDetails: (String) -> Unit = {},
) {
    if (LocalUiEngine.current == UiEngine.SALT) {
        BatchLyricsFormatSaltSheet(batchLyricsFormatUiState, onDismissRequest, onDismissFinished, onAbort, onDetails)
    } else {
        BatchLyricsFormatMiuixSheet(batchLyricsFormatUiState, onDismissRequest, onDismissFinished, onAbort, onDetails)
    }
}
