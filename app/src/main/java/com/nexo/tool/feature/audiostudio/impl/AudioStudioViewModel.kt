package com.nexo.tool.feature.audiostudio.impl

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nexo.tool.core.common.DispatcherProvider
import com.nexo.tool.core.common.DefaultDispatcherProvider
import com.nexo.tool.core.mediaandroid.MediaPipelineRepository
import com.nexo.tool.core.model.AudioTrimPlan
import com.nexo.tool.core.model.ExportJob
import com.nexo.tool.core.model.Id3Metadata
import com.nexo.tool.feature.audiostudio.api.AudioStudioEffect
import com.nexo.tool.feature.audiostudio.api.AudioStudioUiEvent
import com.nexo.tool.feature.audiostudio.api.AudioStudioUiState
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class AudioStudioViewModel(
    private val mediaRepository: MediaPipelineRepository,
    private val dispatchers: DispatcherProvider = DefaultDispatcherProvider(),
    private val onJobQueued: (ExportJob) -> Unit = {}
) : ViewModel() {

    private val fadeStepsMs = listOf(0L, 1_000L, 2_000L, 3_000L, 5_000L)

    private val _uiState = MutableStateFlow(AudioStudioUiState())
    val uiState: StateFlow<AudioStudioUiState> = _uiState.asStateFlow()

    private val _effects = Channel<AudioStudioEffect>(Channel.BUFFERED)
    val effects: Flow<AudioStudioEffect> = _effects.receiveAsFlow()

    init {
        viewModelScope.launch(dispatchers.default) {
            val peaks = mediaRepository.loadWaveformPeaks(_uiState.value.sourceFileName, buckets = 58)
            _uiState.update { it.copy(waveformPeaks = peaks) }
        }
    }

    fun onEvent(event: AudioStudioUiEvent) {
        when (event) {
            is AudioStudioUiEvent.UpdateTrimStartFraction -> {
                _uiState.update { state ->
                    val maxStart = (state.trimEndMs - 5_000L).coerceAtLeast(0L)
                    val nextStart = (event.fraction.coerceIn(0f, 1f) * state.totalDurationMs).toLong()
                        .coerceIn(0L, maxStart)
                    state.copy(trimStartMs = nextStart)
                }
            }
            is AudioStudioUiEvent.UpdateTrimEndFraction -> {
                _uiState.update { state ->
                    val minEnd = (state.trimStartMs + 5_000L).coerceAtMost(state.totalDurationMs)
                    val nextEnd = (event.fraction.coerceIn(0f, 1f) * state.totalDurationMs).toLong()
                        .coerceIn(minEnd, state.totalDurationMs)
                    state.copy(trimEndMs = nextEnd)
                }
            }
            AudioStudioUiEvent.CycleFadeIn -> {
                _uiState.update { state ->
                    val idx = fadeStepsMs.indexOf(state.fadeInMs)
                    val next = fadeStepsMs[(idx + 1) % fadeStepsMs.size]
                    state.copy(fadeInMs = next)
                }
            }
            AudioStudioUiEvent.CycleFadeOut -> {
                _uiState.update { state ->
                    val idx = fadeStepsMs.indexOf(state.fadeOutMs)
                    val next = fadeStepsMs[(idx + 1) % fadeStepsMs.size]
                    state.copy(fadeOutMs = next)
                }
            }
            is AudioStudioUiEvent.SelectFormat -> {
                _uiState.update { it.copy(outputFormat = event.format) }
            }
            is AudioStudioUiEvent.UpdateCover -> {
                _uiState.update { it.copy(cover = event.cover) }
            }
            is AudioStudioUiEvent.SetId3DialogVisible -> {
                _uiState.update { it.copy(showId3Dialog = event.visible) }
            }
            is AudioStudioUiEvent.SaveId3Metadata -> {
                _uiState.update {
                    it.copy(
                        trackTitle = event.title.trim().ifEmpty { it.trackTitle },
                        trackArtist = event.artist.trim().ifEmpty { it.trackArtist },
                        trackAlbum = event.album.trim().ifEmpty { it.trackAlbum },
                        showId3Dialog = false
                    )
                }
            }
            AudioStudioUiEvent.RequestExportMp3 -> {
                val s = _uiState.value
                viewModelScope.launch {
                    val job = mediaRepository.buildAudioExportJob(
                        AudioTrimPlan(
                            sourceFileName = s.sourceFileName,
                            sourceSpecLabel = s.sourceSpecLabel,
                            totalDurationMs = s.totalDurationMs,
                            trimStartMs = s.trimStartMs,
                            trimEndMs = s.trimEndMs,
                            fadeInMs = s.fadeInMs,
                            fadeOutMs = s.fadeOutMs,
                            outputFormat = s.outputFormat,
                            id3 = Id3Metadata(
                                title = s.trackTitle,
                                artist = s.trackArtist,
                                album = s.trackAlbum,
                                cover = s.cover
                            )
                        )
                    )
                    onJobQueued(job)
                    _effects.send(AudioStudioEffect.ExportQueued(job.fileName))
                }
            }
        }
    }
}
