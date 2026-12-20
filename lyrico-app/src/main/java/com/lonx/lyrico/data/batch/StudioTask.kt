package com.lonx.lyrico.data.batch

import com.lonx.lyrico.data.db.entity.BatchTaskEntity
import com.lonx.lyrico.data.db.entity.BatchTaskItemEntity
import com.lonx.lyrico.data.lyrics.LyricsFormatConfig
import kotlinx.serialization.json.Json

internal fun BatchTaskEntity.isStudioTask(): Boolean =
    type == BatchTaskType.CONVERT_LYRICS_FORMAT && runCatching {
        Json.decodeFromString<LyricsFormatConfig>(configJson.orEmpty()).studioMode in setOf("quick", "fusion", "external")
    }.getOrDefault(false)

internal fun BatchTaskItemEntity.studioGroup(): String = when (status) {
    BatchTaskStatus.SUCCEEDED -> if (resultJson?.startsWith("部分完成 · ") == true) "部分完成 · 已写入并回读" else "已写入并回读"
    BatchTaskStatus.FAILED -> "处理失败"
    BatchTaskStatus.SKIPPED -> resultJson?.substringBefore(" · ")?.takeIf { it.isNotBlank() } ?: "其他跳过"
    BatchTaskStatus.RUNNING -> "处理中"
    else -> "等待处理"
}
