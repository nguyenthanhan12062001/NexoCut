package com.nexo.tool.core.mediaandroid

import android.media.MediaCodec
import android.media.MediaExtractor
import java.nio.ByteBuffer

/**
 * Sanitizes samples before writing to Android [android.media.MediaMuxer] in lossless mode.
 *
 * Specifically fixes start-of-file (`startUs == 0`) decode failures rejected by strict decoders
 * (e.g. TikTok/FFmpeg) while tolerated by local players:
 *  - Maps [MediaExtractor.sampleFlags] strictly to [MediaCodec.BufferInfo.flags] (prevents
 *    `SAMPLE_FLAG_ENCRYPTED`/`PARTIAL_FRAME` colliding with `BUFFER_FLAG_CODEC_CONFIG`/`EOS`).
 *  - Drops leading non-keyframe video samples and pre-keyframe negative/priming audio samples.
 *  - Buffers a short initial GOP window to find the true minimum PTS so B-frame reordering at the
 *    start of a video is never flattened to duplicate `0` timestamps.
 *  - Enforces non-negative, non-backward audio timestamps after flushing.
 */
class LosslessMuxSanitizer(
    private val hasVideoTrack: Boolean,
    private val maxBufferedVideoFrames: Int = 12,
    private val maxBufferedSpanUs: Long = 500_000L,
    private val maxBufferedBytes: Int = 6 * 1024 * 1024
) {
    data class SanitizedSample(
        val dstTrack: Int,
        val isVideo: Boolean,
        val data: ByteArray,
        val ptsUs: Long,
        val flags: Int
    )

    private val pending = ArrayDeque<SanitizedSample>()
    private var pendingVideoCount = 0
    private var pendingBytes = 0
    private var firstVideoKeyFrameSeen = !hasVideoTrack
    private var basePtsUs = Long.MIN_VALUE
    private var flushed = false
    private var lastVideoPtsUs = Long.MIN_VALUE
    private var lastAudioPtsUs = Long.MIN_VALUE
    private var minPendingPtsUs = Long.MAX_VALUE
    private var maxPendingPtsUs = Long.MIN_VALUE
    var writtenVideoSamples: Int = 0
        private set
    var writtenAudioSamples: Int = 0
        private set
    var hasNonMonotonicVideoPts: Boolean = false
        private set

    fun ingest(
        dstTrack: Int,
        isVideo: Boolean,
        buffer: ByteBuffer,
        offset: Int,
        size: Int,
        rawPtsUs: Long,
        rawExtractorFlags: Int,
        emit: (dstTrack: Int, data: ByteBuffer, size: Int, ptsUs: Long, flags: Int) -> Unit
    ) {
        if (size <= 0 || rawPtsUs < 0L) return
        val safeFlags = mapExtractorFlagsToBufferFlags(rawExtractorFlags)
        val isKeyFrame = (safeFlags and MediaCodec.BUFFER_FLAG_KEY_FRAME) != 0

        if (!firstVideoKeyFrameSeen) {
            if (!isVideo || !isKeyFrame) return
            firstVideoKeyFrameSeen = true
        }

        if (!flushed) {
            val copy = ByteArray(size)
            val savedPos = buffer.position()
            buffer.position(offset)
            buffer.get(copy, 0, size)
            buffer.position(savedPos)

            pending.addLast(SanitizedSample(dstTrack, isVideo, copy, rawPtsUs, safeFlags))
            pendingBytes += size
            if (isVideo) pendingVideoCount++
            if (rawPtsUs < minPendingPtsUs) minPendingPtsUs = rawPtsUs
            if (rawPtsUs > maxPendingPtsUs) maxPendingPtsUs = rawPtsUs

            val spanUs = if (maxPendingPtsUs >= minPendingPtsUs) maxPendingPtsUs - minPendingPtsUs else 0L
            if (pendingVideoCount >= maxBufferedVideoFrames ||
                spanUs >= maxBufferedSpanUs ||
                pendingBytes >= maxBufferedBytes ||
                (!hasVideoTrack && pending.size >= 8)
            ) {
                flush(emit)
            }
            return
        }

        emitNormalized(dstTrack, isVideo, buffer, offset, size, rawPtsUs, safeFlags, emit)
    }

    fun finish(emit: (dstTrack: Int, data: ByteBuffer, size: Int, ptsUs: Long, flags: Int) -> Unit) {
        if (!flushed && pending.isNotEmpty()) {
            flush(emit)
        }
    }

    private fun flush(emit: (dstTrack: Int, data: ByteBuffer, size: Int, ptsUs: Long, flags: Int) -> Unit) {
        if (flushed) return
        flushed = true
        if (pending.isEmpty()) return
        basePtsUs = pending.minOf { it.ptsUs }
        while (pending.isNotEmpty()) {
            val sample = pending.removeFirst()
            val wrap = ByteBuffer.wrap(sample.data)
            emitNormalized(sample.dstTrack, sample.isVideo, wrap, 0, sample.data.size, sample.ptsUs, sample.flags, emit)
        }
        pendingBytes = 0
        pendingVideoCount = 0
    }

    private fun emitNormalized(
        dstTrack: Int,
        isVideo: Boolean,
        buffer: ByteBuffer,
        offset: Int,
        size: Int,
        rawPtsUs: Long,
        safeFlags: Int,
        emit: (dstTrack: Int, data: ByteBuffer, size: Int, ptsUs: Long, flags: Int) -> Unit
    ) {
        val shifted = rawPtsUs - basePtsUs
        if (shifted < 0L) return
        if (!isVideo) {
            if (lastAudioPtsUs != Long.MIN_VALUE && shifted <= lastAudioPtsUs) return
            lastAudioPtsUs = shifted
            writtenAudioSamples++
        } else {
            if (lastVideoPtsUs != Long.MIN_VALUE && shifted < lastVideoPtsUs) {
                hasNonMonotonicVideoPts = true
            }
            lastVideoPtsUs = shifted
            writtenVideoSamples++
        }
        val savedPos = buffer.position()
        buffer.position(offset)
        emit(dstTrack, buffer, size, shifted, safeFlags)
        buffer.position(savedPos)
    }

    enum class AudioSampleDecision {
        ACCEPT,
        SKIP,
        END_OF_RANGE
    }

    companion object {
        private const val EXTRACTOR_FLAG_SYNC = 1
        private const val BUFFER_FLAG_KEY_FRAME = 1

        /**
         * Distinguishes real EOF (`sampleTrackIndex < 0`) from negative AAC encoder priming
         * timestamps (`samplePtsUs < 0` with a valid track index) so `startUs == 0` trims
         * skip priming packets instead of terminating the entire audio track.
         */
        fun classifyAudioSample(
            sampleTrackIndex: Int,
            samplePtsUs: Long,
            startUs: Long,
            endUs: Long
        ): AudioSampleDecision = when {
            sampleTrackIndex < 0 -> AudioSampleDecision.END_OF_RANGE
            samplePtsUs > endUs -> AudioSampleDecision.END_OF_RANGE
            samplePtsUs < startUs -> AudioSampleDecision.SKIP
            else -> AudioSampleDecision.ACCEPT
        }

        fun mapExtractorFlagsToBufferFlags(rawExtractorFlags: Int): Int {
            // Keep only the sync/key-frame bit; never leak ENCRYPTED (2) or PARTIAL_FRAME (4)
            // into MediaCodec.BufferInfo flags where 2 == CODEC_CONFIG and 4 == END_OF_STREAM.
            return if ((rawExtractorFlags and EXTRACTOR_FLAG_SYNC) != 0 ||
                (rawExtractorFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0
            ) {
                BUFFER_FLAG_KEY_FRAME
            } else {
                0
            }
        }
    }
}
