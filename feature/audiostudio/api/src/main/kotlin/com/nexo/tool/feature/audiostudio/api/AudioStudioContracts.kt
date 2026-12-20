package com.nexo.tool.feature.audiostudio.api

import com.nexo.tool.core.model.AudioOutputFormat
import com.nexo.tool.core.model.CoverRef
import com.nexo.tool.core.model.CoverSourceKind

data class AudioStudioUiState(
    val sourceUriString: String? = null,
    val sourceFileName: String = "",
    val sourceSpecLabel: String = "",
    val totalDurationMs: Long = 0L,
    val trimStartMs: Long = 0L,
    val trimEndMs: Long = 0L,
    val playheadMs: Long = 0L,
    val isPlaying: Boolean = false,
    val isLoadingSource: Boolean = false,
    val fadeInMs: Long = 1_000L,
    val fadeOutMs: Long = 1_000L,
    val normalizeAudio: Boolean = false,
    val outputFormat: AudioOutputFormat = AudioOutputFormat.MP3_320,
    val trackTitle: String = "",
    val trackArtist: String = "",
    val trackAlbum: String = "",
    val cover: CoverRef = CoverRef(),
    val waveformPeaks: List<Float> = emptyList(),
    val showId3Dialog: Boolean = false,
    val errorMessage: String? = null
) {
    val hasRealSource: Boolean get() = !sourceUriString.isNullOrBlank()
    val usesDspReencode: Boolean get() = fadeInMs > 0L || fadeOutMs > 0L || normalizeAudio
}

sealed interface AudioStudioUiEvent {
    data class PickSourceMedia(val uriString: String) : AudioStudioUiEvent
    data object TogglePlayPause : AudioStudioUiEvent
    data class SeekTo(val positionMs: Long) : AudioStudioUiEvent
    data class UpdatePlayhead(val positionMs: Long, val isPlaying: Boolean) : AudioStudioUiEvent
    data class UpdateTrimStartFraction(val fraction: Float) : AudioStudioUiEvent
    data class UpdateTrimEndFraction(val fraction: Float) : AudioStudioUiEvent
    data object CycleFadeIn : AudioStudioUiEvent
    data object CycleFadeOut : AudioStudioUiEvent
    data object ToggleNormalizeAudio : AudioStudioUiEvent
    data class SelectFormat(val format: AudioOutputFormat) : AudioStudioUiEvent
    data class UpdateCover(val cover: CoverRef) : AudioStudioUiEvent
    data class SetId3DialogVisible(val visible: Boolean) : AudioStudioUiEvent
    data class SaveId3Metadata(val title: String, val artist: String, val album: String) : AudioStudioUiEvent
    data object RequestExportMp3 : AudioStudioUiEvent
    data object DismissError : AudioStudioUiEvent
}

sealed interface AudioStudioEffect {
    data class ExportQueued(val outputFileName: String) : AudioStudioEffect
    data class ShowMessage(val text: String) : AudioStudioEffect
}
