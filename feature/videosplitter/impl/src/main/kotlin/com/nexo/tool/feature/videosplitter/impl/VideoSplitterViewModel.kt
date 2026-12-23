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
import com.nexo.tool.core.nativeengine.NexoCoreEngine
import com.nexo.tool.feature.videosplitter.api.SplitterMessageKey
import com.nexo.tool.feature.videosplitter.api.VideoSplitterEffect
import com.nexo.tool.feature.videosplitter.api.VideoSplitterUiEvent
import com.nexo.tool.feature.videosplitter.api.VideoSplitterUiState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.ensureActive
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

    private val coverStore = TimeAnchoredCoverStore()
    private val cutHistory = CutHistoryStack()
    private var planJob: Job? = null
    private var coverClearGen = 0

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
                if (!_uiState.value.hasRealSource) {
                    emitMessage(SplitterMessageKey.PICK_VIDEO_TO_PLAY)
                    return
                }
                _uiState.update { it.copy(isPlaying = !it.isPlaying) }
            }
            is VideoSplitterUiEvent.SeekTo -> {
                _uiState.update { it.copy(playheadMs = event.positionMs.coerceIn(0L, it.totalDurationMs)) }
            }
            is VideoSplitterUiEvent.UpdatePlayhead -> {
                _uiState.update {
                    it.copy(playheadMs = event.positionMs.coerceIn(0L, it.totalDurationMs), isPlaying = event.isPlaying)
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
            is VideoSplitterUiEvent.SplitByParts -> {
                val state = _uiState.value
                if (!state.hasRealSource || state.totalDurationMs <= 0L) return
                val parts = event.partCount.coerceIn(2, 100)
                val segDur = (state.totalDurationMs / parts).coerceAtLeast(1_000L)
                val safeOverlap = state.overlapMs.coerceAtMost((segDur / 2L).coerceAtLeast(0L))
                _uiState.update {
                    it.copy(splitMode = SplitMode.UNIFORM, segmentDurationMs = segDur, overlapMs = safeOverlap, errorMessage = null)
                }
                recomputePlan()
            }
            is VideoSplitterUiEvent.AddCustomCutAt -> addCustomCut(event.positionMs)
            VideoSplitterUiEvent.CutAtPlayhead -> addCustomCut(_uiState.value.playheadMs, warnIfInvalid = true)
            VideoSplitterUiEvent.MergeLastTwoSegments -> mergeLastTwoSegments()
            is VideoSplitterUiEvent.RemoveCustomCut -> removeCustomCut(event.positionMs)
            VideoSplitterUiEvent.UndoCustomCut -> applyUndoRedo(isUndo = true)
            VideoSplitterUiEvent.RedoCustomCut -> applyUndoRedo(isUndo = false)
            is VideoSplitterUiEvent.ToggleSegmentSelected -> {
                _uiState.update { state ->
                    val next = state.deselectedSegmentIndices.toMutableSet().apply {
                        if (!add(event.segmentIndex)) remove(event.segmentIndex)
                    }
                    state.copy(deselectedSegmentIndices = next)
                }
            }
            is VideoSplitterUiEvent.SelectAllSegments -> {
                _uiState.update { state ->
                    val next = if (event.selected) emptySet() else state.segments.map { it.index }.toSet()
                    state.copy(deselectedSegmentIndices = next)
                }
            }
            is VideoSplitterUiEvent.ToggleFrameAccurate -> _uiState.update { it.copy(frameAccurate = event.enabled) }
            is VideoSplitterUiEvent.ToggleFadeOutToBlack -> _uiState.update { it.copy(fadeOutToBlack = event.enabled) }
            is VideoSplitterUiEvent.ToggleEpisodeBadge -> _uiState.update { it.copy(episodeBadgeConfig = it.episodeBadgeConfig.copy(enabled = event.enabled)) }
            is VideoSplitterUiEvent.UpdateEpisodeBadgeConfig -> _uiState.update { it.copy(episodeBadgeConfig = event.config) }
            is VideoSplitterUiEvent.PrepareCoverTarget -> _uiState.update { it.copy(activeCoverTargetIndex = event.segmentIndex) }
            is VideoSplitterUiEvent.UpdateSegmentCover -> applySingleSegmentCover(event.segmentIndex, event.cover)
            is VideoSplitterUiEvent.ApplyBatchCover -> applyBatchCover(event.cover)
            VideoSplitterUiEvent.ClearCustomCovers -> clearCustomCovers()
            is VideoSplitterUiEvent.ApplyPreset -> {
                _uiState.update { state ->
                    val maxDur = if (state.totalDurationMs > 10_000L) state.totalDurationMs else 3_600_000L
                    val safeDuration = event.segmentDurationMs.coerceIn(5_000L, maxDur)
                    val safeOverlap = event.overlapMs.coerceIn(0L, (safeDuration / 2L).coerceAtLeast(0L))
                    state.copy(splitMode = SplitMode.UNIFORM, segmentDurationMs = safeDuration, overlapMs = safeOverlap, errorMessage = null)
                }
                if (_uiState.value.hasRealSource) recomputePlan()
                emitMessage(SplitterMessageKey.PRESET_APPLIED)
            }
            VideoSplitterUiEvent.RequestBatchExport -> queueSelectedSegments()
            VideoSplitterUiEvent.DismissError -> _uiState.update { it.copy(errorMessage = null) }
        }
    }

    private fun addCustomCut(positionMs: Long, warnIfInvalid: Boolean = false) {
        val cur = _uiState.value
        if (!cur.hasRealSource || positionMs !in 1_000L until (cur.totalDurationMs - 1_000L)) {
            if (warnIfInvalid) emitMessage(SplitterMessageKey.SCRUB_TO_CUT)
            return
        }
        val nextCuts = (cur.customCutPointsMs + positionMs).distinct().sorted()
        if (nextCuts == cur.customCutPointsMs && cur.splitMode == SplitMode.CUSTOM) return
        cutHistory.pushSnapshot(cur.customCutPointsMs)
        _uiState.update {
            it.copy(splitMode = SplitMode.CUSTOM, customCutPointsMs = nextCuts, canUndoCuts = cutHistory.canUndo, canRedoCuts = cutHistory.canRedo, errorMessage = null)
        }
        recomputePlan()
    }

    private fun removeCustomCut(positionMs: Long) {
        val cur = _uiState.value
        val nextCuts = cur.customCutPointsMs.filterNot { it == positionMs }
        if (nextCuts == cur.customCutPointsMs) return
        cutHistory.pushSnapshot(cur.customCutPointsMs)
        _uiState.update { it.copy(customCutPointsMs = nextCuts, canUndoCuts = cutHistory.canUndo, canRedoCuts = cutHistory.canRedo) }
        recomputePlan()
    }

    private fun mergeLastTwoSegments() {
        val cur = _uiState.value
        if (!cur.hasRealSource || cur.segments.size < 2) return
        val currentCuts = cur.segments.dropLast(1).map { it.coreEndMs }
        if (currentCuts.isEmpty()) return
        cutHistory.pushSnapshot(currentCuts)
        val mergedCuts = currentCuts.dropLast(1)
        _uiState.update {
            it.copy(splitMode = SplitMode.CUSTOM, customCutPointsMs = mergedCuts, canUndoCuts = cutHistory.canUndo, canRedoCuts = cutHistory.canRedo, errorMessage = null)
        }
        recomputePlan()
        emitMessage(SplitterMessageKey.LAST_SEGMENT_MERGED)
    }

    private fun applyUndoRedo(isUndo: Boolean) {
        val cur = _uiState.value
        val restored = (if (isUndo) cutHistory.undo(cur.customCutPointsMs) else cutHistory.redo(cur.customCutPointsMs)) ?: return
        _uiState.update {
            it.copy(splitMode = SplitMode.CUSTOM, customCutPointsMs = restored, canUndoCuts = cutHistory.canUndo, canRedoCuts = cutHistory.canRedo)
        }
        if (cur.hasRealSource) recomputePlan()
    }

    private fun queueSelectedSegments() {
        val state = _uiState.value
        if (!state.hasRealSource) {
            emitMessage(SplitterMessageKey.PICK_VIDEO_BEFORE_EXPORT)
            return
        }
        val selected = state.segments.filterNot { it.index in state.deselectedSegmentIndices }
        if (selected.isEmpty()) {
            emitMessage(SplitterMessageKey.NO_SEGMENTS_SELECTED)
            return
        }
        viewModelScope.launch {
            val jobs = mediaRepository.buildVideoBatchJobs(
                baseFileName = state.sourceFileName.substringBeforeLast('.').ifBlank { "video" },
                segments = selected,
                sourceUriString = state.sourceUriString,
                frameAccurate = state.frameAccurate || state.fadeOutToBlack,
                fadeOutToBlackMs = if (state.fadeOutToBlack) 1_000L else 0L,
                episodeBadge = state.episodeBadgeConfig.takeIf { it.enabled },
                totalSegments = state.segments.size
            )
            onJobsQueued(jobs)
            _effects.send(VideoSplitterEffect.ExportQueued(jobs.size))
        }
    }

    private fun applySingleSegmentCover(segmentIndex: Int, rawCover: CoverRef) {
        val seg = _uiState.value.segments.find { it.index == segmentIndex } ?: return
        val gen = coverClearGen
        val initialRef = rawCover.copy(isCustomCover = true)
        coverStore.setCustomCover(seg.coreStartMs, initialRef)
        _uiState.update { state ->
            state.copy(
                activeCoverTargetIndex = null,
                segments = state.segments.map { if (it.index == segmentIndex) it.copy(cover = initialRef) else it }
            )
        }
        val uriString = rawCover.uriString ?: return
        viewModelScope.launch {
            val cachedUri = mediaRepository.cachePickedCoverImage(uriString, "seg_${seg.coreStartMs}") ?: uriString
            if (gen != coverClearGen) return@launch
            val cachedRef = CoverRef(CoverSourceKind.URI, cachedUri, isCustomCover = true)
            coverStore.setCustomCover(seg.coreStartMs, cachedRef)
            _uiState.update { state ->
                state.copy(segments = state.segments.map { if (it.coreStartMs == seg.coreStartMs) it.copy(cover = cachedRef) else it })
            }
        }
    }

    private fun applyBatchCover(rawCover: CoverRef) {
        val gen = coverClearGen
        val initialRef = rawCover.copy(isCustomCover = true)
        coverStore.setBatchCover(initialRef)
        _uiState.update { state ->
            state.segments.forEach { coverStore.setCustomCover(it.coreStartMs, initialRef) }
            state.copy(activeCoverTargetIndex = null, batchCover = initialRef, segments = state.segments.map { it.copy(cover = initialRef) })
        }
        val uriString = rawCover.uriString ?: return
        viewModelScope.launch {
            val cachedUri = mediaRepository.cachePickedCoverImage(uriString, "batch_cover") ?: uriString
            if (gen != coverClearGen) return@launch
            val cachedRef = CoverRef(CoverSourceKind.URI, cachedUri, isCustomCover = true)
            coverStore.setBatchCover(cachedRef)
            _uiState.update { state ->
                state.segments.forEach { coverStore.setCustomCover(it.coreStartMs, cachedRef) }
                state.copy(batchCover = cachedRef, segments = state.segments.map { it.copy(cover = cachedRef) })
            }
        }
    }

    private fun clearCustomCovers() {
        coverClearGen++
        coverStore.clearCustomCovers()
        _uiState.update { state ->
            state.copy(
                activeCoverTargetIndex = null,
                batchCover = CoverRef(),
                segments = state.segments.map { seg -> seg.copy(cover = coverStore.resolveCover(seg.coreStartMs, seg.coreEndMs) ?: CoverRef()) }
            )
        }
        if (_uiState.value.hasRealSource && _uiState.value.segments.any { !it.cover.hasImage }) {
            recomputePlan(extractRealThumbnails = true)
        }
        emitMessage(SplitterMessageKey.CUSTOM_COVER_CLEARED)
    }

    private fun loadSourceVideo(uriString: String) {
        planJob?.cancel()
        _uiState.update { it.copy(isLoadingSource = true, isPlaying = false, errorMessage = null) }
        viewModelScope.launch {
            mediaRepository.inspectMedia(uriString).fold(
                onSuccess = { info ->
                    coverStore.clear()
                    cutHistory.clear()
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
                            customCutPointsMs = emptyList(),
                            deselectedSegmentIndices = emptySet(),
                            canUndoCuts = false,
                            canRedoCuts = false,
                            playheadMs = 0L,
                            batchCover = CoverRef(),
                            activeCoverTargetIndex = null,
                            isPlaying = false,
                            isLoadingSource = false,
                            errorMessage = null
                        )
                    }
                    recomputePlan(extractRealThumbnails = true)
                },
                onFailure = { err ->
                    _uiState.update { it.copy(isLoadingSource = false, errorMessage = err.message) }
                }
            )
        }
    }

    private fun recomputePlan(extractRealThumbnails: Boolean = _uiState.value.hasRealSource) {
        val snapshot = _uiState.value
        planJob?.cancel()
        planJob = viewModelScope.launch {
            try {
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
                        val hydrated = rawSegments.map { seg ->
                            val chosen = coverStore.resolveCover(seg.coreStartMs, seg.coreEndMs) ?: CoverRef()
                            seg.copy(cover = chosen)
                        }
                        val validIndices = hydrated.map { it.index }.toSet()
                        _uiState.update {
                            it.copy(
                                segments = hydrated,
                                deselectedSegmentIndices = it.deselectedSegmentIndices.intersect(validIndices),
                                errorMessage = null
                            )
                        }
                        val sourceUri = snapshot.sourceUriString
                        if (extractRealThumbnails && !sourceUri.isNullOrBlank() && coverStore.batchCover == null) {
                            val requests = hydrated
                                .filter { !coverStore.hasCustomCoverAt(it.coreStartMs) && !coverStore.hasFreshAutoThumb(it.coreStartMs) }
                                .map { seg ->
                                    Triple(
                                        seg.index,
                                        seg.exportStartMs.coerceAtLeast(0L) * 1_000L,
                                        "seg_${sourceUri.hashCode().toUInt()}_${seg.coreStartMs}.jpg"
                                    )
                                }
                            val startByIndex = hydrated.associate { it.index to it.coreStartMs }
                            mediaRepository.extractVideoFramesBatch(sourceUri, requests) { segIndex, thumbUri ->
                                val coreStart = startByIndex[segIndex] ?: return@extractVideoFramesBatch
                                if (!coverStore.hasCustomCoverAt(coreStart) && coverStore.batchCover == null) {
                                    val ref = CoverRef(CoverSourceKind.URI, thumbUri, isCustomCover = false)
                                    coverStore.setAutoThumb(coreStart, ref)
                                    _uiState.update { st ->
                                        st.copy(
                                            segments = st.segments.map { cur ->
                                                if (cur.coreStartMs == coreStart && !cur.cover.isCustomCover) cur.copy(cover = ref) else cur
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    },
                    onFailure = { err ->
                        _uiState.update { it.copy(errorMessage = err.message) }
                    }
                )
            } catch (ce: CancellationException) {
                throw ce
            }
        }
    }

    private fun emitMessage(key: SplitterMessageKey) {
        viewModelScope.launch { _effects.send(VideoSplitterEffect.ShowLocalizedMessage(key)) }
    }
}
