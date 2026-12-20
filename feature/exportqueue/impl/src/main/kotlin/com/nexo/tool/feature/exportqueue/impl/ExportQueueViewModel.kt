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
    private val mediaRepository: MediaPipelineRepository,
    private val onJobCompleted: (ExportJob) -> Unit = {}
) : ViewModel() {

    private var activeRunner: Job? = null
    private var activeJobId: String? = null

    private val _uiState = MutableStateFlow(ExportQueueUiState())
    val uiState: StateFlow<ExportQueueUiState> = _uiState.asStateFlow()

    fun onEvent(event: ExportQueueUiEvent) {
        when (event) {
            is ExportQueueUiEvent.EnqueueJobs -> {
                _uiState.update { state -> state.copy(jobs = event.newJobs + state.jobs) }
                startNextQueuedJobIfIdle()
            }
            is ExportQueueUiEvent.TogglePauseResume -> {
                val target = _uiState.value.jobs.find { it.id == event.jobId } ?: return
                if (target.status == ExportJobStatus.QUEUED && activeRunner == null) {
                    startJobRunner(target)
                }
            }
            is ExportQueueUiEvent.RetryJob -> {
                val target = _uiState.value.jobs.find { it.id == event.jobId } ?: return
                if (target.status == ExportJobStatus.FAILED || target.status == ExportJobStatus.CANCELLED) {
                    _uiState.update { state ->
                        state.copy(
                            jobs = state.jobs.map {
                                if (it.id == target.id) {
                                    it.copy(
                                        status = ExportJobStatus.QUEUED,
                                        progressPercent = 0,
                                        errorMessage = null
                                    )
                                } else {
                                    it
                                }
                            }
                        )
                    }
                    startNextQueuedJobIfIdle()
                }
            }
            is ExportQueueUiEvent.CancelJob -> {
                val target = _uiState.value.jobs.find { it.id == event.jobId } ?: return
                if (coreEngine.canTransitionJobState(target.status, ExportJobStatus.CANCELLED)) {
                    val wasActive = activeJobId == target.id
                    if (wasActive) {
                        activeRunner?.cancel()
                        activeRunner = null
                        activeJobId = null
                    }
                    updateJob(target.id) { it.copy(status = ExportJobStatus.CANCELLED) }
                    if (wasActive) startNextQueuedJobIfIdle()
                }
            }
            ExportQueueUiEvent.ClearCompleted -> {
                _uiState.update { state ->
                    state.copy(
                        jobs = state.jobs.filterNot {
                            it.status == ExportJobStatus.COMPLETED ||
                                it.status == ExportJobStatus.CANCELLED ||
                                it.status == ExportJobStatus.FAILED
                        }
                    )
                }
            }
        }
    }

    private fun startNextQueuedJobIfIdle() {
        if (activeRunner?.isActive == true) return
        val next = _uiState.value.jobs.lastOrNull { it.status == ExportJobStatus.QUEUED } ?: return
        startJobRunner(next)
    }

    private fun startJobRunner(job: ExportJob) {
        activeRunner?.cancel()
        activeJobId = job.id
        activeRunner = viewModelScope.launch {
            try {
                mediaRepository.processJobProgress(job).collect { updated ->
                    _uiState.update { state ->
                        state.copy(jobs = state.jobs.map { if (it.id == updated.id) updated else it })
                    }
                    if (updated.status == ExportJobStatus.COMPLETED) {
                        onJobCompleted(updated)
                    }
                }
            } finally {
                if (activeJobId == job.id) {
                    activeRunner = null
                    activeJobId = null
                    startNextQueuedJobIfIdle()
                }
            }
        }
    }

    private fun updateJob(jobId: String, transform: (ExportJob) -> ExportJob) {
        _uiState.update { state ->
            state.copy(jobs = state.jobs.map { if (it.id == jobId) transform(it) else it })
        }
    }
}
