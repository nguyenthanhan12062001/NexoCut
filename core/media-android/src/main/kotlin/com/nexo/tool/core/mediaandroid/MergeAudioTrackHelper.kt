package com.nexo.tool.core.mediaandroid

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import com.nexo.tool.core.model.MergeMediaItem
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Decodes, resamples to 44.1 kHz stereo PCM16, and feeds an AAC-LC encoder track
 * for heterogeneous video merges (including silent fallback for clips lacking audio).
 */
internal object MergeAudioTrackHelper {

    const val TARGET_SAMPLE_RATE = 44_100
    const val TARGET_CHANNELS = 2
    private const val TIMEOUT_US = 10_000L

    fun transcodeClipAudio(
        context: Context,
        item: MergeMediaItem,
        clipDurationUs: Long,
        encoder: MediaCodec,
        totalFramesFedBefore: Long,
        checkCancelled: () -> Unit = {},
        drainAudio: () -> Unit
    ): Long {
        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        var framesFed = totalFramesFedBefore
        try {
            extractor.setDataSource(context, Uri.parse(item.uriString), null)
            val audioIndex = (0 until extractor.trackCount).firstOrNull { i ->
                extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: -1
            if (audioIndex < 0) {
                val silentFrames = ((clipDurationUs * TARGET_SAMPLE_RATE) / 1_000_000L).coerceAtLeast(0L)
                return feedSilenceFrames(encoder, framesFed, silentFrames, checkCancelled, drainAudio)
            }
            val fmt = extractor.getTrackFormat(audioIndex)
            MediaIoHelpers.applyBackgroundCodecPriority(fmt)
            extractor.selectTrack(audioIndex)
            var srcRate = fmt.intOrDefault(MediaFormat.KEY_SAMPLE_RATE, TARGET_SAMPLE_RATE)
            var srcCh = fmt.intOrDefault(MediaFormat.KEY_CHANNEL_COUNT, TARGET_CHANNELS)
            val mime = fmt.getString(MediaFormat.KEY_MIME) ?: error("Missing audio MIME type")

            decoder = MediaCodec.createDecoderByType(mime).apply {
                configure(fmt, null, null, 0)
                start()
            }
            val decInfo = MediaCodec.BufferInfo()
            val watchdog = MediaIoHelpers.CodecProgressWatchdog()
            var inDone = false
            var outDone = false

            while (!outDone) {
                checkCancelled()
                if (!inDone) {
                    val inIdx = decoder.dequeueInputBuffer(TIMEOUT_US)
                    if (inIdx >= 0) {
                        val size = extractor.readSampleData(decoder.getInputBuffer(inIdx)!!, 0)
                        if (size < 0) {
                            decoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inDone = true
                        } else {
                            decoder.queueInputBuffer(inIdx, 0, size, extractor.sampleTime, extractor.sampleFlags)
                            extractor.advance()
                        }
                    }
                }
                val outIdx = decoder.dequeueOutputBuffer(decInfo, TIMEOUT_US)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        watchdog.markProgress()
                        val of = decoder.outputFormat
                        srcRate = of.intOrDefault(MediaFormat.KEY_SAMPLE_RATE, srcRate)
                        srcCh = of.intOrDefault(MediaFormat.KEY_CHANNEL_COUNT, srcCh)
                    }
                    outIdx >= 0 -> {
                        watchdog.markProgress()
                        val buf = decoder.getOutputBuffer(outIdx)
                        if (buf != null && decInfo.size > 0) {
                            buf.position(decInfo.offset)
                            buf.limit(decInfo.offset + decInfo.size)
                            val shortBuf = buf.slice().order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                            val srcShorts = ShortArray(shortBuf.remaining())
                            shortBuf.get(srcShorts)
                            val resampled = resampleToStereo44k(srcShorts, srcRate, srcCh)
                            framesFed = feedStereoPcm(encoder, resampled, framesFed, checkCancelled, drainAudio)
                        }
                        decoder.releaseOutputBuffer(outIdx, false)
                        if ((decInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outDone = true
                    }
                    else -> watchdog.checkStalled("merge audio decoder")
                }
                drainAudio()
            }
            return framesFed
        } finally {
            runCatching { decoder?.stop() }
            runCatching { decoder?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun resampleToStereo44k(src: ShortArray, srcRate: Int, srcCh: Int): ShortArray {
        val ch = srcCh.coerceAtLeast(1)
        val srcFrames = src.size / ch
        if (srcFrames == 0) return ShortArray(0)
        if (srcRate == TARGET_SAMPLE_RATE && ch == TARGET_CHANNELS) return src

        val dstFrames = ((srcFrames.toLong() * TARGET_SAMPLE_RATE) / srcRate.coerceAtLeast(8_000))
            .toInt()
            .coerceAtLeast(1)
        val out = ShortArray(dstFrames * TARGET_CHANNELS)
        for (i in 0 until dstFrames) {
            val srcPos = ((i.toLong() * srcFrames) / dstFrames).toInt().coerceIn(0, srcFrames - 1)
            val base = srcPos * ch
            val left = src[base]
            val right = if (ch > 1) src[base + 1] else left
            out[i * 2] = left
            out[i * 2 + 1] = right
        }
        return out
    }

    private fun feedStereoPcm(
        encoder: MediaCodec,
        pcm: ShortArray,
        framesFedStart: Long,
        checkCancelled: () -> Unit,
        drainAudio: () -> Unit
    ): Long {
        var cursor = 0
        var fed = framesFedStart
        while (cursor < pcm.size) {
            checkCancelled()
            val inIdx = encoder.dequeueInputBuffer(TIMEOUT_US)
            if (inIdx >= 0) {
                val inBuf = encoder.getInputBuffer(inIdx)!!
                inBuf.clear()
                val count = minOf(inBuf.remaining() / 2, pcm.size - cursor)
                val bytes = ByteBuffer.allocate(count * 2).order(ByteOrder.LITTLE_ENDIAN)
                bytes.asShortBuffer().put(pcm, cursor, count)
                bytes.rewind()
                inBuf.put(bytes)
                val pts = (fed * 1_000_000L) / TARGET_SAMPLE_RATE
                encoder.queueInputBuffer(inIdx, 0, count * 2, pts, 0)
                cursor += count
                fed += count / TARGET_CHANNELS
            }
            drainAudio()
        }
        return fed
    }

    private fun feedSilenceFrames(
        encoder: MediaCodec,
        framesFedStart: Long,
        silentFrames: Long,
        checkCancelled: () -> Unit,
        drainAudio: () -> Unit
    ): Long {
        var remaining = silentFrames
        var fed = framesFedStart
        val chunk = ShortArray(2048 * TARGET_CHANNELS)
        while (remaining > 0L) {
            checkCancelled()
            val batchFrames = minOf(remaining, 2048L).toInt()
            val slice = if (batchFrames == 2048) chunk else ShortArray(batchFrames * TARGET_CHANNELS)
            fed = feedStereoPcm(encoder, slice, fed, checkCancelled, drainAudio)
            remaining -= batchFrames
        }
        return fed
    }

    private fun MediaFormat.intOrDefault(key: String, defaultVal: Int): Int =
        runCatching { if (containsKey(key)) getInteger(key) else defaultVal }.getOrDefault(defaultVal)
}
