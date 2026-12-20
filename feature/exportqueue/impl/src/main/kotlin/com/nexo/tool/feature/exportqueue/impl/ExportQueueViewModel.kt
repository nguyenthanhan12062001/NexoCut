package com.nexo.tool.feature.exportqueue.impl

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nexo.tool.core.mediaandroid.MediaPipelineRepository
import com.nexo.tool.core.model.ExportJob
import com.nexo.tool.core.model.ExportJobStatus
import com.nexo.tool.core.nativeengine.NexoCoreEngine
import com.nexo.tool.feature.exportqueue.api.ExportQueueUiEvent
import com.nexo.tool.feature.exportqueue.api.ExportQueueUiState
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class ExportQueueViewModel(
    private val coreEngine: NexoCoreEngine,
    private val mediaRepository: MediaPipelineRepository
) : ViewModel() {

    private val activeRunners = mutableMapOf<String, Job>()

    private val _uiState = MutableStateFlow(ExportQueueUiState())
    val uiState: StateFlow<ExportQueueUiState> = _uiState.asStateFlow()

    fun onEvent(event: ExportQueueUiEvent) {
        when (event) {
            is ExportQueueUiEvent.EnqueueJobs -> {
                _uiState.update { state -> state.copy(jobs = event.newJobs + state.jobs) }
                event.newJobs.firstOrNull()?.let { startJobRunner(it) }
            }
            is ExportQueueUiEvent.TogglePauseResume -> {
                val target = _uiState.value.jobs.find { it.id == event.jobId } ?: return
                if (target.status == ExportJobStatus.RUNNING) {
                    if (coreEngine.canTransitionJobState(target.status, ExportJobStatus.PAUSED)) {
                        activeRunners.remove(target.id)?.cancel()
                        updateJobStatus(target.id, ExportJobStatus.PAUSED)
                    }
                } else if (target.status == ExportJobStatus.PAUSED || target.status == ExportJobStatus.QUEUED) {
                    if (coreEngine.canTransitionJobState(target.status, ExportJobStatus.RUNNING)) {
                        startJobRunner(target)
                    }
                }
            }
            is ExportQueueUiEvent.CancelJob -> {
                val target = _uiState.value.jobs.find { it.id == event.jobId } ?: return
                if (coreEngine.canTransitionJobState(target.status, ExportJobStatus.CANCELLED)) {
                    activeRunners.remove(target.id)?.cancel()
                    updateJobStatus(target.id, ExportJobStatus.CANCELLED)
                }
            }
            ExportQueueUiEvent.ClearCompleted -> {
                _uiState.update { state ->
                    state.copy(
                        jobs = state.jobs.filterNot {
                            it.status == ExportJobStatus.COMPLETED || it.status == ExportJobStatus.CANCELLED
                        }
                    )
                }
            }
        }
    }

    private fun startJobRunner(job: ExportJob) {
        activeRunners.remove(job.id)?.cancel()
        val runner = viewModelScope.launch {
            mediaRepository.processJobProgress(job).collect { updated ->
                _uiState.update { state ->
                    state.copy(jobs = state.jobs.map { if (it.id == updated.id) updated else it })
                }
            }
            activeRunners.remove(job.id)
        }
        activeRunners[job.id] = runner
    }

    private fun updateJobStatus(jobId: String, status: ExportJobStatus) {
        _uiState.update { state ->
            state.copy(jobs = state.jobs.map { if (it.id == jobId) it.copy(status = status) else it })
        }
    }
}
