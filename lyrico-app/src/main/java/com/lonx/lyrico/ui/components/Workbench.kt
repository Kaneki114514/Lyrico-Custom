@file:OptIn(com.moriafly.salt.ui.UnstableSaltUiApi::class)

package com.lonx.lyrico.ui.components

import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.CompositingStrategy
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
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import com.lonx.lyrico.data.settings.SaltFloatingBarEffect
import com.lonx.lyrico.ui.components.effect.LocalUiAppearance
import com.lonx.lyrico.ui.components.fab.*
import com.lonx.lyrico.ui.components.icons.LucideIcons
import com.moriafly.salt.ui.material.GlassEffect
import com.moriafly.salt.ui.material.glass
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

// Only record the content. Buttons and tabs read the same layer and never sample each other.
@Composable
internal fun GlassHeader(
    modifier: Modifier,
    scrollFraction: Float? = null,
    header: @Composable () -> Unit,
    floating: @Composable BoxScope.() -> Unit = {},
    body: @Composable (Dp) -> Unit,
) {
    val density = LocalDensity.current
    var height by remember { mutableIntStateOf(0) }
    GlassFabBackdrop(modifier, background = {
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = if (height == 0) 0f else 1f }) {
            body(with(density) { height.toDp() })
        }
    }, overlay = {
        val opacity by animateFloatAsState(scrollFraction ?: 0f, label = "header glass")
        Box(Modifier.fillMaxWidth().onSizeChanged { height = it.height }) {
            if (scrollFraction != null && opacity > .001f) {
                Box(Modifier.matchParentSize().graphicsLayer {
                    alpha = opacity
                    compositingStrategy = CompositingStrategy.Offscreen
                }.drawWithContent {
                    drawContent()
                    drawRect(Brush.verticalGradient(listOf(Color.Black, Color.Black, Color.Transparent)),
                        blendMode = BlendMode.DstIn)
                }.workbenchGlass(20.dp))
            }
            Column(if (scrollFraction == null) Modifier.fillMaxWidth().background(Workbench.background)
                else Modifier.fillMaxWidth()) { header() }
        }
        floating()
    })
}

@Composable
internal fun GlassAction(
    icon: ImageVector, label: String, modifier: Modifier = Modifier, enabled: Boolean = true,
    large: Boolean = false, tint: Color = Workbench.ink, onClick: () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) .91f else 1f, spring(.78f, 680f), label = "button press")
    val opacity by animateFloatAsState(if (enabled) 1f else .34f, label = "button available")
    Box(modifier.size(if (large) 56.dp else 48.dp)
        .semantics { contentDescription = label }
        .clickable(interactionSource = source, indication = null, enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center) {
        val size = if (large) 56.dp else 44.dp
        Box(Modifier.size(size).graphicsLayer { scaleX = scale; scaleY = scale }
            .workbenchGlass(size / 2), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(if (large) 25.dp else 22.dp), tint = tint.copy(alpha = opacity))
        }
    }
}

@Composable
internal fun WorkbenchNavigation(
    title: String, labels: List<String>, selected: Int, back: () -> Unit,
    confirm: () -> Unit, canConfirm: Boolean, confirmLabel: String,
    fraction: Float, tabsEnabled: Boolean = true, onSelect: (Int) -> Unit,
) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        GlassAction(LucideIcons.ArrowLeft, "返回", onClick = back)
        BoxWithConstraints(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            if (labels.size > 1) WorkbenchTabs(labels, selected, enabled = tabsEnabled,
                fraction = fraction, compact = maxWidth < 70.dp * labels.size, onSelect = onSelect)
            else Text(labels.first(), color = Workbench.ink, fontWeight = FontWeight.Medium, fontSize = 16.sp)
        }
        GlassAction(LucideIcons.Check, confirmLabel, enabled = canConfirm, onClick = confirm)
    }
    if (title.isNotBlank()) WorkbenchTitle(title)
}

@Composable
internal fun WorkbenchTitle(title: String) {
    Text(title, Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 6.dp),
        maxLines = 1, overflow = TextOverflow.Ellipsis, color = Workbench.ink,
        textAlign = TextAlign.Center, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, lineHeight = 22.sp)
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
                           fraction: Float? = null, compact: Boolean = false, tint: Color = Workbench.accent,
                           onSelect: (Int) -> Unit) {
    if (labels.isEmpty()) return
    val icons = labels.map { when (it) {
        "数据" -> LucideIcons.NotebookPen
        "歌词", "预览" -> LucideIcons.Captions
        "回放增益" -> LucideIcons.SlidersHorizontal
        "配色" -> LucideIcons.Image
        else -> null
    } }
    // The library bottom bar reserves a navigation inset even inside a top row.
    // Use the same glass surface with a shared, inset-free centre line.
    val navigation = icons.all { it != null }
    val animated by animateFloatAsState(selected.toFloat(), androidx.compose.animation.core.spring(.86f, 540f), label = "active tab")
    val position = (fraction?.let { selected + it } ?: animated).coerceIn(0f, labels.lastIndex.toFloat())
    BoxWithConstraints(modifier.fillMaxWidth().selectableGroup()
        .workbenchGlass(22.dp).padding(3.dp)) {
        val width = maxWidth / labels.size
        Box(Modifier.matchParentSize()) {
            Box(Modifier.offset(x = width * position).width(width).fillMaxHeight()
                .background(tint.copy(alpha = .18f), RoundedCornerShape(24.dp)))
        }
        Row(Modifier.fillMaxWidth()) {
            labels.forEachIndexed { i, text ->
                Box(Modifier.weight(1f).clip(RoundedCornerShape(24.dp))
                    .selectable(i == selected, enabled = enabled, role = Role.Tab) { onSelect(i) }
                    .height(38.dp).padding(horizontal = if (compact) 1.dp else 4.dp), contentAlignment = Alignment.Center) {
                    val color by animateColorAsState(if (navigation && selected == i)
                        com.lonx.lyrico.ui.screens.edit.readableInk(tint, Workbench.background) else ink,
                        label = "section tint")
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        if (navigation) Icon(requireNotNull(icons[i]), null, Modifier.size(19.dp), tint = color)
                        Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis, color = color,
                            fontSize = if (navigation) (if (compact) 10.sp else 11.sp) else 14.sp,
                            lineHeight = if (navigation) 15.sp else 19.sp,
                            fontWeight = if (i == selected) FontWeight.SemiBold else FontWeight.Medium)
                    }
                }
            }
        }
    }
}
