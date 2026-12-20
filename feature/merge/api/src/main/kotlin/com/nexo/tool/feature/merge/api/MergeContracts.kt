package com.nexo.tool.feature.merge.api

import com.nexo.tool.core.model.MergeMediaItem
import com.nexo.tool.core.model.MergeMediaKind

data class MergeUiState(
    val mediaKind: MergeMediaKind = MergeMediaKind.VIDEO,
    val items: List<MergeMediaItem> = emptyList(),
    val outputBaseName: String = "merged_video",
    val isInspecting: Boolean = false,
    val isExporting: Boolean = false,
    val errorMessage: String? = null
) {
    val totalDurationMs: Long get() = items.sumOf { it.durationMs }
    val totalSizeBytes: Long get() = items.sumOf { it.sizeBytes }
    val canExport: Boolean get() = items.size >= 2 && !isInspecting && !isExporting
}

sealed interface MergeUiEvent {
    data class SwitchMediaKind(val kind: MergeMediaKind) : MergeUiEvent
    data class AddMediaUris(val uriStrings: List<String>) : MergeUiEvent
    data class MoveItemUp(val itemId: String) : MergeUiEvent
    data class MoveItemDown(val itemId: String) : MergeUiEvent
    data class RemoveItem(val itemId: String) : MergeUiEvent
    data class UpdateOutputName(val name: String) : MergeUiEvent
    data object DismissError : MergeUiEvent
    data object QueueMerge : MergeUiEvent
}

sealed interface MergeEffect {
    data class ExportQueued(val outputFileName: String) : MergeEffect
    data class ShowMessage(val text: String) : MergeEffect
}
