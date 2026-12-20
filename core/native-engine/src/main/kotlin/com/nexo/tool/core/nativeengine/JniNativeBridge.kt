package com.nexo.tool.core.nativeengine

import com.nexo.tool.core.model.ArtifactPair
import com.nexo.tool.core.model.EngineErrorCode
import com.nexo.tool.core.model.EngineException
import com.nexo.tool.core.model.ExportJobStatus
import com.nexo.tool.core.model.VideoSegment

/**
 * JVM/Android bridge attempting to bind libnexotool_engine.so (C++17).
 * Falls back cleanly to ReferenceCoreEngine when the native binary is unavailable
 * (e.g. JVM unit tests / Robolectric environments without NDK).
 */
class JniNativeBridge : NexoCoreEngine {

    private val reference = ReferenceCoreEngine()
    val isNativeLoaded: Boolean = tryLoadNative()

    override val engineBackendName: String
        get() = if (isNativeLoaded) "cpp17-jni" else "jvm-contract-mirror"

    private external fun nativePlanUniformTypeB(
        totalDurationMs: Long,
        segmentDurationMs: Long,
        overlapMs: Long,
        mergeShortTail: Boolean,
        minTailDurationMs: Long
    ): LongArray?

    private external fun nativePlanCustomTypeB(
        totalDurationMs: Long,
        cutPointsMs: LongArray,
        overlapMs: Long
    ): LongArray?

    private external fun nativeComputeFadeGain(
        positionMs: Long,
        clipDurationMs: Long,
        fadeInMs: Long,
        fadeOutMs: Long
    ): Float

    private external fun nativeApplyFadeEnvelopePcm16(
        pcmSamples: ShortArray,
        sampleRateHz: Int,
        channels: Int,
        fadeInMs: Long,
        fadeOutMs: Long,
        normalizePeak: Boolean
    ): ShortArray?

    private external fun nativeBuildId3v23Tag(
        title: String,
        artist: String,
        album: String,
        coverMime: String,
        coverBytes: ByteArray
    ): ByteArray?

    private external fun nativeBuildSegmentArtifactNames(
        baseName: String,
        partIndex: Int,
        mediaExtension: String,
        coverExtension: String
    ): Array<String>?

    private external fun nativeCanTransitionJobState(
        fromOrdinal: Int,
        toOrdinal: Int
    ): Boolean

    private external fun nativeBuildMp4UdtaCoverBox(
        coverMime: String,
        coverBytes: ByteArray
    ): ByteArray?

    override fun planUniformSplitTypeB(
        totalDurationMs: Long,
        segmentDurationMs: Long,
        overlapMs: Long,
        mergeShortTail: Boolean,
        minTailDurationMs: Long
    ): Result<List<VideoSegment>> {
        if (!isNativeLoaded) {
            return reference.planUniformSplitTypeB(
                totalDurationMs,
                segmentDurationMs,
                overlapMs,
                mergeShortTail,
                minTailDurationMs
            )
        }
        val packed = runCatching {
            nativePlanUniformTypeB(totalDurationMs, segmentDurationMs, overlapMs, mergeShortTail, minTailDurationMs)
        }.getOrElse {
            return Result.failure(EngineException(EngineErrorCode.INVALID_DURATION, it.message ?: "Native planner failure"))
        } ?: return Result.failure(EngineException(EngineErrorCode.INVALID_SEGMENT_DURATION, "Invalid split parameters"))
        return Result.success(unpackSegments(packed))
    }

    override fun planCustomSplitTypeB(
        totalDurationMs: Long,
        cutPointsMs: List<Long>,
        overlapMs: Long
    ): Result<List<VideoSegment>> {
        if (!isNativeLoaded) {
            return reference.planCustomSplitTypeB(totalDurationMs, cutPointsMs, overlapMs)
        }
        val packed = runCatching {
            nativePlanCustomTypeB(totalDurationMs, cutPointsMs.toLongArray(), overlapMs)
        }.getOrElse {
            return Result.failure(EngineException(EngineErrorCode.INVALID_CUSTOM_CUTS, it.message ?: "Native custom planner failure"))
        } ?: return Result.failure(EngineException(EngineErrorCode.INVALID_CUSTOM_CUTS, "Invalid custom cut points"))
        return Result.success(unpackSegments(packed))
    }

