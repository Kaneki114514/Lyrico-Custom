package com.lonx.lyrico.ui.screens.edit

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.compositeOver
import com.lonx.lyrico.ui.components.Workbench
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lonx.lyrico.domain.ttmlstudio.TtmlPreviewLine

private fun String?.asInk(): Color? = this?.takeIf { it.matches(Regex("#[0-9A-Fa-f]{6}([0-9A-Fa-f]{2})?")) }
    ?.let { Color(android.graphics.Color.parseColor(if (it.length == 9) "#" + it.takeLast(2) + it.substring(1,7) else it)) }

// This modifies display ink only. Exported TTML retains the original accent.
internal fun readableInk(source: Color, surface: Color): Color {
    val bg = surface.luminance()
    val solid = source.compositeOver(surface)
    fun enough(color: Color): Boolean {
        val fg = color.luminance()
        return (maxOf(fg, bg) + .05f) >= (minOf(fg, bg) + .05f) * 4.5f
    }
    if (enough(solid)) return solid
    val endpoint = if (bg > .179f) Color.Black else Color.White
    var lo = 0f
    var hi = 1f
    repeat(8) {
        val mid = (lo + hi) / 2f
        if (enough(lerp(solid, endpoint, mid))) hi = mid else lo = mid
    }
    return lerp(solid, endpoint, hi)
}

internal data class DraftGlyph(val base: String, val note: String?, val review: Boolean)

internal fun Modifier.lyricEdge(first: Boolean, last: Boolean): Modifier {
    val top = if (first) 18.dp else 0.dp
    val bottom = if (last) 18.dp else 0.dp
    return clip(RoundedCornerShape(top, top, bottom, bottom))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun StyledDraftLine(
    line: TtmlPreviewLine, fallback: Color, colored: Boolean, number: Int? = null,
    live: List<DraftGlyph>? = null, foreground: Color? = null, glow: Color? = null, flagged: Boolean = false, onArtwork: Boolean = false,
) {
    val base = foreground ?: line.runs.firstNotNullOfOrNull { it.color.asInk() }
    val background = when {
        onArtwork -> Workbench.background
        colored && base != null && base.luminance() < .18f -> Color(0xFFFAF9FC)
        colored && number != null -> lerp(Color(0xFF191820), base ?: Workbench.accent, .065f)
        number != null -> lerp(Workbench.background, Workbench.accent, .055f)
        !colored -> Workbench.background
        base != null && base.luminance() < .18f -> Color(0xFFF7F6FA)
        else -> Color(0xFF242128)
    }
    val ink = readableInk(base ?: if (colored && !onArtwork) Color.White else fallback, background)
    val secondary = readableInk(ink.copy(alpha = .82f), background)
    val warning = readableInk(if (background.luminance() < .18f) Color(0xFFFFC77A) else Color(0xFF905100), background)
    Row(Modifier.fillMaxWidth().background(if (onArtwork) background.copy(alpha = .22f) else background).padding(horizontal = 12.dp, vertical = 9.dp)) {
        if (number != null) Text(number.toString(), Modifier.widthIn(min = 30.dp).padding(end = 6.dp, top = 3.dp),
            color = if (flagged) warning else secondary, fontSize = 12.sp)
        Column(Modifier.weight(1f)) {
            if (!live.isNullOrEmpty()) {
                val noteInk = readableInk(glow ?: ink, background)
                FlowRow(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (unit in live) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(unit.note ?: " ", color = if (unit.review) warning else noteInk,
                                fontSize = 11.sp, lineHeight = 15.sp, maxLines = 1)
                            Text(unit.base, color = ink, fontSize = 17.sp, lineHeight = 24.sp)
                        }
                    }
                }
            } else if (line.rubies.isEmpty() && line.runs.map { it.color }.distinct().size <= 1) {
                Text(line.original, color = ink, fontSize = 17.sp, lineHeight = 24.sp)
            } else FlowRow(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                var at = 0
                while (at < line.runs.size) {
                    val run = line.runs[at++]
                    val next = line.runs.getOrNull(at)
                    val join = next != null && run.note != null && next.note != null &&
                        run.color == next.color && run.noteColor == next.noteColor &&
                        com.lonx.lyrico.domain.ttmlstudio.JapaneseRubyPerKanjiResolver.pairNote(
                            run.text + next.text, run.note.orEmpty() + next.note.orEmpty())
                    if (join) at++
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        if (line.rubies.isNotEmpty()) Text(if (join) run.note.orEmpty() + next?.note.orEmpty() else run.note ?: " ", color = readableInk(glow ?: run.noteColor.asInk() ?: ink, background),
                            fontSize = 11.sp, lineHeight = 15.sp)
                        Text(if (join) run.text + next?.text.orEmpty() else run.text, color = readableInk(foreground ?: run.color.asInk() ?: ink, background),
                            style = androidx.compose.ui.text.TextStyle(shadow = run.noteColor.asInk()?.let {
                                androidx.compose.ui.graphics.Shadow(color = it.copy(alpha = .5f), blurRadius = 9f)
                            }), fontSize = 17.sp, lineHeight = 24.sp)
                    }
                }
            }
            line.translation?.let { Text(it, color = secondary, fontSize = 14.sp, lineHeight = 20.sp) }
        }
    }
}

// Clip the visible window as well as the first and last lyric. Use a short
// alpha ramp only on edges with more text, without changing scroll physics.
@Composable
internal fun Modifier.lyricViewport(state: LazyListState): Modifier {
    val depth = if (state.isScrollInProgress) 22f else 11f
    val top = animateFloatAsState(if (state.canScrollBackward) depth else 0f, tween(180), label = "lyrics in")
    val bottom = animateFloatAsState(if (state.canScrollBackward && state.canScrollForward) depth else 0f, tween(180), label = "lyrics out")
    return clip(RoundedCornerShape(24.dp)).graphicsLayer {
        compositingStrategy = CompositingStrategy.Offscreen
    }.drawWithContent {
        drawContent()
        val a = top.value.dp.toPx().coerceAtMost(size.height / 3f)
        val b = bottom.value.dp.toPx().coerceAtMost(size.height / 3f)
        if (a > .5f) drawRect(
            Brush.verticalGradient(listOf(Color.Transparent, Color.Black), 0f, a),
            size = androidx.compose.ui.geometry.Size(size.width, a), blendMode = BlendMode.DstIn)
        if (b > .5f) drawRect(
            Brush.verticalGradient(listOf(Color.Black, Color.Transparent), size.height - b, size.height),
            topLeft = Offset(0f, size.height - b), size = androidx.compose.ui.geometry.Size(size.width, b), blendMode = BlendMode.DstIn)
    }
}
