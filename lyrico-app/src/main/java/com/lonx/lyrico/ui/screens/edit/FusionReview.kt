package com.lonx.lyrico.ui.screens.edit

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.lonx.lyrico.domain.ttmlstudio.*

@Composable
internal fun TranslationRepair(issue: LyricFusion.Unmatched, lines: List<TtmlPreviewLine>, primaryName: String, donorName: String,
    onDismiss: () -> Unit, commit: (Int, String) -> Unit) {
    var text by remember(issue) { mutableStateOf(issue.description.substringAfter("\n")) }
    var selected by remember(issue) { mutableStateOf<Int?>(null) }
    var filter by remember(issue) { mutableStateOf("") }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("匹配到 $primaryName 原文") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("$donorName · 匹配用原文", style = MaterialTheme.typography.labelSmall)
            Text(issue.description.substringBefore("\n"))
            OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), label = { Text("$donorName 译文") }, maxLines = 3)
            OutlinedTextField(filter, { filter = it }, Modifier.fillMaxWidth(), label = { Text("查找原文") }, singleLine = true)
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 255.dp)) {
                itemsIndexed(lines) { index, line ->
                    if (line.original.contains(filter, true)) {
                        Surface(Modifier.fillMaxWidth().clickable { selected = index },
                            color = if (selected == index) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface) {
                            Column(Modifier.padding(10.dp)) {
                                Text("${index + 1}  ${line.original}")
                                line.translation?.let { Text("已有译文，将追加 · $it", style = MaterialTheme.typography.bodySmall) }
                            }
                        }
                    }
                }
            }
        }
    }, confirmButton = {
        TextButton(onClick = { selected?.let { commit(it, text.trim()) } },
            enabled = selected != null && LyricFusion.isTranslation(text.trim())) { Text("合并") }
    }, dismissButton = {
        Row {
            TextButton(onClick = { commit(LyricFusion.SKIP, "") }) { Text("舍弃此句") }
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    })
}
