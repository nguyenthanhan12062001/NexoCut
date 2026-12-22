package com.nexo.tool.core.nativeengine

import com.nexo.tool.core.model.ArtifactPair
import com.nexo.tool.core.model.EngineErrorCode
import com.nexo.tool.core.model.EngineException
import com.nexo.tool.core.model.ExportJobStatus
import com.nexo.tool.core.model.VideoSegment
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import kotlin.math.abs
import kotlin.math.roundToInt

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

    override fun applyFadeEnvelopePcm16(
        pcmSamples: ShortArray,
        sampleRateHz: Int,
        channels: Int,
        fadeInMs: Long,
        fadeOutMs: Long,
        normalizePeak: Boolean
    ): ShortArray {
        if (sampleRateHz <= 0 || channels <= 0 || pcmSamples.isEmpty()) return pcmSamples.copyOf()
        val totalFrames = pcmSamples.size / channels
        if (totalFrames == 0) return pcmSamples.copyOf()

        val normGain = if (normalizePeak) computePeakNormalizationGain(pcmSamples) else 1f
        val clipDurationMs = (totalFrames.toLong() * 1_000L) / sampleRateHz.toLong()
        val out = pcmSamples.copyOf()
        for (frame in 0 until totalFrames) {
            val posMs = (frame.toLong() * 1_000L) / sampleRateHz.toLong()
            val gain = normGain * computeFadeGain(posMs, clipDurationMs, fadeInMs, fadeOutMs)
            val base = frame * channels
            for (ch in 0 until channels) {
                val scaled = (out[base + ch].toFloat() * gain).roundToInt()
                out[base + ch] = scaled.coerceIn(-32768, 32767).toShort()
            }
        }
        return out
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
        if (sampleRateHz <= 0 || channels <= 0 || totalFrames <= 0L || sampleCount <= 0) return
        val byteLen = sampleCount * 2
        if (directBuffer.capacity() < byteLen) return
        val shorts = directBuffer.duplicate().apply {
            clear()
            limit(byteLen)
        }.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        val clipDurationMs = (totalFrames * 1_000L) / sampleRateHz.toLong()
        val frameCount = sampleCount / channels
        for (f in 0 until frameCount) {
            val posMs = ((startFrameOffset + f) * 1_000L) / sampleRateHz.toLong()
            val gain = normGain * computeFadeGain(posMs, clipDurationMs, fadeInMs, fadeOutMs)
            val base = f * channels
            for (ch in 0 until channels) {
                val idx = base + ch
                val scaled = (shorts.get(idx).toFloat() * gain).roundToInt()
                shorts.put(idx, scaled.coerceIn(-32768, 32767).toShort())
            }
        }
    }

    private fun computePeakNormalizationGain(samples: ShortArray): Float {
        var maxAbs = 0
        for (s in samples) {
            val a = abs(s.toInt())
            if (a > maxAbs) maxAbs = a
        }
        if (maxAbs <= 0) return 1f
        val rawGain = (0.95f * 32767f) / maxAbs.toFloat()
        return rawGain.coerceIn(1f, 8f)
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

    override fun buildMp4UdtaCoverBox(
        coverMimeType: String,
        coverBytes: ByteArray
    ): Result<ByteArray> {
        if (coverBytes.isEmpty()) return Result.success(ByteArray(0))
        val isPng = coverMimeType.contains("png", ignoreCase = true)
        val dataType = if (isPng) 14 else 13
        val dataSize = 16 + coverBytes.size
        val covrSize = 8 + dataSize
        val ilstSize = 8 + covrSize
        val hdlrSize = 33
        val metaSize = 12 + hdlrSize + ilstSize
        val udtaSize = 8 + metaSize

        val out = ByteArrayOutputStream(udtaSize)
        fun writeTag(tag: String) = out.write(tag.toByteArray(StandardCharsets.ISO_8859_1))

        writeBigEndian32(out, udtaSize)
        writeTag("udta")

        writeBigEndian32(out, metaSize)
        writeTag("meta")
        writeBigEndian32(out, 0)

        writeBigEndian32(out, hdlrSize)
        writeTag("hdlr")
        writeBigEndian32(out, 0)
        writeBigEndian32(out, 0)
        writeTag("mdir")
        writeTag("appl")
        writeBigEndian32(out, 0)
        writeBigEndian32(out, 0)
        out.write(0x00)

        writeBigEndian32(out, ilstSize)
        writeTag("ilst")
        writeBigEndian32(out, covrSize)
        writeTag("covr")
        writeBigEndian32(out, dataSize)
        writeTag("data")
        writeBigEndian32(out, dataType)
        writeBigEndian32(out, 0)
        out.write(coverBytes)

        return Result.success(out.toByteArray())
    }
}
