@file:OptIn(com.moriafly.salt.ui.UnstableSaltUiApi::class)

package com.lonx.lyrico.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lonx.lyrico.data.settings.UiEngine
import com.lonx.lyrico.ui.theme.LocalUiEngine
import com.moriafly.salt.ui.SaltTheme
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal object Workbench {
    val accent: Color @Composable get() = if (LocalUiEngine.current == UiEngine.SALT)
        SaltTheme.colors.highlight else MiuixTheme.colorScheme.primary
    val ink: Color @Composable get() = if (LocalUiEngine.current == UiEngine.SALT)
        SaltTheme.colors.text else MiuixTheme.colorScheme.onSurface
    val background: Color @Composable get() = if (LocalUiEngine.current == UiEngine.SALT)
        SaltTheme.colors.background else MiuixTheme.colorScheme.background
    val card = RoundedCornerShape(20.dp)
    val inset = 16.dp
}

@Composable
internal fun WorkbenchTabs(labels: List<String>, selected: Int, modifier: Modifier = Modifier,
                           ink: Color = Workbench.ink, enabled: Boolean = true,
                           fraction: Float? = null, tint: Color = Workbench.accent,
                           onSelect: (Int) -> Unit) {
    if (labels.isEmpty()) return
    val accent by animateColorAsState(tint, label = "album accent")
    val contrast = if (accent.luminance() > .179f) Color.Black else Color.White
    val animated by animateFloatAsState(selected.toFloat(), label = "active tab")
    val position = (fraction?.let { selected + it } ?: animated).coerceIn(0f, labels.lastIndex.toFloat())
    BoxWithConstraints(modifier.fillMaxWidth().selectableGroup().clip(Workbench.card)
        .background(ink.copy(alpha = .075f)).padding(4.dp)) {
        val width = maxWidth / labels.size
        Box(Modifier.matchParentSize()) { Box(Modifier.offset(x = width * position).width(width).fillMaxHeight()
            .background(accent, RoundedCornerShape(16.dp))) }
        Row(Modifier.fillMaxWidth()) {
            labels.forEachIndexed { i, text ->
                val foreground by animateColorAsState(if (i == selected) contrast else ink, label = "tab ink")
                Box(Modifier.weight(1f).clip(RoundedCornerShape(16.dp))
                    .selectable(i == selected, enabled = enabled, role = Role.Tab) { onSelect(i) }
                    .heightIn(min = 48.dp).padding(horizontal = 6.dp), contentAlignment = Alignment.Center) {
                    Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis, color = foreground,
                        fontSize = 14.sp, fontWeight = if (i == selected) FontWeight.SemiBold else FontWeight.Medium)
                }
            }
        }
    }
}
