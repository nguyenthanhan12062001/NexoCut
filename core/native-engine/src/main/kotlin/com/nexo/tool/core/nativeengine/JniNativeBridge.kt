package com.nexo.tool.core.nativeengine

import com.nexo.tool.core.model.ArtifactPair
import com.nexo.tool.core.model.EngineErrorCode
import com.nexo.tool.core.model.EngineException
import com.nexo.tool.core.model.ExportJobStatus
import com.nexo.tool.core.model.VideoSegment
import java.nio.ByteBuffer

/**
 * JVM/Android bridge binding libnexotool_engine.so (C++17).
 *
 * When [allowFallback] is true (debug builds and JVM/Robolectric tests), falls back to
 * [ReferenceCoreEngine] if the native binary is unavailable or returns null.
 * When [allowFallback] is false (release builds), C++17 JNI is strictly required with zero
 * Kotlin fallback: missing native library or failed native calls fail explicitly.
 */
class JniNativeBridge(
    private val allowFallback: Boolean = true
) : NexoCoreEngine {

    private val nativeLoadError: Throwable? = tryLoadNative()
    val isNativeLoaded: Boolean = nativeLoadError == null
    private val reference: ReferenceCoreEngine? = if (allowFallback) ReferenceCoreEngine() else null

    init {
        if (!isNativeLoaded && !allowFallback) {
            throw IllegalStateException(
                "Native C++17 library 'libnexotool_engine.so' failed to load and Kotlin fallback is disabled for release builds.",
                nativeLoadError
            )
        }
    }

    override val engineBackendName: String
        get() = if (isNativeLoaded) "cpp17-jni" else "jvm-contract-mirror"

    private fun requireFallback(reason: String): ReferenceCoreEngine =
        reference ?: throw IllegalStateException(
            "C++17 native engine call failed ($reason) and Kotlin fallback is disabled for release builds."
        )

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

    private external fun nativeApplyFadeEnvelopePcm16InPlace(
        directBuffer: ByteBuffer,
        sampleCount: Int,
        startFrameOffset: Long,
        totalFrames: Long,
        sampleRateHz: Int,
        channels: Int,
        fadeInMs: Long,
        fadeOutMs: Long,
        normGain: Float
    ): Boolean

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
            return requireFallback("library not loaded").planUniformSplitTypeB(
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
            return requireFallback("library not loaded").planCustomSplitTypeB(totalDurationMs, cutPointsMs, overlapMs)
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
            return requireFallback("library not loaded").buildSegmentArtifactNames(baseName, partIndex, mediaExtension, coverExtension)
        }
        val names = runCatching {
            nativeBuildSegmentArtifactNames(baseName, partIndex, mediaExtension, coverExtension)
        }.getOrElse { err ->
            if (!allowFallback) throw IllegalStateException("nativeBuildSegmentArtifactNames failed in release build", err)
            null
        }
        return if (names != null && names.size >= 2) {
            ArtifactPair(mediaFileName = names[0], coverFileName = names[1])
        } else {
            requireFallback("nativeBuildSegmentArtifactNames returned null or incomplete")
                .buildSegmentArtifactNames(baseName, partIndex, mediaExtension, coverExtension)
        }
    }

    override fun canTransitionJobState(from: ExportJobStatus, to: ExportJobStatus): Boolean {
        if (!isNativeLoaded) {
            return requireFallback("library not loaded").canTransitionJobState(from, to)
        }
        return runCatching { nativeCanTransitionJobState(from.ordinal, to.ordinal) }.getOrElse { err ->
            if (!allowFallback) throw IllegalStateException("nativeCanTransitionJobState failed in release build", err)
            requireFallback("nativeCanTransitionJobState threw").canTransitionJobState(from, to)
        }
    }

    override fun computeFadeGain(
        positionMs: Long,
        clipDurationMs: Long,
        fadeInMs: Long,
        fadeOutMs: Long
    ): Float = if (isNativeLoaded) {
        nativeComputeFadeGain(positionMs, clipDurationMs, fadeInMs, fadeOutMs)
    } else {
        requireFallback("library not loaded").computeFadeGain(positionMs, clipDurationMs, fadeInMs, fadeOutMs)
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
            return requireFallback("library not loaded")
                .applyFadeEnvelopePcm16(pcmSamples, sampleRateHz, channels, fadeInMs, fadeOutMs, normalizePeak)
        }
        return runCatching {
            nativeApplyFadeEnvelopePcm16(pcmSamples, sampleRateHz, channels, fadeInMs, fadeOutMs, normalizePeak)
        }.getOrElse { err ->
            if (!allowFallback) throw IllegalStateException("nativeApplyFadeEnvelopePcm16 failed in release build", err)
            null
        } ?: requireFallback("nativeApplyFadeEnvelopePcm16 returned null")
            .applyFadeEnvelopePcm16(pcmSamples, sampleRateHz, channels, fadeInMs, fadeOutMs, normalizePeak)
    }

    override fun applyFadeEnvelopePcm16InPlace(
        directBuffer: ByteBuffer,
        sampleCount: Int,
        startFrameOffset: Long,
        totalFrames: Long,
        sampleRateHz: Int,
        channels: Int,
        fadeInMs: Long,
        fadeOutMs: Long,
        normGain: Float
    ) {
        if (!isNativeLoaded) {
            requireFallback("library not loaded").applyFadeEnvelopePcm16InPlace(
                directBuffer, sampleCount, startFrameOffset, totalFrames, sampleRateHz, channels, fadeInMs, fadeOutMs, normGain
            )
            return
        }
        if (!directBuffer.isDirect) {
            if (!allowFallback) {
                throw IllegalStateException("applyFadeEnvelopePcm16InPlace requires a direct ByteBuffer in release builds")
            }
            requireFallback("non-direct ByteBuffer").applyFadeEnvelopePcm16InPlace(
                directBuffer, sampleCount, startFrameOffset, totalFrames, sampleRateHz, channels, fadeInMs, fadeOutMs, normGain
            )
            return
        }
        val ok = runCatching {
            nativeApplyFadeEnvelopePcm16InPlace(
                directBuffer, sampleCount, startFrameOffset, totalFrames, sampleRateHz, channels, fadeInMs, fadeOutMs, normGain
            )
        }.getOrElse { err ->
            if (!allowFallback) throw IllegalStateException("nativeApplyFadeEnvelopePcm16InPlace failed in release build", err)
            false
        }
        if (!ok) {
            requireFallback("nativeApplyFadeEnvelopePcm16InPlace returned false").applyFadeEnvelopePcm16InPlace(
                directBuffer, sampleCount, startFrameOffset, totalFrames, sampleRateHz, channels, fadeInMs, fadeOutMs, normGain
            )
        }
    }

    override fun buildId3v23Tag(
        title: String,
        artist: String,
        album: String,
        coverMimeType: String,
        coverBytes: ByteArray
    ): Result<ByteArray> {
        if (!isNativeLoaded) {
            return requireFallback("library not loaded").buildId3v23Tag(title, artist, album, coverMimeType, coverBytes)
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
            return requireFallback("library not loaded").buildMp4UdtaCoverBox(coverMimeType, coverBytes)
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
        fun tryLoadNative(): Throwable? = try {
            System.loadLibrary("nexotool_engine")
            null
        } catch (err: UnsatisfiedLinkError) {
            err
        } catch (err: SecurityException) {
            err
        }
    }
}
