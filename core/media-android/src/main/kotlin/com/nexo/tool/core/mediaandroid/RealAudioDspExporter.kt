package com.nexo.tool.core.mediaandroid

import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import com.nexo.tool.core.model.AudioTrimPlan
import com.nexo.tool.core.nativeengine.NexoCoreEngine
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Decodes trimmed audio via MediaExtractor + MediaCodec into PCM16, runs the C++17 DSP pipeline
 * (Fade In/Out + optional Peak Normalization) via NexoCoreEngine, and encodes back to AAC-LC .m4a.
 */
internal object RealAudioDspExporter {

    private const val TIMEOUT_US = 10_000L

    fun exportProcessedAacM4a(
        context: Context,
        coreEngine: NexoCoreEngine,
        sourceUri: Uri,
        plan: AudioTrimPlan,
        outFile: File,
        onProgress: (Int) -> Unit
    ): File {
        if (outFile.exists()) outFile.delete()
        val decoded = decodeTrimmedPcm16(context, sourceUri, plan.trimStartMs, plan.trimEndMs, onProgress)
        require(decoded.samples.isNotEmpty()) { "Decoded audio contains no PCM samples" }
        onProgress(55)

        val processed = coreEngine.applyFadeEnvelopePcm16(
            pcmSamples = decoded.samples,
            sampleRateHz = decoded.sampleRateHz,
            channels = decoded.channels,
            fadeInMs = plan.fadeInMs,
            fadeOutMs = plan.fadeOutMs,
            normalizePeak = plan.normalizeAudio
        )
        onProgress(68)

        encodePcm16ToAacM4a(
            samples = processed,
            sampleRateHz = decoded.sampleRateHz,
            channels = decoded.channels,
            bitrateBps = (plan.outputFormat.bitrateKbps * 1_000).coerceIn(128_000, 320_000),
            outFile = outFile,
            onProgress = onProgress
        )
        return outFile
    }

    private data class DecodedPcm(
        val samples: ShortArray,
        val sampleRateHz: Int,
        val channels: Int
    )

