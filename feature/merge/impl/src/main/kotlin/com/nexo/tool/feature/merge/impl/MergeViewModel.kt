package com.nexo.tool.feature.merge.impl

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nexo.tool.core.common.DispatcherProvider
import com.nexo.tool.core.mediaandroid.MediaPipelineRepository
import com.nexo.tool.core.model.CoverRef
import com.nexo.tool.core.model.CoverSourceKind
import com.nexo.tool.core.model.ExportJob
import com.nexo.tool.core.model.MergeMediaItem
import com.nexo.tool.core.model.MergeMediaKind
import com.nexo.tool.core.model.MergePlan
import com.nexo.tool.feature.merge.api.MergeEffect
import com.nexo.tool.feature.merge.api.MergeUiEvent
import com.nexo.tool.feature.merge.api.MergeUiState
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class MergeViewModel(
    private val mediaRepository: MediaPipelineRepository,
    private val dispatchers: DispatcherProvider,
    private val onJobQueued: (ExportJob) -> Unit
) : ViewModel() {

    private val _uiState = MutableStateFlow(MergeUiState())
    val uiState: StateFlow<MergeUiState> = _uiState.asStateFlow()

    private val _effects = Channel<MergeEffect>(Channel.BUFFERED)
    val effects = _effects.receiveAsFlow()

    fun onEvent(event: MergeUiEvent) {
        when (event) {
            is MergeUiEvent.SwitchMediaKind -> {
                if (_uiState.value.mediaKind == event.kind) return
                _uiState.value = MergeUiState(
                    mediaKind = event.kind,
                    outputBaseName = if (event.kind == MergeMediaKind.VIDEO) "merged_video" else "merged_audio"
                )
            }
            is MergeUiEvent.AddMediaUris -> addMediaUris(event.uriStrings)
            is MergeUiEvent.MoveItemUp -> reorder(event.itemId, delta = -1)
            is MergeUiEvent.MoveItemDown -> reorder(event.itemId, delta = 1)
            is MergeUiEvent.RemoveItem -> {
                _uiState.update { state ->
                    state.copy(items = state.items.filterNot { it.id == event.itemId })
                }
            }
            is MergeUiEvent.UpdateOutputName -> {
                _uiState.update { it.copy(outputBaseName = event.name) }
            }
            MergeUiEvent.DismissError -> _uiState.update { it.copy(errorMessage = null) }
            MergeUiEvent.QueueMerge -> queueMergeExport()
        }
    }

    private fun addMediaUris(uriStrings: List<String>) {
        if (uriStrings.isEmpty()) return
        val currentKind = _uiState.value.mediaKind
        viewModelScope.launch(dispatchers.io) {
            _uiState.update { it.copy(isInspecting = true, errorMessage = null) }
            val loaded = mutableListOf<MergeMediaItem>()
            var firstError: String? = null
            uriStrings.forEach { uri ->
                val result = mediaRepository.inspectMedia(uri)
                result.fold(
                    onSuccess = { info ->
                        val coverUri = if (currentKind == MergeMediaKind.VIDEO) {
                            mediaRepository.extractVideoFrame(uri, 0L, "mrg_${uri.hashCode().toUInt()}.jpg")
                        } else {
                            mediaRepository.extractEmbeddedCover(uri, "mrg_art_${uri.hashCode().toUInt()}")
                        }
                        loaded.add(
                            MergeMediaItem(
                                id = "m_${System.nanoTime()}_${loaded.size}",
                                uriString = uri,
                                displayName = info.displayName,
                                durationMs = info.durationMs,
                                sizeBytes = info.sizeBytes,
                                width = info.width,
                                height = info.height,
                                mimeType = info.mimeType,
                                cover = if (coverUri != null) CoverRef(CoverSourceKind.URI, coverUri) else CoverRef()
                            )
                        )
                    },
                    onFailure = { err ->
                        if (firstError == null) firstError = err.message ?: "Unable to read media file"
                    }
                )
            }
            _uiState.update { state ->
                state.copy(
                    items = state.items + loaded,
                    isInspecting = false,
                    errorMessage = firstError
                )
            }
        }
    }

    private fun reorder(itemId: String, delta: Int) {
        _uiState.update { state ->
            val idx = state.items.indexOfFirst { it.id == itemId }
            val target = idx + delta
            if (idx < 0 || target !in state.items.indices) return@update state
            val mutable = state.items.toMutableList()
            val moved = mutable.removeAt(idx)
            mutable.add(target, moved)
            state.copy(items = mutable)
        }
    }

    private fun queueMergeExport() {
        val state = _uiState.value
        if (state.items.size < 2) {
            _uiState.update { it.copy(errorMessage = "Select at least 2 files to merge.") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isExporting = true, errorMessage = null) }
            val plan = MergePlan(
                mediaKind = state.mediaKind,
                items = state.items,
                outputBaseName = state.outputBaseName
            )
            val job = mediaRepository.buildMergeJob(plan)
            onJobQueued(job)
            _uiState.update { it.copy(isExporting = false) }
            _effects.send(MergeEffect.ExportQueued(job.fileName))
        }
    }
}
