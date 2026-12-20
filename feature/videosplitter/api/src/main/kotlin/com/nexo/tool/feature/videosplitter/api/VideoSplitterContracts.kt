package com.nexo.tool.feature.videosplitter.api

import com.nexo.tool.core.model.CoverRef
import com.nexo.tool.core.model.SplitMode
import com.nexo.tool.core.model.VideoSegment

data class VideoSplitterUiState(
    val sourceUriString: String? = null,
    val sourceFileName: String = "",
    val sourceResolutionLabel: String = "",
    val totalDurationMs: Long = 260_000L,
    val isPlaying: Boolean = false,
    val playheadMs: Long = 0L,
    val splitMode: SplitMode = SplitMode.UNIFORM,
    val segmentDurationMs: Long = 60_000L,
    val overlapMs: Long = 3_000L,
    val customCutPointsMs: List<Long> = listOf(60_000L, 120_000L, 180_000L),
    val segments: List<VideoSegment> = emptyList(),
    val activeCoverTargetIndex: Int? = null,
    val batchCover: CoverRef = CoverRef(),
    val engineBackend: String = "",
    val errorMessage: String? = null,
    val isLoadingSource: Boolean = false,
    val frameAccurate: Boolean = false
) {
    val hasRealSource: Boolean get() = !sourceUriString.isNullOrBlank()
}

sealed interface VideoSplitterUiEvent {
    data class PickSourceVideo(val uriString: String) : VideoSplitterUiEvent
    data object TogglePlayPause : VideoSplitterUiEvent
    data class SeekTo(val positionMs: Long) : VideoSplitterUiEvent
    data class UpdatePlayhead(val positionMs: Long, val isPlaying: Boolean) : VideoSplitterUiEvent
    data class SelectMode(val mode: SplitMode) : VideoSplitterUiEvent
    data class AdjustOverlap(val deltaMs: Long) : VideoSplitterUiEvent
    data class AdjustSegmentDuration(val deltaMs: Long) : VideoSplitterUiEvent
    data class AddCustomCutAt(val positionMs: Long) : VideoSplitterUiEvent
    data object CutAtPlayhead : VideoSplitterUiEvent
    data class ToggleFrameAccurate(val enabled: Boolean) : VideoSplitterUiEvent
    data class RemoveCustomCut(val positionMs: Long) : VideoSplitterUiEvent
    data class PrepareCoverTarget(val segmentIndex: Int) : VideoSplitterUiEvent
    data class UpdateSegmentCover(val segmentIndex: Int, val cover: CoverRef) : VideoSplitterUiEvent
    data class ApplyBatchCover(val cover: CoverRef) : VideoSplitterUiEvent
    data class ApplyPreset(val segmentDurationMs: Long, val overlapMs: Long) : VideoSplitterUiEvent
    data object RequestBatchExport : VideoSplitterUiEvent
    data object DismissError : VideoSplitterUiEvent
}

sealed interface VideoSplitterEffect {
    data class ExportQueued(val segmentCount: Int) : VideoSplitterEffect
    data class ShowMessage(val text: String) : VideoSplitterEffect
}
