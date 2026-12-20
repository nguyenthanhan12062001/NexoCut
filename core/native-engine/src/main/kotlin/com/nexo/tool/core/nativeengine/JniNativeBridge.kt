package com.nexo.tool.core.nativeengine

import com.nexo.tool.core.model.ArtifactPair
import com.nexo.tool.core.model.EngineErrorCode
import com.nexo.tool.core.model.EngineException
import com.nexo.tool.core.model.ExportJobStatus
import com.nexo.tool.core.model.VideoSegment
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets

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

/**
 * Pure Kotlin mirror matching app/src/main/cpp/ behavior 1:1 so JVM unit tests
 * and Robolectric tests can verify every contract without requiring an NDK binary.
 */
class ReferenceCoreEngine : NexoCoreEngine {
    override val engineBackendName: String = "jvm-contract-mirror"

    override fun planUniformSplitTypeB(
        totalDurationMs: Long,
        segmentDurationMs: Long,
        overlapMs: Long,
        mergeShortTail: Boolean,
        minTailDurationMs: Long
    ): Result<List<VideoSegment>> {
        if (totalDurationMs <= 0L) {
            return Result.failure(EngineException(EngineErrorCode.INVALID_DURATION, "Total video duration must be > 0 ms."))
        }
        if (segmentDurationMs <= 0L) {
            return Result.failure(EngineException(EngineErrorCode.INVALID_SEGMENT_DURATION, "Segment duration must be > 0 ms."))
        }
        if (overlapMs < 0L) {
            return Result.failure(EngineException(EngineErrorCode.INVALID_OVERLAP, "Overlap duration must be >= 0 ms."))
        }

        val boundaries = mutableListOf(0L)
        var cursor = segmentDurationMs
        while (cursor < totalDurationMs) {
            boundaries.add(cursor)
            cursor += segmentDurationMs
        }
        boundaries.add(totalDurationMs)

        if (mergeShortTail && boundaries.size >= 3) {
            val tailLength = boundaries.last() - boundaries[boundaries.size - 2]
            if (tailLength < minTailDurationMs) {
                boundaries.removeAt(boundaries.size - 2)
            }
        }
        return buildFromBoundaries(boundaries, overlapMs)
    }

    override fun planCustomSplitTypeB(
        totalDurationMs: Long,
        cutPointsMs: List<Long>,
        overlapMs: Long
    ): Result<List<VideoSegment>> {
        if (totalDurationMs <= 0L) {
            return Result.failure(EngineException(EngineErrorCode.INVALID_DURATION, "Total video duration must be > 0 ms."))
        }
        if (overlapMs < 0L) {
            return Result.failure(EngineException(EngineErrorCode.INVALID_OVERLAP, "Overlap duration must be >= 0 ms."))
        }

        val filtered = cutPointsMs
            .filter { it in 1 until totalDurationMs }
            .distinct()
            .sorted()

        val boundaries = buildList {
            add(0L)
            addAll(filtered)
            add(totalDurationMs)
        }
        return buildFromBoundaries(boundaries, overlapMs)
    }

    private fun buildFromBoundaries(boundaries: List<Long>, overlapMs: Long): Result<List<VideoSegment>> {
        if (boundaries.size < 2) {
            return Result.failure(EngineException(EngineErrorCode.INVALID_CUSTOM_CUTS, "At least two boundaries required."))
        }
        val segments = ArrayList<VideoSegment>(boundaries.size - 1)
        for (i in 0 until boundaries.size - 1) {
            val coreStart = boundaries[i]
            val coreEnd = boundaries[i + 1]
            if (coreEnd <= coreStart) {
                return Result.failure(EngineException(EngineErrorCode.INVALID_CUSTOM_CUTS, "Boundaries must be strictly increasing."))
            }
            val exportStart = if (i == 0) coreStart else (coreStart - overlapMs).coerceAtLeast(0L)
            segments.add(
                VideoSegment(
                    index = i + 1,
                    coreStartMs = coreStart,
                    coreEndMs = coreEnd,
                    exportStartMs = exportStart,
                    exportEndMs = coreEnd,
                    appliedOverlapMs = coreStart - exportStart
                )
            )
        }
        return Result.success(segments)
    }

