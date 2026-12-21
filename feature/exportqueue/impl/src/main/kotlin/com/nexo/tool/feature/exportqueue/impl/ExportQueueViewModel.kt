package com.nexo.tool.feature.exportqueue.impl

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nexo.tool.core.mediaandroid.MediaPipelineRepository
import com.nexo.tool.core.model.ExportJob
import com.nexo.tool.core.model.ExportJobStatus
import com.nexo.tool.core.nativeengine.NexoCoreEngine
import com.nexo.tool.feature.exportqueue.api.ExportQueueUiEvent
import com.nexo.tool.feature.exportqueue.api.ExportQueueUiState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class ExportQueueViewModel(
    private val coreEngine: NexoCoreEngine,
    private val mediaRepository: MediaPipelineRepository,
    private val onJobCompleted: (ExportJob) -> Unit = {},
    private val onQueueChanged: (List<ExportJob>) -> Unit = {}
) : ViewModel() {

    private var activeRunner: Job? = null
    private var activeJobId: String? = null
    private var cancelTransitionJob: Job? = null
    private var activeJobStartedAtMs: Long = 0L

    private val _uiState = MutableStateFlow(ExportQueueUiState())
    val uiState: StateFlow<ExportQueueUiState> = _uiState.asStateFlow()

    fun onEvent(event: ExportQueueUiEvent) {
        when (event) {
            is ExportQueueUiEvent.EnqueueJobs -> {
                _uiState.update { state -> state.copy(jobs = event.newJobs + state.jobs) }
                notifyQueueChanged()
                startNextQueuedJobIfIdle()
            }
            is ExportQueueUiEvent.RestoreJobs -> {
                if (_uiState.value.jobs.isNotEmpty() || event.restoredJobs.isEmpty()) return
                val normalized = event.restoredJobs.map { job ->
                    if (job.status == ExportJobStatus.RUNNING) {
                        job.copy(status = ExportJobStatus.QUEUED, progressPercent = 0)
                    } else job
                }
                _uiState.update { it.copy(jobs = normalized) }
                startNextQueuedJobIfIdle()
            }
            is ExportQueueUiEvent.TogglePauseResume -> {
                val target = _uiState.value.jobs.find { it.id == event.jobId } ?: return
                if (target.status == ExportJobStatus.QUEUED && activeRunner == null && cancelTransitionJob?.isActive != true) {
                    startJobRunner(target)
                }
            }
            is ExportQueueUiEvent.RetryJob -> {
                val target = _uiState.value.jobs.find { it.id == event.jobId } ?: return
                if (target.status == ExportJobStatus.FAILED || target.status == ExportJobStatus.CANCELLED) {
                    updateJob(target.id) {
                        it.copy(status = ExportJobStatus.QUEUED, progressPercent = 0, errorMessage = null)
                    }
                    notifyQueueChanged()
                    startNextQueuedJobIfIdle()
                }
            }
            is ExportQueueUiEvent.CancelJob -> cancelSingleJob(event.jobId)
            ExportQueueUiEvent.CancelAll -> cancelAllJobs()
            ExportQueueUiEvent.ClearCompleted -> {
                _uiState.update { state ->
                    state.copy(
                        jobs = state.jobs.filterNot {
                            it.status == ExportJobStatus.COMPLETED ||
                                it.status == ExportJobStatus.CANCELLED ||
                                it.status == ExportJobStatus.FAILED
                        },
                        estimatedRemainingSec = if (state.hasActiveOrQueued) state.estimatedRemainingSec else null
                    )
                }
                notifyQueueChanged()
            }
        }
    }

    private fun cancelSingleJob(jobId: String) {
        val target = _uiState.value.jobs.find { it.id == jobId } ?: return
        if (!coreEngine.canTransitionJobState(target.status, ExportJobStatus.CANCELLED)) return
        val wasActive = activeJobId == target.id
        updateJob(target.id) { it.copy(status = ExportJobStatus.CANCELLED) }
        notifyQueueChanged()
        if (wasActive) {
            val prevRunner = activeRunner
            activeRunner = null
            activeJobId = null
            _uiState.update { it.copy(estimatedRemainingSec = null) }
            cancelTransitionJob?.cancel()
            var transition: Job? = null
            transition = viewModelScope.launch {
                try {
                    prevRunner?.cancelAndJoin()
                } finally {
                    if (cancelTransitionJob === transition) cancelTransitionJob = null
                }
                startNextQueuedJobIfIdle()
            }
            cancelTransitionJob = transition
        }
    }

    private fun cancelAllJobs() {
        val prevRunner = activeRunner
        activeRunner = null
        activeJobId = null
        _uiState.update { state ->
            state.copy(
                jobs = state.jobs.map { job ->
                    if (coreEngine.canTransitionJobState(job.status, ExportJobStatus.CANCELLED)) {
                        job.copy(status = ExportJobStatus.CANCELLED)
                    } else job
                },
                estimatedRemainingSec = null
            )
        }
        notifyQueueChanged()
        if (prevRunner != null) {
            cancelTransitionJob?.cancel()
            var transition: Job? = null
            transition = viewModelScope.launch {
                try {
                    prevRunner.cancelAndJoin()
                } finally {
                    if (cancelTransitionJob === transition) cancelTransitionJob = null
                }
                startNextQueuedJobIfIdle()
            }
            cancelTransitionJob = transition
        }
    }

    private fun startNextQueuedJobIfIdle() {
        if (activeRunner?.isActive == true || cancelTransitionJob?.isActive == true) return
        val next = _uiState.value.jobs.lastOrNull { it.status == ExportJobStatus.QUEUED } ?: run {
            _uiState.update { it.copy(estimatedRemainingSec = null) }
            return
        }
        startJobRunner(next)
    }

    private fun startJobRunner(job: ExportJob) {
        activeJobId = job.id
        activeJobStartedAtMs = System.currentTimeMillis()
        activeRunner = viewModelScope.launch {
            try {
                mediaRepository.processJobProgress(job).collect { updated ->
                    val current = _uiState.value.jobs.find { it.id == updated.id }
                    if (current?.status == ExportJobStatus.CANCELLED) return@collect
                    val eta = computeEtaSeconds(updated.progressPercent, _uiState.value.queuedCount)
                    _uiState.update { state ->
                        state.copy(
                            jobs = state.jobs.map { if (it.id == updated.id) updated else it },
                            estimatedRemainingSec = if (updated.status == ExportJobStatus.RUNNING) eta else state.estimatedRemainingSec
                        )
                    }
                    if (updated.status == ExportJobStatus.COMPLETED) {
                        onJobCompleted(updated)
                        notifyQueueChanged()
                    } else if (updated.status == ExportJobStatus.FAILED) {
                        notifyQueueChanged()
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } finally {
                if (activeJobId == job.id) {
                    activeRunner = null
                    activeJobId = null
                    notifyQueueChanged()
                    startNextQueuedJobIfIdle()
                }
            }
        }
    }

    private fun computeEtaSeconds(currentJobPct: Int, remainingQueued: Int): Int? {
        if (currentJobPct < 8) return null
        val elapsedMs = (System.currentTimeMillis() - activeJobStartedAtMs).coerceAtLeast(500L)
        val estimatedSingleJobMs = (elapsedMs * 100L) / currentJobPct
        val currentLeftMs = (estimatedSingleJobMs - elapsedMs).coerceAtLeast(0L)
        val totalLeftMs = currentLeftMs + (remainingQueued * estimatedSingleJobMs)
        return (totalLeftMs / 1_000L).toInt().coerceIn(1, 86_400)
    }

    private fun notifyQueueChanged() {
        onQueueChanged(_uiState.value.jobs)
    }

    private fun updateJob(jobId: String, transform: (ExportJob) -> ExportJob) {
        _uiState.update { state ->
            state.copy(jobs = state.jobs.map { if (it.id == jobId) transform(it) else it })
        }
    }
}
