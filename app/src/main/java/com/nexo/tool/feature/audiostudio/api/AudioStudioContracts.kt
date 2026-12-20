package com.nexo.tool.feature.audiostudio.api

import com.nexo.tool.core.model.AudioOutputFormat
import com.nexo.tool.core.model.CoverRef
import com.nexo.tool.core.model.CoverSourceKind

data class AudioStudioUiState(
    val sourceFileName: String = "video_20261220_1452.mp4",
    val sourceSpecLabel: String = "720p • 30fps • 12.4 MB",
    val totalDurationMs: Long = 225_000L, // 03:45.0
    val trimStartMs: Long = 25_000L,
    val trimEndMs: Long = 165_000L,
    val fadeInMs: Long = 1_000L,
    val fadeOutMs: Long = 1_000L,
    val outputFormat: AudioOutputFormat = AudioOutputFormat.MP3_320,
    val trackTitle: String = "Sunset Vibes",
    val trackArtist: String = "NexoCut Music",
    val trackAlbum: String = "NexoCut Studio",
    val cover: CoverRef = CoverRef(CoverSourceKind.SAMPLE_CAT),
    val waveformPeaks: List<Float> = emptyList(),
    val showId3Dialog: Boolean = false
)

sealed interface AudioStudioUiEvent {
    data class UpdateTrimStartFraction(val fraction: Float) : AudioStudioUiEvent
    data class UpdateTrimEndFraction(val fraction: Float) : AudioStudioUiEvent
    data object CycleFadeIn : AudioStudioUiEvent
    data object CycleFadeOut : AudioStudioUiEvent
    data class SelectFormat(val format: AudioOutputFormat) : AudioStudioUiEvent
    data class UpdateCover(val cover: CoverRef) : AudioStudioUiEvent
    data class SetId3DialogVisible(val visible: Boolean) : AudioStudioUiEvent
    data class SaveId3Metadata(val title: String, val artist: String, val album: String) : AudioStudioUiEvent
    data object RequestExportMp3 : AudioStudioUiEvent
}

sealed interface AudioStudioEffect {
    data class ExportQueued(val outputFileName: String) : AudioStudioEffect
}