    override fun buildSegmentArtifactNames(
        baseName: String,
        partIndex: Int,
        mediaExtension: String,
        coverExtension: String
    ): ArtifactPair {
        val sanitized = buildString {
            for (ch in baseName) {
                when {
                    ch.isLetterOrDigit() || ch == '_' || ch == '-' -> append(ch)
                    ch == ' ' || ch == '.' -> if (isNotEmpty() && last() != '_') append('_')
                }
            }
        }.trimEnd('_').ifEmpty { "nexotool_output" }

        val stem = "${sanitized}_part${partIndex.coerceAtLeast(1).toString().padStart(2, '0')}"
        return ArtifactPair(
            mediaFileName = "$stem.$mediaExtension",
            coverFileName = "${stem}_cover.$coverExtension"
        )
    }

    override fun canTransitionJobState(from: ExportJobStatus, to: ExportJobStatus): Boolean {
        if (from == to) return false
        return when (from) {
            ExportJobStatus.QUEUED -> to in setOf(ExportJobStatus.RUNNING, ExportJobStatus.PAUSED, ExportJobStatus.CANCELLED)
            ExportJobStatus.RUNNING -> to in setOf(ExportJobStatus.PAUSED, ExportJobStatus.COMPLETED, ExportJobStatus.FAILED, ExportJobStatus.CANCELLED)
            ExportJobStatus.PAUSED -> to in setOf(ExportJobStatus.QUEUED, ExportJobStatus.RUNNING, ExportJobStatus.CANCELLED)
            ExportJobStatus.FAILED -> to == ExportJobStatus.QUEUED
            ExportJobStatus.COMPLETED, ExportJobStatus.CANCELLED -> false
        }
    }

    override fun computeFadeGain(
        positionMs: Long,
        clipDurationMs: Long,
        fadeInMs: Long,
        fadeOutMs: Long
    ): Float {
        if (clipDurationMs <= 0L) return 0f
        val pos = positionMs.coerceIn(0L, clipDurationMs)
        var gain = 1f
        if (fadeInMs > 0L && pos < fadeInMs) {
            gain = minOf(gain, pos.toFloat() / fadeInMs.toFloat())
        }
        val remaining = clipDurationMs - pos
        if (fadeOutMs > 0L && remaining < fadeOutMs) {
            gain = minOf(gain, remaining.toFloat() / fadeOutMs.toFloat())
        }
        return gain.coerceIn(0f, 1f)
    }

    override fun buildId3v23Tag(
        title: String,
        artist: String,
        album: String,
        coverMimeType: String,
        coverBytes: ByteArray
    ): Result<ByteArray> {
        val body = ByteArrayOutputStream()
        appendTextFrame(body, "TIT2", title)
        appendTextFrame(body, "TPE1", artist)
        appendTextFrame(body, "TALB", album)
        if (coverBytes.isNotEmpty() && coverMimeType.isNotEmpty()) {
            val mimeBytes = coverMimeType.toByteArray(StandardCharsets.ISO_8859_1)
            val frameSize = 1 + mimeBytes.size + 1 + 1 + 1 + coverBytes.size
            body.write("APIC".toByteArray(StandardCharsets.ISO_8859_1))
            writeBigEndian32(body, frameSize)
            body.write(byteArrayOf(0x00, 0x00, 0x00))
            body.write(mimeBytes)
            body.write(0x00)
            body.write(0x03)
            body.write(0x00)
            body.write(coverBytes)
        }
        val bodyBytes = body.toByteArray()
        val tag = ByteArrayOutputStream(10 + bodyBytes.size)
        tag.write(byteArrayOf('I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(), 0x03, 0x00, 0x00))
        writeSyncSafe32(tag, bodyBytes.size)
        tag.write(bodyBytes)
        return Result.success(tag.toByteArray())
    }

    private fun appendTextFrame(out: ByteArrayOutputStream, id: String, value: String) {
        if (value.isEmpty()) return
        val bytes = value.toByteArray(StandardCharsets.UTF_8)
        out.write(id.toByteArray(StandardCharsets.ISO_8859_1))
        writeBigEndian32(out, 1 + bytes.size)
        out.write(byteArrayOf(0x00, 0x00, 0x03))
        out.write(bytes)
    }

    private fun writeBigEndian32(out: ByteArrayOutputStream, value: Int) {
        out.write((value ushr 24) and 0xFF)
        out.write((value ushr 16) and 0xFF)
        out.write((value ushr 8) and 0xFF)
        out.write(value and 0xFF)
    }

    private fun writeSyncSafe32(out: ByteArrayOutputStream, value: Int) {
        out.write((value ushr 21) and 0x7F)
        out.write((value ushr 14) and 0x7F)
        out.write((value ushr 7) and 0x7F)
        out.write(value and 0x7F)
    }
}
