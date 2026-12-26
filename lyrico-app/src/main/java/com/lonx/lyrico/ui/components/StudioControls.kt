package com.lonx.lyrico.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lonx.lyrico.data.settings.UiEngine
import com.lonx.lyrico.ui.theme.LocalUiEngine
import com.lonx.lyrico.ui.components.editor.EditorIconAction
import com.lonx.lyrico.ui.components.icons.LucideIcons
import com.lonx.lyrico.ui.components.tabs.AppTabs
import com.moriafly.salt.ui.SaltTheme
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal object StudioColors {
    val accent: Color @Composable get() = if (LocalUiEngine.current == UiEngine.SALT)
        SaltTheme.colors.highlight else MiuixTheme.colorScheme.primary
    val ink: Color @Composable get() = if (LocalUiEngine.current == UiEngine.SALT)
        SaltTheme.colors.text else MiuixTheme.colorScheme.onSurface
    val background: Color @Composable get() = if (LocalUiEngine.current == UiEngine.SALT)
        SaltTheme.colors.background else MiuixTheme.colorScheme.background
}

@Composable
internal fun StudioLayout(
    modifier: Modifier,
    header: @Composable () -> Unit,
    floating: @Composable BoxScope.() -> Unit = {},
    body: @Composable () -> Unit,
) {
    Column(modifier) {
        header()
        Box(Modifier.weight(1f)) { body() }
        Box(Modifier.fillMaxWidth()) { floating() }
    }
}

@Composable
internal fun StudioAction(icon: ImageVector, label: String, modifier: Modifier = Modifier,
    enabled: Boolean = true, onClick: () -> Unit) {
    Box(modifier) { EditorIconAction(icon, label, onClick, enabled) }
}

@Composable
internal fun StudioTabs(labels: List<String>, selected: Int, modifier: Modifier = Modifier,
    enabled: Boolean = true, onSelect: (Int) -> Unit) {
    AppTabs(labels, selected, { if (enabled) onSelect(it) }, modifier, PaddingValues(0.dp))
}

@Composable
internal fun StudioNavigation(title: String, labels: List<String>, selected: Int, back: () -> Unit,
    confirm: () -> Unit, canConfirm: Boolean, confirmLabel: String,
    tabsEnabled: Boolean, onSelect: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(12.dp, 6.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        EditorIconAction(LucideIcons.ArrowLeft, "返回", back)
        StudioTabs(labels, selected, Modifier.weight(1f), tabsEnabled, onSelect)
        EditorIconAction(LucideIcons.Check, confirmLabel, confirm, canConfirm)
    }
    Text(title, Modifier.padding(horizontal = 16.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
        color = StudioColors.ink)
}