    private fun decodeTrimmedPcm16(
        context: Context,
        sourceUri: Uri,
        trimStartMs: Long,
        trimEndMs: Long,
        onProgress: (Int) -> Unit
    ): DecodedPcm {
        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        try {
            extractor.setDataSource(context, sourceUri, null)
            val audioIdx = (0 until extractor.trackCount).firstOrNull { idx ->
                extractor.getTrackFormat(idx).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: error("Source file does not contain an audio track")

            val format = extractor.getTrackFormat(audioIdx)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: error("Missing audio MIME type")
            var sampleRate = format.getIntegerOrDefault(MediaFormat.KEY_SAMPLE_RATE, 44_100)
            var channels = format.getIntegerOrDefault(MediaFormat.KEY_CHANNEL_COUNT, 2)

            extractor.selectTrack(audioIdx)
            val startUs = trimStartMs.coerceAtLeast(0L) * 1_000L
            val endUs = trimEndMs.coerceAtLeast(trimStartMs + 500L) * 1_000L
            val spanUs = (endUs - startUs).coerceAtLeast(1_000L)
            if (startUs > 0L) extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

            decoder = MediaCodec.createDecoderByType(mime).apply {
                configure(format, null, null, 0)
                start()
            }

            val collector = ShortBufferAccumulator()
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var lastReported = 10

            while (!outputDone) {
                if (!inputDone) {
                    val inIdx = decoder.dequeueInputBuffer(TIMEOUT_US)
                    if (inIdx >= 0) {
                        val buf = decoder.getInputBuffer(inIdx)!!
                        val size = extractor.readSampleData(buf, 0)
                        val pts = extractor.sampleTime
                        if (size < 0 || pts > endUs) {
                            decoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            decoder.queueInputBuffer(inIdx, 0, size, pts, extractor.sampleFlags)
                            extractor.advance()
                        }
                    }
                }

                val outIdx = decoder.dequeueOutputBuffer(info, TIMEOUT_US)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val outFmt = decoder.outputFormat
                        sampleRate = outFmt.getIntegerOrDefault(MediaFormat.KEY_SAMPLE_RATE, sampleRate)
                        channels = outFmt.getIntegerOrDefault(MediaFormat.KEY_CHANNEL_COUNT, channels)
                    }
                    outIdx >= 0 -> {
                        val outBuf = decoder.getOutputBuffer(outIdx)
                        if (outBuf != null && info.size > 0 && info.presentationTimeUs in startUs..endUs) {
                            outBuf.position(info.offset)
                            outBuf.limit(info.offset + info.size)
                            val shortBuf = outBuf.slice().order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                            val chunk = ShortArray(shortBuf.remaining())
                            shortBuf.get(chunk)
                            collector.append(chunk)

                            val pct = (10 + (((info.presentationTimeUs - startUs).coerceAtLeast(0L) * 42L) / spanUs)).toInt()
                                .coerceIn(10, 52)
                            if (pct - lastReported >= 6) {
                                lastReported = pct
                                onProgress(pct)
                            }
                        }
                        decoder.releaseOutputBuffer(outIdx, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true
                        }
                    }
                }
            }
            return DecodedPcm(collector.toShortArray(), sampleRate, channels)
        } finally {
            runCatching { decoder?.stop() }
            runCatching { decoder?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun encodePcm16ToAacM4a(
        samples: ShortArray,
        sampleRateHz: Int,
        channels: Int,
        bitrateBps: Int,
        outFile: File,
        onProgress: (Int) -> Unit
    ) {
        val outFormat = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRateHz, channels).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, bitrateBps)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 64 * 1024)
        }

        var encoder: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var muxTrack = -1
        var muxStarted = false
        try {
            encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).apply {
                configure(outFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                start()
            }
            muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            val encInfo = MediaCodec.BufferInfo()
            var sampleCursor = 0
            var totalSamplesFed = 0L
            var inputDone = false
            var outputDone = false
            var lastReported = 70

            while (!outputDone) {
                if (!inputDone) {
                    val inIdx = encoder.dequeueInputBuffer(TIMEOUT_US)
                    if (inIdx >= 0) {
                        val inBuf = encoder.getInputBuffer(inIdx)!!
                        inBuf.clear()
                        if (sampleCursor >= samples.size) {
                            val eosPtsUs = ((totalSamplesFed / channels.coerceAtLeast(1)) * 1_000_000L) / sampleRateHz
                            encoder.queueInputBuffer(inIdx, 0, 0, eosPtsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            val maxShorts = inBuf.remaining() / 2
                            val count = minOf(maxShorts, samples.size - sampleCursor)
                            val byteBuf = ByteBuffer.allocate(count * 2).order(ByteOrder.LITTLE_ENDIAN)
                            byteBuf.asShortBuffer().put(samples, sampleCursor, count)
                            byteBuf.rewind()
                            inBuf.put(byteBuf)
                            val ptsUs = ((totalSamplesFed / channels.coerceAtLeast(1)) * 1_000_000L) / sampleRateHz
                            encoder.queueInputBuffer(inIdx, 0, count * 2, ptsUs, 0)
                            sampleCursor += count
                            totalSamplesFed += count
                        }
                    }
                }

                val outIdx = encoder.dequeueOutputBuffer(encInfo, TIMEOUT_US)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        muxTrack = muxer.addTrack(encoder.outputFormat)
                        muxer.start()
                        muxStarted = true
                    }
                    outIdx >= 0 -> {
                        val outBuf = encoder.getOutputBuffer(outIdx)
                        if (outBuf != null && encInfo.size > 0 && muxStarted &&
                            (encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0
                        ) {
                            outBuf.position(encInfo.offset)
                            outBuf.limit(encInfo.offset + encInfo.size)
                            muxer.writeSampleData(muxTrack, outBuf, encInfo)
                            val pct = (70 + ((sampleCursor * 22L) / samples.size.coerceAtLeast(1))).toInt()
                                .coerceIn(70, 92)
                            if (pct - lastReported >= 6) {
                                lastReported = pct
                                onProgress(pct)
                            }
                        }
                        encoder.releaseOutputBuffer(outIdx, false)
                        if ((encInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true
                        }
                    }
                }
            }
        } finally {
            runCatching { encoder?.stop() }
            runCatching { encoder?.release() }
            if (muxStarted) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
        }
    }

    private fun MediaFormat.getIntegerOrDefault(key: String, defaultVal: Int): Int =
        if (containsKey(key)) getInteger(key) else defaultVal

    private class ShortBufferAccumulator {
        private var data = ShortArray(65_536)
        private var size = 0

        fun append(chunk: ShortArray) {
            if (chunk.isEmpty()) return
            if (size + chunk.size > data.size) {
                var newCap = data.size * 2
                while (newCap < size + chunk.size) newCap *= 2
                data = data.copyOf(newCap)
            }
            chunk.copyInto(data, destinationOffset = size)
            size += chunk.size
        }

        fun toShortArray(): ShortArray = data.copyOf(size)
    }
}
