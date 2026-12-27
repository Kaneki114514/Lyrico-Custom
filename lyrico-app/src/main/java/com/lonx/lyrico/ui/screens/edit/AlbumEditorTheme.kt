package com.lonx.lyrico.ui.screens.edit

import androidx.compose.foundation.LocalIndication
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.Color
import com.lonx.lyrico.data.settings.ThemeMode
import com.lonx.lyrico.data.settings.UiEngine
import com.lonx.lyrico.domain.ttmlstudio.AmllCoverColor
import com.lonx.lyrico.platform.artwork.decodeAlbumArtwork
import com.lonx.lyrico.ui.theme.LocalUiEngine
import com.lonx.lyrico.ui.theme.LyricoMiuixTheme
import com.lonx.lyrico.ui.theme.LyricoSaltTheme
import com.lonx.lyrico.ui.theme.isDarkTheme
import com.moriafly.salt.ui.SaltTheme
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** One palette per editor, shared by the page, modal searches and Studio. */
@Composable
internal fun AlbumEditorTheme(bytes: ByteArray?, content: @Composable () -> Unit) {
    val dark = isDarkTheme
    val mode = if (dark) ThemeMode.DARK else ThemeMode.LIGHT
    val tint by produceState<Color?>(null, bytes) {
        value = withContext(Dispatchers.Default) {
            decodeAlbumArtwork(bytes)?.let(AmllCoverColor::dominant)?.let { Color(it) }
        }
    }
    if (LocalUiEngine.current == UiEngine.SALT) {
        val seed = tint ?: SaltTheme.colors.highlight
        val color = readableInk(seed, if (dark) Color.Black else Color.White)
        LyricoSaltTheme(mode, color, true, LocalIndication.current, content)
    } else {
        LyricoMiuixTheme(mode, tint ?: MiuixTheme.colorScheme.primary, true) {
            androidx.compose.runtime.CompositionLocalProvider(
                com.lonx.lyrico.ui.components.sheet.LocalEditorWindow provides true,
                content = content,
            )
        }
    }
}
