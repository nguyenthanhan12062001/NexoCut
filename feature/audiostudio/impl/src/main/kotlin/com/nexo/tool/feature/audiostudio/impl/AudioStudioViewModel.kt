package com.nexo.tool.feature.audiostudio.impl

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nexo.tool.core.common.DefaultDispatcherProvider
import com.nexo.tool.core.common.DispatcherProvider
import com.nexo.tool.core.mediaandroid.MediaPipelineRepository
import com.nexo.tool.core.model.AudioTrimPlan
import com.nexo.tool.core.model.CoverRef
import com.nexo.tool.core.model.CoverSourceKind
import com.nexo.tool.core.model.ExportJob
import com.nexo.tool.core.model.Id3Metadata
import com.nexo.tool.core.nativeengine.NexoCoreEngine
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
    private val coreEngine: NexoCoreEngine? = null,
    private val dispatchers: DispatcherProvider = DefaultDispatcherProvider(),
    private val onJobQueued: (ExportJob) -> Unit = {}
) : ViewModel() {

    private val fadeStepsMs = listOf(0L, 1_000L, 2_000L, 3_000L, 5_000L)

    private val _uiState = MutableStateFlow(
        AudioStudioUiState(
            sourceFileName = "",
            sourceSpecLabel = "",
            totalDurationMs = 0L,
            trimStartMs = 0L,
            trimEndMs = 0L,
            waveformPeaks = emptyList(),
            trackTitle = "",
            trackArtist = "",
            trackAlbum = "",
            cover = CoverRef()
        )
    )
    val uiState: StateFlow<AudioStudioUiState> = _uiState.asStateFlow()

    private val _effects = Channel<AudioStudioEffect>(Channel.BUFFERED)
    val effects: Flow<AudioStudioEffect> = _effects.receiveAsFlow()

    fun computeLiveFadeGain(positionMs: Long): Float {
        val s = _uiState.value
        val segDuration = (s.trimEndMs - s.trimStartMs).coerceAtLeast(1L)
        val relPos = (positionMs - s.trimStartMs).coerceIn(0L, segDuration)
        return coreEngine?.computeFadeGain(relPos, segDuration, s.fadeInMs, s.fadeOutMs) ?: 1f
    }

    fun onEvent(event: AudioStudioUiEvent) {
        when (event) {
            is AudioStudioUiEvent.PickSourceMedia -> loadSourceMedia(event.uriString)
            AudioStudioUiEvent.TogglePlayPause -> {
                val s = _uiState.value
                if (!s.hasRealSource) {
                    viewModelScope.launch {
                        _effects.send(AudioStudioEffect.ShowMessage("Please pick an MP3/audio/video file to listen"))
                    }
                    return
                }
                _uiState.update { st ->
                    val startAt = if (!st.isPlaying && (st.playheadMs < st.trimStartMs || st.playheadMs >= st.trimEndMs - 300L)) {
                        st.trimStartMs
                    } else {
                        st.playheadMs
                    }
                    st.copy(isPlaying = !st.isPlaying, playheadMs = startAt)
                }
            }
            is AudioStudioUiEvent.SeekTo -> {
                _uiState.update { st ->
                    st.copy(playheadMs = event.positionMs.coerceIn(0L, st.totalDurationMs))
                }
            }
            is AudioStudioUiEvent.UpdatePlayhead -> {
                _uiState.update { st ->
                    st.copy(
                        playheadMs = event.positionMs.coerceIn(0L, st.totalDurationMs),
                        isPlaying = event.isPlaying
                    )
                }
            }
            is AudioStudioUiEvent.UpdateTrimStartFraction -> {
                _uiState.update { state ->
                    val minGap = 2_000L.coerceAtMost(state.totalDurationMs / 2L)
                    val maxStart = (state.trimEndMs - minGap).coerceAtLeast(0L)
                    val nextStart = (event.fraction.coerceIn(0f, 1f) * state.totalDurationMs).toLong()
                        .coerceIn(0L, maxStart)
                    state.copy(trimStartMs = nextStart, playheadMs = nextStart.coerceAtLeast(state.playheadMs))
                }
            }
            is AudioStudioUiEvent.UpdateTrimEndFraction -> {
                _uiState.update { state ->
                    val minGap = 2_000L.coerceAtMost(state.totalDurationMs / 2L)
                    val minEnd = (state.trimStartMs + minGap).coerceAtMost(state.totalDurationMs)
                    val nextEnd = (event.fraction.coerceIn(0f, 1f) * state.totalDurationMs).toLong()
                        .coerceIn(minEnd, state.totalDurationMs)
                    state.copy(trimEndMs = nextEnd, playheadMs = state.playheadMs.coerceAtMost(nextEnd))
                }
            }
            AudioStudioUiEvent.CycleFadeIn -> {
                _uiState.update { state ->
                    val idx = fadeStepsMs.indexOf(state.fadeInMs)
                    state.copy(fadeInMs = fadeStepsMs[(idx + 1) % fadeStepsMs.size])
                }
            }
            AudioStudioUiEvent.CycleFadeOut -> {
                _uiState.update { state ->
                    val idx = fadeStepsMs.indexOf(state.fadeOutMs)
                    state.copy(fadeOutMs = fadeStepsMs[(idx + 1) % fadeStepsMs.size])
                }
            }
            AudioStudioUiEvent.ToggleNormalizeAudio -> {
                _uiState.update { it.copy(normalizeAudio = !it.normalizeAudio) }
            }
            is AudioStudioUiEvent.SelectFormat -> {
                _uiState.update { it.copy(outputFormat = event.format) }
                viewModelScope.launch {
                    _effects.send(AudioStudioEffect.ShowMessage("Audio preset: ${event.format.label}"))
                }
            }
            is AudioStudioUiEvent.UpdateCover -> _uiState.update { it.copy(cover = event.cover) }
            is AudioStudioUiEvent.SetId3DialogVisible -> _uiState.update { it.copy(showId3Dialog = event.visible) }
            is AudioStudioUiEvent.SaveId3Metadata -> {
                _uiState.update {
                    it.copy(
                        trackTitle = event.title.trim().ifEmpty { it.trackTitle },
                        trackArtist = event.artist.trim(),
                        trackAlbum = event.album.trim(),
                        showId3Dialog = false
                    )
                }
            }
            AudioStudioUiEvent.RequestExportMp3 -> {
                val s = _uiState.value
                if (!s.hasRealSource) {
                    viewModelScope.launch {
                        _effects.send(AudioStudioEffect.ShowMessage("Please pick an audio or video file before exporting"))
                    }
                    return
                }
                viewModelScope.launch {
                    val job = mediaRepository.buildAudioExportJob(
                        AudioTrimPlan(
                            sourceUriString = s.sourceUriString,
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
                            ),
                            normalizeAudio = s.normalizeAudio
                        )
                    )
                    onJobQueued(job)
                    _effects.send(AudioStudioEffect.ExportQueued(job.fileName))
                }
            }
            AudioStudioUiEvent.DismissError -> _uiState.update { it.copy(errorMessage = null) }
        }
    }

    private fun loadSourceMedia(uriString: String) {
        _uiState.update { it.copy(isLoadingSource = true, isPlaying = false, errorMessage = null) }
        viewModelScope.launch {
            val infoResult = mediaRepository.inspectMedia(uriString)
            infoResult.fold(
                onSuccess = { info ->
                    val mbLabel = if (info.sizeBytes > 0L) {
                        String.format("%.1f MB", info.sizeBytes / (1024.0 * 1024.0))
                    } else ""
                    val kbpsLabel = if (info.bitrateBps > 0) "${info.bitrateBps / 1000}kbps" else ""
                    val spec = listOf(kbpsLabel, mbLabel).filter { it.isNotBlank() }.joinToString(" • ")
                    val embeddedCoverUri = mediaRepository.extractEmbeddedCover(uriString, info.displayName)
                    val coverRef = if (embeddedCoverUri != null) {
                        CoverRef(CoverSourceKind.URI, embeddedCoverUri)
                    } else {
                        CoverRef()
                    }

                    val safeDuration = info.durationMs.coerceAtLeast(1_000L)
                    _uiState.update {
                        it.copy(
                            sourceUriString = info.uriString,
                            sourceFileName = info.displayName,
                            sourceSpecLabel = spec,
                            totalDurationMs = safeDuration,
                            trimStartMs = 0L,
                            trimEndMs = safeDuration,
                            playheadMs = 0L,
                            isPlaying = false,
                            isLoadingSource = false,
                            trackTitle = info.title ?: info.displayName.substringBeforeLast('.'),
                            trackArtist = info.artist.orEmpty(),
                            trackAlbum = info.album ?: "NexoCut",
                            cover = coverRef,
                            errorMessage = null
                        )
                    }
                    val peaks = mediaRepository.loadWaveformPeaks(
                        sourceFileName = info.displayName,
                        buckets = 58,
                        sourceUriString = info.uriString
                    )
                    _uiState.update { it.copy(waveformPeaks = peaks) }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isLoadingSource = false,
                            errorMessage = err.message ?: "Unable to read selected audio file"
                        )
                    }
                }
            )
        }
    }
}
