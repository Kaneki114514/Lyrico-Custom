package com.lonx.lyrico.ui.screens.edit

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

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun StyledDraftLine(line: TtmlPreviewLine, fallback: Color, colored: Boolean, number: Int? = null) {
    val base = line.runs.firstNotNullOfOrNull { it.color.asInk() }
    val background = when {
        colored && base != null && base.luminance() < .18f -> Color(0xFFFAF9FC)
        colored && number != null -> lerp(Color(0xFF191820), base ?: Workbench.accent, .065f)
        number != null -> lerp(Workbench.background, Workbench.accent, .055f)
        !colored -> Workbench.background
        base != null && base.luminance() < .18f -> Color(0xFFF7F6FA)
        else -> Color(0xFF242128)
    }
    val ink = readableInk(base ?: if (colored) Color.White else fallback, background)
    val secondary = readableInk(ink.copy(alpha = .82f), background)
    Row(Modifier.fillMaxWidth().background(background).padding(horizontal = 12.dp, vertical = 9.dp)) {
        if (number != null) Text(number.toString(), Modifier.widthIn(min = 30.dp).padding(end = 6.dp, top = 3.dp),
            color = secondary, fontSize = 12.sp)
        Column(Modifier.weight(1f)) {
            if (line.rubies.isEmpty() && line.runs.map { it.color }.distinct().size <= 1) {
                Text(line.original, color = ink, fontSize = 17.sp, lineHeight = 24.sp)
            } else FlowRow(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                line.runs.forEach { run ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        if (line.rubies.isNotEmpty()) Text(run.note ?: " ", color = readableInk(run.noteColor.asInk() ?: ink, background),
                            fontSize = 11.sp, lineHeight = 15.sp)
                        Text(run.text, color = readableInk(run.color.asInk() ?: ink, background),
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
