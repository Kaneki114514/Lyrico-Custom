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
import androidx.compose.ui.graphics.graphicsLayer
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

import androidx.compose.foundation.shape.CornerSize
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import com.lonx.lyrico.data.settings.SaltFloatingBarEffect
import com.lonx.lyrico.ui.components.effect.LocalUiAppearance
import com.lonx.lyrico.ui.components.fab.*
import com.lonx.lyrico.ui.components.icons.LucideIcons
import com.moriafly.salt.ui.bar.FloatingBottomBar
import com.moriafly.salt.ui.bar.FloatingBottomBarItem
import com.moriafly.salt.ui.material.GlassEffect
import com.moriafly.salt.ui.material.glass
import top.yukonga.miuix.kmp.glass.GlassNavigationBar
import top.yukonga.miuix.kmp.glass.GlassNavigationItem
import top.yukonga.miuix.kmp.glass.GlassPopupDefaults
import top.yukonga.miuix.kmp.glass.glassPanel
import top.yukonga.miuix.kmp.material.GlassDefaults
import top.yukonga.miuix.kmp.material.GlassShadows
import top.yukonga.miuix.kmp.material.GlassShape

internal object Workbench {
    val accent: Color @Composable get() = if (LocalUiEngine.current == UiEngine.SALT)
        SaltTheme.colors.highlight else MiuixTheme.colorScheme.primary
    val ink: Color @Composable get() = if (LocalUiEngine.current == UiEngine.SALT)
        SaltTheme.colors.text else MiuixTheme.colorScheme.onSurface
    val background: Color @Composable get() = if (LocalUiEngine.current == UiEngine.SALT)
        SaltTheme.colors.background else MiuixTheme.colorScheme.background
    val card = RoundedCornerShape(14.dp)
    val inset = 16.dp
}

// Only the scrolling pane is recorded. The header cannot sample its own glass.
@Composable
internal fun GlassHeader(
    modifier: Modifier, header: @Composable () -> Unit, body: @Composable (Dp) -> Unit
) {
    val density = LocalDensity.current
    var height by remember { mutableIntStateOf(0) }
    GlassFabBackdrop(modifier, background = { body(with(density) { height.toDp() }) }, overlay = {
        Column(Modifier.fillMaxWidth().onSizeChanged { height = it.height }) { header() }
    })
}

@Composable
private fun GlassFabSurfaceSalt.barEffect(): GlassEffect {
    if (effect is GlassEffect.Solid) return effect
    return when (LocalUiAppearance.current.saltFloatingBar) {
        SaltFloatingBarEffect.REGULAR -> remember { GlassEffect.Regular() }
        SaltFloatingBarEffect.TRANSPARENT -> GlassEffect.Transparent
        else -> effect
    }
}

@Composable
internal fun Modifier.workbenchGlass(radius: Dp = 26.dp, base: Color = Workbench.background): Modifier {
    val shape = RoundedCornerShape(radius)
    val fallback = Modifier.background(androidx.compose.ui.graphics.lerp(base, Workbench.ink, .075f), shape)
    val salt = LocalGlassFabSurfaceSalt.current
    val miuix = LocalGlassFabSurfaceMiuix.current
    return when {
        salt != null && salt.effect !is GlassEffect.Solid ->
            glass(source = salt.source, shape = shape, effect = salt.barEffect())
                .background(base.copy(alpha = if (radius == 0.dp) .82f else .58f), shape)
        miuix != null -> {
            val corner = CornerSize(radius)
            glassPanel(backdrop = miuix, shape = GlassShape(corner, corner, corner, corner),
                style = GlassDefaults.style(base.luminance() < .5f),
                material = GlassPopupDefaults.material(), stroke = GlassPopupDefaults.stroke(),
                shadow = GlassShadows.Float, shading = true, fallback = fallback)
                .background(base.copy(alpha = if (radius == 0.dp) .82f else .58f), shape)
        }
        else -> then(fallback)
    }
}

@Composable
internal fun WorkbenchTabs(labels: List<String>, selected: Int, modifier: Modifier = Modifier,
                           ink: Color = Workbench.ink, enabled: Boolean = true,
                           fraction: Float? = null, tint: Color = Workbench.accent,
                           onSelect: (Int) -> Unit) {
    if (labels.isEmpty()) return
    val icons = labels.map { when (it) {
        "数据" -> LucideIcons.NotebookPen
        "歌词", "预览" -> LucideIcons.Captions
        "回放增益" -> LucideIcons.SlidersHorizontal
        "配色" -> LucideIcons.Image
        else -> null
    } }
    val salt = LocalGlassFabSurfaceSalt.current
    val miuix = LocalGlassFabSurfaceMiuix.current
    if (icons.none { it == null } && (salt != null || miuix != null)) {
        Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            if (salt != null) {
                FloatingBottomBar(modifier = Modifier.fillMaxWidth(), glassSource = salt.source,
                    glassEffect = salt.barEffect()) {
                    labels.forEachIndexed { i, label ->
                        FloatingBottomBarItem(selected = selected == i, onClick = { if (enabled) onSelect(i) },
                            icon = { com.moriafly.salt.ui.Icon(rememberVectorPainter(requireNotNull(icons[i])), null) },
                            label = { com.moriafly.salt.ui.Text(label) })
                    }
                }
            } else if (miuix != null) {
                GlassNavigationBar(items = labels.mapIndexed { i, label ->
                    GlassNavigationItem(requireNotNull(icons[i]), label = label)
                }, selectedIndex = selected, onSelect = { if (enabled) onSelect(it) }, backdrop = miuix)
            }
        }
        return
    }
    val animated by animateFloatAsState(selected.toFloat(), androidx.compose.animation.core.spring(.86f, 540f), label = "active tab")
    val position = (fraction?.let { selected + it } ?: animated).coerceIn(0f, labels.lastIndex.toFloat())
    BoxWithConstraints(modifier.fillMaxWidth().selectableGroup().workbenchGlass().padding(4.dp)) {
        val width = maxWidth / labels.size
        Box(Modifier.matchParentSize()) {
            Box(Modifier.offset(x = width * position).width(width).fillMaxHeight()
                .background(tint.copy(alpha = .18f), RoundedCornerShape(24.dp)))
        }
        Row(Modifier.fillMaxWidth()) {
            labels.forEachIndexed { i, text ->
                Box(Modifier.weight(1f).clip(RoundedCornerShape(24.dp))
                    .selectable(i == selected, enabled = enabled, role = Role.Tab) { onSelect(i) }
                    .heightIn(min = 40.dp).padding(horizontal = 6.dp), contentAlignment = Alignment.Center) {
                    Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis, color = ink,
                        fontSize = 14.sp, fontWeight = if (i == selected) FontWeight.SemiBold else FontWeight.Medium)
                }
            }
        }
    }
}
