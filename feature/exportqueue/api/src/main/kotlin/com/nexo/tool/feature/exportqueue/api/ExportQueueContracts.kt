package com.nexo.tool.feature.exportqueue.api

import com.nexo.tool.core.model.ExportJob
import com.nexo.tool.core.model.ExportJobStatus

data class ExportQueueUiState(
    val jobs: List<ExportJob> = emptyList(),
    val estimatedRemainingSec: Int? = null
) {
    val totalCount: Int get() = jobs.size
    val runningCount: Int get() = jobs.count { it.status == ExportJobStatus.RUNNING }
    val queuedCount: Int get() = jobs.count { it.status == ExportJobStatus.QUEUED }
    val completedCount: Int get() = jobs.count { it.status == ExportJobStatus.COMPLETED }
    val hasActiveOrQueued: Boolean get() = runningCount > 0 || queuedCount > 0
    val overallProgressPercent: Int
        get() {
            if (jobs.isEmpty()) return 0
            val total = jobs.sumOf { job ->
                when (job.status) {
                    ExportJobStatus.COMPLETED -> 100
                    ExportJobStatus.RUNNING -> job.progressPercent.coerceIn(0, 99)
                    ExportJobStatus.CANCELLED, ExportJobStatus.FAILED -> 100
                    else -> 0
                }
            }
            return (total / jobs.size).coerceIn(0, 100)
        }
    val completedOutputPaths: List<String>
        get() = jobs
            .filter { it.status == ExportJobStatus.COMPLETED && !it.outputPath.isNullOrBlank() }
            .mapNotNull { it.outputPath }
}

sealed interface ExportQueueUiEvent {
    data class TogglePauseResume(val jobId: String) : ExportQueueUiEvent
    data class RetryJob(val jobId: String) : ExportQueueUiEvent
    data class CancelJob(val jobId: String) : ExportQueueUiEvent
    data object CancelAll : ExportQueueUiEvent
    data object ClearCompleted : ExportQueueUiEvent
    data class EnqueueJobs(val newJobs: List<ExportJob>) : ExportQueueUiEvent
    data class RestoreJobs(val restoredJobs: List<ExportJob>) : ExportQueueUiEvent
}
