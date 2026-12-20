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

    private val coverByIndex = mutableMapOf<Int, CoverRef>()

    private val _uiState = MutableStateFlow(
        VideoSplitterUiState(
            sourceFileName = "",
            totalDurationMs = 0L,
            segments = emptyList(),
            customCutPointsMs = emptyList(),
            engineBackend = coreEngine.engineBackendName
        )
    )
    val uiState: StateFlow<VideoSplitterUiState> = _uiState.asStateFlow()

    private val _effects = Channel<VideoSplitterEffect>(Channel.BUFFERED)
    val effects: Flow<VideoSplitterEffect> = _effects.receiveAsFlow()

    fun onEvent(event: VideoSplitterUiEvent) {
        when (event) {
            is VideoSplitterUiEvent.PickSourceVideo -> loadSourceVideo(event.uriString)
            VideoSplitterUiEvent.TogglePlayPause -> {
                val s = _uiState.value
                if (!s.hasRealSource) {
                    viewModelScope.launch {
                        _effects.send(VideoSplitterEffect.ShowMessage("Please pick a video file to play"))
                    }
                    return
                }
                _uiState.update { it.copy(isPlaying = !it.isPlaying) }
            }
            is VideoSplitterUiEvent.SeekTo -> {
                _uiState.update { state ->
                    state.copy(playheadMs = event.positionMs.coerceIn(0L, state.totalDurationMs))
                }
            }
            is VideoSplitterUiEvent.UpdatePlayhead -> {
                _uiState.update { state ->
                    state.copy(
                        playheadMs = event.positionMs.coerceIn(0L, state.totalDurationMs),
                        isPlaying = event.isPlaying
                    )
                }
            }
            is VideoSplitterUiEvent.SelectMode -> {
                _uiState.update { it.copy(splitMode = event.mode, errorMessage = null) }
                if (_uiState.value.hasRealSource) recomputePlan()
            }
            is VideoSplitterUiEvent.AdjustOverlap -> {
                _uiState.update { state ->
                    val maxOverlap = (state.segmentDurationMs / 2L).coerceAtLeast(1_000L)
                    state.copy(overlapMs = (state.overlapMs + event.deltaMs).coerceIn(0L, maxOverlap), errorMessage = null)
                }
                if (_uiState.value.hasRealSource) recomputePlan()
            }
            is VideoSplitterUiEvent.AdjustSegmentDuration -> {
                _uiState.update { state ->
                    val maxDur = if (state.totalDurationMs > 10_000L) state.totalDurationMs else 600_000L
                    val next = (state.segmentDurationMs + event.deltaMs).coerceIn(10_000L, maxDur)
                    val safeOverlap = state.overlapMs.coerceAtMost((next / 2L).coerceAtLeast(0L))
                    state.copy(segmentDurationMs = next, overlapMs = safeOverlap, errorMessage = null)
                }
                if (_uiState.value.hasRealSource) recomputePlan()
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
            VideoSplitterUiEvent.CutAtPlayhead -> {
                val cur = _uiState.value
                val cutPos = cur.playheadMs
                if (!cur.hasRealSource || cutPos !in 1_000L until (cur.totalDurationMs - 1_000L)) {
                    viewModelScope.launch {
                        _effects.send(VideoSplitterEffect.ShowMessage("Scrub away from start/end (≥ 1s) to cut here"))
                    }
                } else {
                    _uiState.update { state ->
                        val nextCuts = (state.customCutPointsMs + cutPos).distinct().sorted()
                        state.copy(splitMode = SplitMode.CUSTOM, customCutPointsMs = nextCuts, errorMessage = null)
                    }
                    recomputePlan()
                }
            }
            is VideoSplitterUiEvent.ToggleFrameAccurate -> {
                _uiState.update { it.copy(frameAccurate = event.enabled) }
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
                    val maxDur = if (state.totalDurationMs > 10_000L) state.totalDurationMs else 3_600_000L
                    val safeDuration = event.segmentDurationMs.coerceIn(5_000L, maxDur)
                    val safeOverlap = event.overlapMs.coerceIn(0L, (safeDuration / 2L).coerceAtLeast(0L))
                    state.copy(
                        splitMode = SplitMode.UNIFORM,
                        segmentDurationMs = safeDuration,
                        overlapMs = safeOverlap,
                        errorMessage = null
                    )
                }
                if (_uiState.value.hasRealSource) recomputePlan()
                viewModelScope.launch {
                    _effects.send(VideoSplitterEffect.ShowMessage("Preset applied"))
                }
            }
            VideoSplitterUiEvent.RequestBatchExport -> {
                val state = _uiState.value
                if (!state.hasRealSource) {
                    viewModelScope.launch {
                        _effects.send(VideoSplitterEffect.ShowMessage("Please pick a video file before exporting"))
                    }
                    return
                }
                if (state.segments.isEmpty()) return
                viewModelScope.launch {
                    val jobs = mediaRepository.buildVideoBatchJobs(
                        baseFileName = state.sourceFileName.substringBeforeLast('.').ifBlank { "video" },
                        segments = state.segments,
                        sourceUriString = state.sourceUriString,
                        frameAccurate = state.frameAccurate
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

    private fun loadSourceVideo(uriString: String) {
        _uiState.update { it.copy(isLoadingSource = true, isPlaying = false, errorMessage = null) }
        viewModelScope.launch {
            val result = mediaRepository.inspectMedia(uriString)
            result.fold(
                onSuccess = { info ->
                    coverByIndex.clear()
                    val safeDuration = info.durationMs.coerceAtLeast(1_000L)
                    val defaultSegMs = (safeDuration / 3L).coerceIn(5_000L, 60_000L)
                    val safeOverlap = _uiState.value.overlapMs.coerceAtMost((defaultSegMs / 2L).coerceAtLeast(0L))
                    val resLabel = if (info.width > 0 && info.height > 0) "${info.width}×${info.height}" else ""
                    _uiState.update {
                        it.copy(
                            sourceUriString = info.uriString,
                            sourceFileName = info.displayName,
                            sourceResolutionLabel = resLabel,
                            totalDurationMs = safeDuration,
                            segmentDurationMs = defaultSegMs,
                            overlapMs = safeOverlap,
                            playheadMs = 0L,
                            isPlaying = false,
                            isLoadingSource = false,
                            errorMessage = null
                        )
                    }
                    recomputePlan(extractRealThumbnails = true)
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isLoadingSource = false,
                            errorMessage = err.message ?: "Unable to read selected video"
                        )
                    }
                }
            )
        }
    }

    private fun recomputePlan(extractRealThumbnails: Boolean = false) {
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
                    val sourceUri = snapshot.sourceUriString
                    if (extractRealThumbnails && !sourceUri.isNullOrBlank()) {
                        hydrated.forEach { seg ->
                            if (coverByIndex[seg.index]?.kind != CoverSourceKind.URI) {
                                launch {
                                    val thumbUri = mediaRepository.extractVideoFrame(
                                        uriString = sourceUri,
                                        timeUs = seg.exportStartMs.coerceAtLeast(0L) * 1_000L,
                                        fileName = "seg_${sourceUri.hashCode()}_${seg.index}.jpg"
                                    )
                                    if (thumbUri != null) {
                                        val ref = CoverRef(CoverSourceKind.URI, thumbUri)
                                        coverByIndex[seg.index] = ref
                                        _uiState.update { st ->
                                            st.copy(
                                                segments = st.segments.map { cur ->
                                                    if (cur.index == seg.index && cur.cover.kind != CoverSourceKind.URI) {
                                                        cur.copy(cover = ref)
                                                    } else cur
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                },
                onFailure = { err ->
                    _uiState.update { it.copy(errorMessage = err.message ?: "Cannot compute split plan") }
                }
            )
        }
    }
}