    override fun buildSegmentArtifactNames(
        baseName: String,
        partIndex: Int,
        mediaExtension: String,
        coverExtension: String
    ): ArtifactPair {
        if (!isNativeLoaded) {
            return reference.buildSegmentArtifactNames(baseName, partIndex, mediaExtension, coverExtension)
        }
        val names = runCatching {
            nativeBuildSegmentArtifactNames(baseName, partIndex, mediaExtension, coverExtension)
        }.getOrNull()
        return if (names != null && names.size >= 2) {
            ArtifactPair(mediaFileName = names[0], coverFileName = names[1])
        } else {
            reference.buildSegmentArtifactNames(baseName, partIndex, mediaExtension, coverExtension)
        }
    }

    override fun canTransitionJobState(from: ExportJobStatus, to: ExportJobStatus): Boolean =
        if (isNativeLoaded) {
            runCatching { nativeCanTransitionJobState(from.ordinal, to.ordinal) }
                .getOrElse { reference.canTransitionJobState(from, to) }
        } else {
            reference.canTransitionJobState(from, to)
        }

    override fun computeFadeGain(
        positionMs: Long,
        clipDurationMs: Long,
        fadeInMs: Long,
        fadeOutMs: Long
    ): Float = if (isNativeLoaded) {
        nativeComputeFadeGain(positionMs, clipDurationMs, fadeInMs, fadeOutMs)
    } else {
        reference.computeFadeGain(positionMs, clipDurationMs, fadeInMs, fadeOutMs)
    }

    override fun applyFadeEnvelopePcm16(
        pcmSamples: ShortArray,
        sampleRateHz: Int,
        channels: Int,
        fadeInMs: Long,
        fadeOutMs: Long,
        normalizePeak: Boolean
    ): ShortArray {
        if (!isNativeLoaded) {
            return reference.applyFadeEnvelopePcm16(pcmSamples, sampleRateHz, channels, fadeInMs, fadeOutMs, normalizePeak)
        }
        return runCatching {
            nativeApplyFadeEnvelopePcm16(pcmSamples, sampleRateHz, channels, fadeInMs, fadeOutMs, normalizePeak)
        }.getOrNull() ?: reference.applyFadeEnvelopePcm16(pcmSamples, sampleRateHz, channels, fadeInMs, fadeOutMs, normalizePeak)
    }

    override fun buildId3v23Tag(
        title: String,
        artist: String,
        album: String,
        coverMimeType: String,
        coverBytes: ByteArray
    ): Result<ByteArray> {
        if (!isNativeLoaded) {
            return reference.buildId3v23Tag(title, artist, album, coverMimeType, coverBytes)
        }
        val bytes = runCatching {
            nativeBuildId3v23Tag(title, artist, album, coverMimeType, coverBytes)
        }.getOrElse {
            return Result.failure(EngineException(EngineErrorCode.NATIVE_UNAVAILABLE, it.message ?: "ID3 native build failed"))
        } ?: return Result.failure(EngineException(EngineErrorCode.NATIVE_UNAVAILABLE, "Native ID3 serializer returned null"))
        return Result.success(bytes)
    }

    override fun buildMp4UdtaCoverBox(
        coverMimeType: String,
        coverBytes: ByteArray
    ): Result<ByteArray> {
        if (!isNativeLoaded) {
            return reference.buildMp4UdtaCoverBox(coverMimeType, coverBytes)
        }
        val bytes = runCatching {
            nativeBuildMp4UdtaCoverBox(coverMimeType, coverBytes)
        }.getOrElse {
            return Result.failure(EngineException(EngineErrorCode.NATIVE_UNAVAILABLE, it.message ?: "MP4 covr native build failed"))
        } ?: return Result.failure(EngineException(EngineErrorCode.NATIVE_UNAVAILABLE, "Native MP4 covr builder returned null"))
        return Result.success(bytes)
    }

    private fun unpackSegments(packed: LongArray): List<VideoSegment> {
        val stride = 6
        val count = packed.size / stride
        return List(count) { i ->
            val offset = i * stride
            VideoSegment(
                index = packed[offset].toInt(),
                coreStartMs = packed[offset + 1],
                coreEndMs = packed[offset + 2],
                exportStartMs = packed[offset + 3],
                exportEndMs = packed[offset + 4],
                appliedOverlapMs = packed[offset + 5]
            )
        }
    }

    private companion object {
        fun tryLoadNative(): Boolean = try {
            System.loadLibrary("nexotool_engine")
            true
        } catch (_: UnsatisfiedLinkError) {
            false
        } catch (_: SecurityException) {
            false
        }
    }
}
