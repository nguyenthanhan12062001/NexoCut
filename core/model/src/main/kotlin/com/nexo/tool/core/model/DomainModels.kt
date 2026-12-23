package com.nexo.tool.core.model

/**
 * Pure Kotlin domain models for NexoTool (zero android.* imports).
 */
enum class SplitMode {
    UNIFORM,
    CUSTOM
}

enum class AudioOutputFormat(val label: String, val extension: String, val bitrateKbps: Int) {
    MP3_320("MP3 320kbps", "mp3", 320),
    MP3_192("192kbps", "mp3", 192),
    AAC_192("AAC", "aac", 192)
}

enum class ExportJobStatus {
    QUEUED,
    RUNNING,
    PAUSED,
    COMPLETED,
    FAILED,
    CANCELLED
}

enum class ExportMediaType {
    VIDEO_PART,
    AUDIO_TRACK,
    MERGE_MEDIA,
    COMPRESS_VIDEO
}

enum class PresetCategory {
    VIDEO,
    AUDIO
}

enum class PresetIconKind {
    VERTICAL_CLIP,
    LANDSCAPE_HD,
    SHORT_REEL,
    BALANCED_VIDEO,
    AUDIO_STUDIO
}

enum class VideoCoverEmbedMode(val storageKey: String) {
    MP4_METADATA_ATOM("mp4_covr"),
    VIDEO_INTRO_FRAME("intro_frame");

    companion object {
        fun fromStorageKey(key: String?): VideoCoverEmbedMode =
            entries.firstOrNull { it.storageKey == key } ?: MP4_METADATA_ATOM
    }
}

enum class CoverSourceKind {
    NONE,
    URI
}

data class CoverRef(
    val kind: CoverSourceKind = CoverSourceKind.NONE,
    val uriString: String? = null,
    val isCustomCover: Boolean = false
) {
    val hasImage: Boolean get() = kind != CoverSourceKind.NONE
}

data class VideoSegment(
    val index: Int,
    val coreStartMs: Long,
    val coreEndMs: Long,
    val exportStartMs: Long,
    val exportEndMs: Long,
    val appliedOverlapMs: Long,
    val cover: CoverRef = CoverRef()
) {
    val exportDurationMs: Long get() = (exportEndMs - exportStartMs).coerceAtLeast(0L)
    val coreDurationMs: Long get() = (coreEndMs - coreStartMs).coerceAtLeast(0L)
}

data class ArtifactPair(
    val mediaFileName: String,
    val coverFileName: String
)

data class Id3Metadata(
    val title: String,
    val artist: String,
    val album: String = "NexoCut",
    val cover: CoverRef = CoverRef()
)

data class MediaSourceInfo(
    val uriString: String,
    val displayName: String,
    val durationMs: Long,
    val sizeBytes: Long,
    val width: Int = 0,
    val height: Int = 0,
    val bitrateBps: Int = 0,
    val mimeType: String = "",
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val isAudioOnly: Boolean = false
)

data class AudioTrimPlan(
    val sourceUriString: String? = null,
    val sourceFileName: String,
    val sourceSpecLabel: String,
    val totalDurationMs: Long,
    val trimStartMs: Long,
    val trimEndMs: Long,
    val fadeInMs: Long,
    val fadeOutMs: Long,
    val outputFormat: AudioOutputFormat,
    val id3: Id3Metadata,
    val normalizeAudio: Boolean = false
)

data class ExportJob(
    val id: String,
    val fileName: String,
    val pairedCoverName: String? = null,
    val mediaType: ExportMediaType,
    val status: ExportJobStatus,
    val progressPercent: Int,
    val cover: CoverRef = CoverRef(),
    val sourceUriString: String? = null,
    val exportStartMs: Long = 0L,
    val exportEndMs: Long = 0L,
    val outputPath: String? = null,
    val errorMessage: String? = null,
    val frameAccurate: Boolean = false,
    val fadeOutToBlackMs: Long = 0L,
    val videoCoverEmbedMode: VideoCoverEmbedMode = VideoCoverEmbedMode.MP4_METADATA_ATOM,
    val audioTrimPlan: AudioTrimPlan? = null,
    val mergePlan: MergePlan? = null,
    val compressPlan: VideoCompressPlan? = null,
    val episodeBadge: EpisodeBadgeJobSpec? = null
)

enum class MergeMediaKind {
    VIDEO,
    AUDIO
}

data class MergeMediaItem(
    val id: String,
    val uriString: String,
    val displayName: String,
    val durationMs: Long,
    val sizeBytes: Long,
    val width: Int = 0,
    val height: Int = 0,
    val mimeType: String = "",
    val cover: CoverRef = CoverRef()
)

data class MergePlan(
    val mediaKind: MergeMediaKind,
    val items: List<MergeMediaItem>,
    val outputBaseName: String
)

enum class CompressPreset(
    val maxLongSidePx: Int,
    val defaultBitrateBps: Int
) {
    HIGH_1080P(1080, 4_000_000),
    BALANCED_720P(720, 2_500_000),
    SMALL_480P(480, 1_200_000),
    CUSTOM(720, 2_000_000)
}

data class VideoCompressPlan(
    val sourceUriString: String,
    val sourceFileName: String,
    val durationMs: Long,
    val originalSizeBytes: Long,
    val srcWidth: Int,
    val srcHeight: Int,
    val maxLongSidePx: Int,
    val targetBitrateBps: Int,
    val keepAudio: Boolean,
    val outputBaseName: String,
    val targetFps: Int = 0,
    val useHevc: Boolean = false,
    val cover: CoverRef = CoverRef()
)

data class ToolPreset(
    val id: String,
    val title: String,
    val subtitle: String,
    val category: PresetCategory,
    val iconKind: PresetIconKind,
    val segmentDurationMs: Long? = null,
    val overlapMs: Long? = null,
    val audioFormat: AudioOutputFormat? = null
)

data class RecentProject(
    val id: String,
    val fileName: String,
    val subtitle: String,
    val isAudio: Boolean,
    val cover: CoverRef = CoverRef(),
    val sourceUriString: String? = null,
    val outputPath: String? = null,
    val timestampMs: Long = 0L
)

enum class EngineErrorCode {
    INVALID_DURATION,
    INVALID_SEGMENT_DURATION,
    INVALID_OVERLAP,
    INVALID_CUSTOM_CUTS,
    INVALID_RANGE,
    NATIVE_UNAVAILABLE
}

class EngineException(
    val code: EngineErrorCode,
    override val message: String
) : IllegalArgumentException(message)
