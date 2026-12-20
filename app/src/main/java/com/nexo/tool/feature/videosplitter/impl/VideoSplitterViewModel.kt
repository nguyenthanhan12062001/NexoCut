package com.nexo.tool.feature.videosplitter.impl

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nexo.tool.core.common.DefaultDispatcherProvider
import com.nexo.tool.core.common.DispatcherProvider
import com.nexo.tool.core.mediaandroid.MediaPipelineRepository
import com.nexo.tool.core.model.CoverRef
import com.nexo.tool.core.model.CoverSourceKind
import com.nexo.tool.core.model.ExportJob
import com.nexo.tool.core.model.SplitMode
import com.nexo.tool.core.model.VideoSegment
import com.nexo.tool.core.nativeengine.NexoCoreEngine
import com.nexo.tool.feature.videosplitter.api.VideoSplitterEffect
import com.nexo.tool.feature.videosplitter.api.VideoSplitterUiEvent
import com.nexo.tool.feature.videosplitter.api.VideoSplitterUiState
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class VideoSplitterViewModel(
    private val coreEngine: NexoCoreEngine,
    private val mediaRepository: MediaPipelineRepository,
    private val dispatchers: DispatcherProvider = DefaultDispatcherProvider(),
    private val onJobsQueued: (List<ExportJob>) -> Unit = {}
) : ViewModel() {

    private val initialCovers = mapOf(
        1 to CoverRef(CoverSourceKind.SAMPLE_SUNSET),
        2 to CoverRef(CoverSourceKind.SAMPLE_CAT),
        3 to CoverRef(CoverSourceKind.SAMPLE_LAVENDER)
    )

    private val coverByIndex = mutableMapOf<Int, CoverRef>().apply { putAll(initialCovers) }

    private val _uiState = MutableStateFlow(
        VideoSplitterUiState(engineBackend = coreEngine.engineBackendName)
    )
    val uiState: StateFlow<VideoSplitterUiState> = _uiState.asStateFlow()

    private val _effects = Channel<VideoSplitterEffect>(Channel.BUFFERED)
    val effects: Flow<VideoSplitterEffect> = _effects.receiveAsFlow()

    init {
        recomputePlan()
    }

    fun onEvent(event: VideoSplitterUiEvent) {
        when (event) {
            VideoSplitterUiEvent.TogglePlayPause -> {
                _uiState.update { it.copy(isPlaying = !it.isPlaying) }
            }
            is VideoSplitterUiEvent.SelectMode -> {
                _uiState.update { it.copy(splitMode = event.mode, errorMessage = null) }
                recomputePlan()
            }
            is VideoSplitterUiEvent.AdjustOverlap -> {
                _uiState.update { state ->
                    val maxOverlap = (state.segmentDurationMs / 2L).coerceAtLeast(1_000L)
                    val next = (state.overlapMs + event.deltaMs).coerceIn(0L, maxOverlap)
                    state.copy(overlapMs = next, errorMessage = null)
                }
                recomputePlan()
            }
            is VideoSplitterUiEvent.AdjustSegmentDuration -> {
                _uiState.update { state ->
                    val next = (state.segmentDurationMs + event.deltaMs).coerceIn(10_000L, state.totalDurationMs)
                    val safeOverlap = state.overlapMs.coerceAtMost((next / 2L).coerceAtLeast(0L))
                    state.copy(segmentDurationMs = next, overlapMs = safeOverlap, errorMessage = null)
                }
                recomputePlan()
            }
            is VideoSplitterUiEvent.AddCustomCutAt -> {
                _uiState.update { state ->
                    if (event.positionMs in 1_000L until state.totalDurationMs - 1_000L) {
                        val nextCuts = (state.customCutPointsMs + event.positionMs).distinct().sorted()
                        state.copy(splitMode = SplitMode.CUSTOM, customCutPointsMs = nextCuts, errorMessage = null)
                    } else {
                        state
                    }
                }
                recomputePlan()
            }
            is VideoSplitterUiEvent.RemoveCustomCut -> {
                _uiState.update { state ->
                    state.copy(customCutPointsMs = state.customCutPointsMs.filterNot { it == event.positionMs })
                }
                recomputePlan()
            }
            is VideoSplitterUiEvent.UpdateSegmentCover -> {
                coverByIndex[event.segmentIndex] = event.cover
                _uiState.update { state ->
                    state.copy(
                        segments = state.segments.map { seg ->
                            if (seg.index == event.segmentIndex) seg.copy(cover = event.cover) else seg
                        }
                    )
                }
            }
            is VideoSplitterUiEvent.ApplyPreset -> {
                _uiState.update { state ->
                    val safeDuration = event.segmentDurationMs.coerceIn(10_000L, state.totalDurationMs)
                    val safeOverlap = event.overlapMs.coerceIn(0L, (safeDuration / 2L).coerceAtLeast(0L))
                    state.copy(
                        splitMode = SplitMode.UNIFORM,
                        segmentDurationMs = safeDuration,
                        overlapMs = safeOverlap,
                        errorMessage = null
                    )
                }
                recomputePlan()
                viewModelScope.launch {
                    _effects.send(VideoSplitterEffect.ShowMessage("Đã áp dụng cấu hình preset"))
                }
            }
            VideoSplitterUiEvent.RequestBatchExport -> {
                val state = _uiState.value
                if (state.segments.isEmpty()) return
                viewModelScope.launch {
                    val jobs = mediaRepository.buildVideoBatchJobs(
                        baseFileName = state.sourceFileName.substringBeforeLast('.'),
                        segments = state.segments
                    )
                    onJobsQueued(jobs)
                    _effects.send(VideoSplitterEffect.ExportQueued(jobs.size))
                }
            }
            VideoSplitterUiEvent.DismissError -> {
                _uiState.update { it.copy(errorMessage = null) }
            }
        }
    }

    private fun recomputePlan() {
        val snapshot = _uiState.value
        viewModelScope.launch {
            val result = withContext(dispatchers.default) {
                when (snapshot.splitMode) {
                    SplitMode.UNIFORM -> coreEngine.planUniformSplitTypeB(
                        totalDurationMs = snapshot.totalDurationMs,
                        segmentDurationMs = snapshot.segmentDurationMs,
                        overlapMs = snapshot.overlapMs
                    )
                    SplitMode.CUSTOM -> coreEngine.planCustomSplitTypeB(
                        totalDurationMs = snapshot.totalDurationMs,
                        cutPointsMs = snapshot.customCutPointsMs,
                        overlapMs = snapshot.overlapMs
                    )
                }
            }
            result.fold(
                onSuccess = { rawSegments ->
                    val hydrated: List<VideoSegment> = rawSegments.map { seg ->
                        seg.copy(cover = coverByIndex[seg.index] ?: CoverRef())
                    }
                    _uiState.update { it.copy(segments = hydrated, errorMessage = null) }
                },
                onFailure = { err ->
                    _uiState.update { it.copy(errorMessage = err.message ?: "Không thể tính toán mốc cắt") }
                }
            )
        }
    }
}
