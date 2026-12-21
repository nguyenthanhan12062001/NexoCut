package com.nexo.tool.feature.compress.impl

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nexo.tool.core.common.DispatcherProvider
import com.nexo.tool.core.mediaandroid.MediaPipelineRepository
import com.nexo.tool.core.mediaandroid.RealVideoCompressor
import com.nexo.tool.core.model.CompressPreset
import com.nexo.tool.core.model.CoverRef
import com.nexo.tool.core.model.CoverSourceKind
import com.nexo.tool.core.model.ExportJob
import com.nexo.tool.core.model.VideoCompressPlan
import com.nexo.tool.feature.compress.api.CompressEffect
import com.nexo.tool.feature.compress.api.CompressUiEvent
import com.nexo.tool.feature.compress.api.CompressUiState
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class CompressViewModel(
    private val mediaRepository: MediaPipelineRepository,
    private val dispatchers: DispatcherProvider,
    private val onJobQueued: (ExportJob) -> Unit
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        CompressUiState(isHevcSupported = RealVideoCompressor.isHevcEncoderAvailable())
    )
    val uiState: StateFlow<CompressUiState> = _uiState.asStateFlow()

    private val _effects = Channel<CompressEffect>(Channel.BUFFERED)
    val effects = _effects.receiveAsFlow()

    fun onEvent(event: CompressUiEvent) {
        when (event) {
            is CompressUiEvent.PickSourceVideo -> loadVideo(event.uriString)
            is CompressUiEvent.SelectPreset -> {
                _uiState.update { state ->
                    state.copy(
                        selectedPreset = event.preset,
                        customBitrateKbps = if (event.preset == CompressPreset.CUSTOM) {
                            state.customBitrateKbps
                        } else {
                            event.preset.defaultBitrateBps / 1_000
                        }
                    )
                }
            }
            is CompressUiEvent.ChangeCustomBitrate -> {
                _uiState.update {
                    it.copy(
                        selectedPreset = CompressPreset.CUSTOM,
                        customBitrateKbps = event.bitrateKbps.coerceIn(500, 8_000)
                    )
                }
            }
            is CompressUiEvent.SelectTargetFps -> _uiState.update {
                it.copy(targetFps = if (event.fps in listOf(0, 30, 60)) event.fps else 0)
            }
            is CompressUiEvent.ToggleHevc -> _uiState.update {
                it.copy(useHevc = it.isHevcSupported && event.enabled)
            }
            is CompressUiEvent.ToggleKeepAudio -> _uiState.update { it.copy(keepAudio = event.keepAudio) }
            is CompressUiEvent.UpdateOutputName -> _uiState.update { it.copy(outputBaseName = event.name) }
            CompressUiEvent.DismissError -> _uiState.update { it.copy(errorMessage = null) }
            CompressUiEvent.QueueCompress -> queueCompressExport()
        }
    }

    private fun loadVideo(uriString: String) {
        viewModelScope.launch(dispatchers.io) {
            _uiState.update { it.copy(isInspecting = true, errorMessage = null) }
            val result = mediaRepository.inspectMedia(uriString)
            result.fold(
                onSuccess = { info ->
                    val frameUri = mediaRepository.extractVideoFrame(
                        uriString,
                        (info.durationMs * 250L).coerceAtLeast(0L),
                        "cmp_${uriString.hashCode().toUInt()}.jpg"
                    )
                    val stem = info.displayName.substringBeforeLast('.').ifBlank { "video" }
                    _uiState.update { state ->
                        state.copy(
                            sourceUriString = uriString,
                            sourceFileName = info.displayName,
                            durationMs = info.durationMs,
                            originalSizeBytes = info.sizeBytes,
                            srcWidth = info.width,
                            srcHeight = info.height,
                            cover = if (frameUri != null) CoverRef(CoverSourceKind.URI, frameUri) else CoverRef(),
                            outputBaseName = "${stem}_compressed",
                            isInspecting = false,
                            errorMessage = null
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isInspecting = false,
                            errorMessage = err.message ?: "Unable to read video metadata"
                        )
                    }
                }
            )
        }
    }

    private fun queueCompressExport() {
        val state = _uiState.value
        val uri = state.sourceUriString ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isExporting = true, errorMessage = null) }
            val plan = VideoCompressPlan(
                sourceUriString = uri,
                sourceFileName = state.sourceFileName,
                durationMs = state.durationMs,
                originalSizeBytes = state.originalSizeBytes,
                srcWidth = state.srcWidth,
                srcHeight = state.srcHeight,
                maxLongSidePx = state.selectedPreset.maxLongSidePx,
                targetBitrateBps = state.effectiveBitrateBps,
                keepAudio = state.keepAudio,
                outputBaseName = state.outputBaseName,
                targetFps = state.targetFps,
                useHevc = state.isHevcSupported && state.useHevc,
                cover = state.cover
            )
            val job = mediaRepository.buildCompressJob(plan)
            onJobQueued(job)
            _uiState.update { it.copy(isExporting = false) }
            _effects.send(CompressEffect.ExportQueued(job.fileName))
        }
    }
}
