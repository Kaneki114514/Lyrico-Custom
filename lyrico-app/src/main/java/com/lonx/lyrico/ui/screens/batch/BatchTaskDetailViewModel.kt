package com.lonx.lyrico.ui.screens.batch

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lonx.lyrico.data.batch.BatchTaskRepository
import com.lonx.lyrico.data.db.entity.BatchTaskEntity
import com.lonx.lyrico.data.db.entity.BatchTaskItemEntity
import com.lonx.lyrico.worker.BatchTaskScheduler
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class BatchTaskDetailViewModel(
    private val taskId: String,
    private val batchTaskRepository: BatchTaskRepository,
    private val batchTaskScheduler: BatchTaskScheduler
) : ViewModel() {
    val task: StateFlow<BatchTaskEntity?> = batchTaskRepository.observeTask(taskId)
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val items: StateFlow<List<BatchTaskItemEntity>> = batchTaskRepository.observeItems(taskId)
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    var error by androidx.compose.runtime.mutableStateOf<String?>(null)
        private set

    fun pauseStudio() = control { batchTaskRepository.pauseStudio(taskId) }

    fun resumeStudio(ids: List<String>) = control {
        val expected = task.value?.status ?: return@control
        batchTaskScheduler.resumeStudio(taskId, expected, ids)
    }

    private fun control(action: suspend () -> Unit) {
        viewModelScope.launch {
            error = null
            try {
                action()
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                error = e.message ?: "任务状态更新失败"
            }
        }
    }

    fun cancelTask() {
        batchTaskScheduler.cancel(taskId)
        viewModelScope.launch {
            batchTaskRepository.markCancelled(taskId)
        }
    }
}
