package com.lonx.lyrico.ui.screens.edit

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lonx.lyrico.domain.ttmlstudio.TtmlPreviewLine

private fun String?.asInk(): Color? = this?.takeIf { it.matches(Regex("#[0-9A-Fa-f]{6}([0-9A-Fa-f]{2})?")) }
    ?.let { Color(android.graphics.Color.parseColor(if (it.length == 9) "#" + it.takeLast(2) + it.substring(1,7) else it)) }

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun StyledDraftLine(line: TtmlPreviewLine, fallback: Color, colored: Boolean) {
    val base = line.runs.firstNotNullOfOrNull { it.color.asInk() }
    val background = when {
        !colored -> Color.Transparent
        base != null && base.luminance() < .18f -> Color(0xFFF7F6FA)
        else -> Color(0xFF242128)
    }
    val ink = base ?: if (colored) Color.White else fallback
    Column(Modifier.fillMaxWidth().background(background).padding(horizontal = 22.dp, vertical = 7.dp)) {
        if (line.rubies.isEmpty() && line.runs.map { it.color }.distinct().size <= 1) {
            Text(line.original, color = ink, fontSize = 17.sp, lineHeight = 24.sp)
        } else FlowRow(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            line.runs.forEach { run ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    if (line.rubies.isNotEmpty()) Text(run.note ?: " ", color = run.noteColor.asInk() ?: ink,
                        fontSize = 11.sp, lineHeight = 15.sp)
                    Text(run.text, color = run.color.asInk() ?: ink,
                        style = androidx.compose.ui.text.TextStyle(shadow = run.noteColor.asInk()?.let {
                            androidx.compose.ui.graphics.Shadow(color = it.copy(alpha = .5f), blurRadius = 9f)
                        }), fontSize = 17.sp, lineHeight = 24.sp)
                }
            }
        }
        line.translation?.let { Text(it, color = ink.copy(alpha = .78f), fontSize = 14.sp, lineHeight = 20.sp) }
    }
}
