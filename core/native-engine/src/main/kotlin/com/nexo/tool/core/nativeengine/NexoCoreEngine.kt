package com.nexo.tool.core.nativeengine

import com.nexo.tool.core.model.ArtifactPair
import com.nexo.tool.core.model.ExportJobStatus
import com.nexo.tool.core.model.VideoSegment
import java.nio.ByteBuffer

/**
 * Explicit typed contract over the C++17 native core engine.
 * Never leaks raw native exceptions or untyped JSON strings into UI.
 */
interface NexoCoreEngine {
    val engineBackendName: String

    fun planUniformSplitTypeB(
        totalDurationMs: Long,
        segmentDurationMs: Long,
        overlapMs: Long,
        mergeShortTail: Boolean = false,
        minTailDurationMs: Long = 10_000L
    ): Result<List<VideoSegment>>

    fun planCustomSplitTypeB(
        totalDurationMs: Long,
        cutPointsMs: List<Long>,
        overlapMs: Long
    ): Result<List<VideoSegment>>

    fun buildSegmentArtifactNames(
        baseName: String,
        partIndex: Int,
        mediaExtension: String = "mp4",
        coverExtension: String = "jpg"
    ): ArtifactPair

    fun canTransitionJobState(from: ExportJobStatus, to: ExportJobStatus): Boolean

    fun computeFadeGain(
        positionMs: Long,
        clipDurationMs: Long,
        fadeInMs: Long,
        fadeOutMs: Long
    ): Float

    fun applyFadeEnvelopePcm16(
        pcmSamples: ShortArray,
        sampleRateHz: Int,
        channels: Int,
        fadeInMs: Long,
        fadeOutMs: Long,
        normalizePeak: Boolean = false
    ): ShortArray

    fun applyFadeEnvelopePcm16InPlace(
        directBuffer: ByteBuffer,
        sampleCount: Int,
        startFrameOffset: Long,
        totalFrames: Long,
        sampleRateHz: Int,
        channels: Int,
        fadeInMs: Long,
        fadeOutMs: Long,
        normGain: Float
    )

    fun buildId3v23Tag(
        title: String,
        artist: String,
        album: String,
        coverMimeType: String = "image/jpeg",
        coverBytes: ByteArray = ByteArray(0)
    ): Result<ByteArray>

    fun buildMp4UdtaCoverBox(
        coverMimeType: String = "image/jpeg",
        coverBytes: ByteArray = ByteArray(0)
    ): Result<ByteArray>
}
