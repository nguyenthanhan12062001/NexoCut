package com.nexo.tool.feature.exportqueue.api

import com.nexo.tool.core.model.ExportJob

data class ExportQueueUiState(
    val jobs: List<ExportJob> = emptyList()
) {
    val totalCount: Int get() = jobs.size
    val runningCount: Int get() = jobs.count { it.status == com.nexo.tool.core.model.ExportJobStatus.RUNNING }
    val completedCount: Int get() = jobs.count { it.status == com.nexo.tool.core.model.ExportJobStatus.COMPLETED }
}

sealed interface ExportQueueUiEvent {
    data class TogglePauseResume(val jobId: String) : ExportQueueUiEvent
    data class RetryJob(val jobId: String) : ExportQueueUiEvent
    data class CancelJob(val jobId: String) : ExportQueueUiEvent
    data object ClearCompleted : ExportQueueUiEvent
    data class EnqueueJobs(val newJobs: List<ExportJob>) : ExportQueueUiEvent
}
