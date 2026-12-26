package com.lonx.lyrico.ui.screens.batch

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lonx.lyrico.data.batch.BatchTaskStatus
import com.lonx.lyrico.data.batch.studioGroup
import com.lonx.lyrico.data.db.entity.BatchTaskEntity
import com.lonx.lyrico.data.db.entity.BatchTaskItemEntity
import com.lonx.lyrico.ui.components.button.PillButton
import com.lonx.lyrico.ui.theme.isDarkTheme

@Composable
internal fun StudioTaskPanel(
    task: BatchTaskEntity,
    rows: List<BatchTaskItemEntity>,
    padding: PaddingValues,
    pause: () -> Unit,
    resume: (List<String>) -> Unit,
    open: (String) -> Unit,
    error: String?,
) {
    var filter by rememberSaveable(task.taskId) { mutableStateOf<String?>(null) }
    val groups = remember(rows) { rows.groupBy { it.studioGroup() } }
    val active = filter?.takeIf { groups.containsKey(it) }
    val visible = if (active == null) rows else groups[active].orEmpty()
    val running = task.status == BatchTaskStatus.RUNNING || task.status == BatchTaskStatus.QUEUED
    val pending = rows.count { it.status in listOf(BatchTaskStatus.QUEUED, BatchTaskStatus.RUNNING) }
    val retry = remember(visible, active) {
        visible.filter { it.status == BatchTaskStatus.FAILED || (active != null && it.status == BatchTaskStatus.SKIPPED) }
            .map { it.itemId }
    }
    val palette = if (isDarkTheme) darkColorScheme() else lightColorScheme()
    MaterialTheme(colorScheme = palette.copy(
        surface = com.lonx.lyrico.ui.components.StudioColors.background,
        onSurface = com.lonx.lyrico.ui.components.StudioColors.ink,
        primary = com.lonx.lyrico.ui.components.StudioColors.accent,
    )) {
        Surface(Modifier.fillMaxSize().padding(padding)) {
            Column(Modifier.padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${androidx.compose.ui.res.stringResource(task.status.labelRes)}   ${task.current} / ${task.total}",
                    style = MaterialTheme.typography.titleMedium)
                Text("已回读 ${task.successCount}   跳过 ${task.skippedCount}   失败 ${task.failureCount}", fontSize = 14.sp)
                if (running) {
                    PillButton("本首结束后暂停", pause)
                } else if (pending > 0 || task.status == BatchTaskStatus.PAUSED) {
                    PillButton("继续未完成的 $pending 首", { resume(emptyList()) })
                } else if (retry.isNotEmpty()) {
                    PillButton("重试${active ?: "失败歌曲"} · ${retry.size} 首", { resume(retry) })
                }
                (error ?: task.errorMessage)?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    PillButton("全部", { filter = null }, selected = active == null)
                    groups.forEach { (label, entries) ->
                        PillButton("$label ${entries.size}", { filter = label }, selected = active == label)
                    }
                }
                LazyColumn(Modifier.weight(1f)) {
                    items(visible, key = { it.itemId }) { item ->
                        Column(Modifier.fillMaxWidth().clickable { open(item.songUri) }.padding(vertical = 9.dp)) {
                            Text(item.fileName, fontSize = 15.sp)
                            val detail = when (item.status) {
                                BatchTaskStatus.FAILED -> item.errorMessage
                                BatchTaskStatus.SKIPPED -> item.resultJson
                                else -> null
                            }
                            Text(detail ?: item.studioGroup(), fontSize = 13.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}
