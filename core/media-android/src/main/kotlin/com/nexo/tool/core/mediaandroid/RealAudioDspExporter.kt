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
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Streaming audio DSP pipeline: decodes PCM16 chunks to a temporary file while measuring peak
 * amplitude (Pass 1), then streams fixed PCM16 chunks through fade/normalization gain (Pass 2)
 * into AAC-LC .m4a — keeping memory usage bounded even for multi-hour tracks.
 */
object RealAudioDspExporter {

    private const val TIMEOUT_US = 10_000L
    private const val CHUNK_SHORTS = 8_192

    fun exportProcessedAacM4a(
        context: Context,
        coreEngine: NexoCoreEngine,
        sourceUri: Uri,
        plan: AudioTrimPlan,
        outFile: File,
        checkCancelled: () -> Unit = {},
        onProgress: (Int) -> Unit
    ): File {
        if (outFile.exists()) outFile.delete()
        val tempPcm = File(outFile.parentFile ?: context.cacheDir, ".${outFile.name}.pcm.tmp")
        try {
            val stats = decodeTrimmedPcm16ToFile(
                context = context,
                sourceUri = sourceUri,
                trimStartMs = plan.trimStartMs,
                trimEndMs = plan.trimEndMs,
                pcmFile = tempPcm,
                checkCancelled = checkCancelled,
                onProgress = onProgress
            )
            require(stats.totalShorts > 0L) { "Decoded audio contains no PCM samples" }
            checkCancelled()
            onProgress(55)

            val normGain = computePeakNormalizationGain(stats.maxAbsSample, plan.normalizeAudio)
            encodePcmFileToAacM4a(
                pcmFile = tempPcm,
                stats = stats,
                coreEngine = coreEngine,
                fadeInMs = plan.fadeInMs,
                fadeOutMs = plan.fadeOutMs,
                normGain = normGain,
                bitrateBps = (plan.outputFormat.bitrateKbps * 1_000).coerceIn(128_000, 320_000),
                outFile = outFile,
                checkCancelled = checkCancelled,
                onProgress = onProgress
            )
            return outFile
        } finally {
            runCatching { tempPcm.delete() }
        }
    }

    internal data class PcmStreamStats(
        val totalShorts: Long,
        val sampleRateHz: Int,
        val channels: Int,
        val maxAbsSample: Int
    )

    fun computePeakNormalizationGain(maxAbsSample: Int, normalizePeak: Boolean): Float {
        if (!normalizePeak || maxAbsSample <= 0) return 1f
        return ((0.95f * 32767f) / maxAbsSample.toFloat()).coerceIn(1f, 8f)
    }

    fun applyChunkEnvelopePcm16(
        chunk: ShortArray,
        sampleCount: Int,
        startFrameOffset: Long,
        totalFrames: Long,
        sampleRateHz: Int,
        channels: Int,
        fadeInMs: Long,
        fadeOutMs: Long,
        normGain: Float,
        coreEngine: NexoCoreEngine
    ) {
        if (sampleRateHz <= 0 || channels <= 0 || totalFrames <= 0L || sampleCount <= 0) return
        val clipDurationMs = (totalFrames * 1_000L) / sampleRateHz.toLong()
        val frameCount = sampleCount / channels
        for (f in 0 until frameCount) {
            val globalFrame = startFrameOffset + f
            val posMs = (globalFrame * 1_000L) / sampleRateHz.toLong()
            val gain = normGain * coreEngine.computeFadeGain(posMs, clipDurationMs, fadeInMs, fadeOutMs)
            val base = f * channels
            for (ch in 0 until channels) {
                val scaled = (chunk[base + ch].toFloat() * gain).roundToInt()
                chunk[base + ch] = scaled.coerceIn(-32768, 32767).toShort()
            }
        }
    }

    private fun decodeTrimmedPcm16ToFile(
        context: Context,
        sourceUri: Uri,
        trimStartMs: Long,
        trimEndMs: Long,
        pcmFile: File,
        checkCancelled: () -> Unit,
        onProgress: (Int) -> Unit
    ): PcmStreamStats {
        if (pcmFile.exists()) pcmFile.delete()
        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        try {
            extractor.setDataSource(context, sourceUri, null)
            val audioIdx = (0 until extractor.trackCount).firstOrNull { idx ->
                extractor.getTrackFormat(idx).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: error("Source file does not contain an audio track")

            val format = extractor.getTrackFormat(audioIdx)
            MediaIoHelpers.applyBackgroundCodecPriority(format)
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

            val info = MediaCodec.BufferInfo()
            val watchdog = MediaIoHelpers.CodecProgressWatchdog()
            var inputDone = false
            var outputDone = false
            var lastReported = 10
            var totalShorts = 0L
            var maxAbsSample = 0
            var scratchBytes = ByteArray(16_384)

            BufferedOutputStream(pcmFile.outputStream(), 65_536).use { out ->
                while (!outputDone) {
                    checkCancelled()
                    if (!inputDone) {
                        val inIdx = decoder.dequeueInputBuffer(TIMEOUT_US)
                        if (inIdx >= 0) {
                            watchdog.markProgress()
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
                            watchdog.markProgress()
                            val outFmt = decoder.outputFormat
                            sampleRate = outFmt.getIntegerOrDefault(MediaFormat.KEY_SAMPLE_RATE, sampleRate)
                            channels = outFmt.getIntegerOrDefault(MediaFormat.KEY_CHANNEL_COUNT, channels)
                        }
                        outIdx >= 0 -> {
                            watchdog.markProgress()
                            val outBuf = decoder.getOutputBuffer(outIdx)
                            if (outBuf != null && info.size > 0 && info.presentationTimeUs in startUs..endUs) {
                                val evenSize = info.size and 1.inv()
                                if (scratchBytes.size < evenSize) scratchBytes = ByteArray(evenSize)
                                outBuf.position(info.offset)
                                outBuf.get(scratchBytes, 0, evenSize)
                                out.write(scratchBytes, 0, evenSize)
                                var i = 0
                                while (i + 1 < evenSize) {
                                    val lo = scratchBytes[i].toInt() and 0xFF
                                    val hi = scratchBytes[i + 1].toInt()
                                    val s = ((hi shl 8) or lo).toShort().toInt()
                                    val a = abs(s)
                                    if (a > maxAbsSample) maxAbsSample = a
                                    i += 2
                                }
                                totalShorts += (evenSize / 2)
                                val pct = (10 + (((info.presentationTimeUs - startUs).coerceAtLeast(0L) * 42L) / spanUs))
                                    .toInt().coerceIn(10, 52)
                                if (pct - lastReported >= 6) {
                                    lastReported = pct
                                    onProgress(pct)
                                }
                            }
                            decoder.releaseOutputBuffer(outIdx, false)
                            if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outputDone = true
                        }
                        else -> watchdog.checkStalled("audio DSP decoder")
                    }
                }
            }
            return PcmStreamStats(totalShorts, sampleRate, channels, maxAbsSample)
        } finally {
            runCatching { decoder?.stop() }
            runCatching { decoder?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun encodePcmFileToAacM4a(
        pcmFile: File,
        stats: PcmStreamStats,
        coreEngine: NexoCoreEngine,
        fadeInMs: Long,
        fadeOutMs: Long,
        normGain: Float,
        bitrateBps: Int,
        outFile: File,
        checkCancelled: () -> Unit,
        onProgress: (Int) -> Unit
    ) {
        val outFormat = MediaFormat.createAudioFormat(
            MediaFormat.MIMETYPE_AUDIO_AAC,
            stats.sampleRateHz,
            stats.channels
        ).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, bitrateBps)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 64 * 1024)
            MediaIoHelpers.applyBackgroundCodecPriority(this)
        }

        var encoder: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var muxTrack = -1
        var muxStarted = false
        var completedOk = false
        val totalFrames = stats.totalShorts / stats.channels.coerceAtLeast(1)

        try {
            encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).apply {
                configure(outFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                start()
            }
            muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            val encInfo = MediaCodec.BufferInfo()
            val watchdog = MediaIoHelpers.CodecProgressWatchdog()
            val byteChunk = ByteArray(CHUNK_SHORTS * 2)
            val shortChunk = ShortArray(CHUNK_SHORTS)
            var pendingShorts = 0
            var pendingCursor = 0
            var framesFed = 0L
            var eofRead = false
            var inputDone = false
            var outputDone = false
            var lastReported = 60

            BufferedInputStream(pcmFile.inputStream(), 65_536).use { input ->
                while (!outputDone) {
                    checkCancelled()
                    if (!inputDone) {
                        val inIdx = encoder.dequeueInputBuffer(TIMEOUT_US)
                        if (inIdx >= 0) {
                            watchdog.markProgress()
                            if (pendingCursor >= pendingShorts && !eofRead) {
                                val readBytes = readEvenBytes(input, byteChunk)
                                if (readBytes <= 0) {
                                    eofRead = true
                                } else {
                                    val count = readBytes / 2
                                    ByteBuffer.wrap(byteChunk, 0, readBytes)
                                        .order(ByteOrder.LITTLE_ENDIAN)
                                        .asShortBuffer()
                                        .get(shortChunk, 0, count)
                                    applyChunkEnvelopePcm16(
                                        chunk = shortChunk,
                                        sampleCount = count,
                                        startFrameOffset = framesFed,
                                        totalFrames = totalFrames,
                                        sampleRateHz = stats.sampleRateHz,
                                        channels = stats.channels,
                                        fadeInMs = fadeInMs,
                                        fadeOutMs = fadeOutMs,
                                        normGain = normGain,
                                        coreEngine = coreEngine
                                    )
                                    pendingShorts = count
                                    pendingCursor = 0
                                }
                            }
                            if (pendingCursor >= pendingShorts && eofRead) {
                                val eosPtsUs = (framesFed * 1_000_000L) / stats.sampleRateHz
                                encoder.queueInputBuffer(inIdx, 0, 0, eosPtsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                val inBuf = encoder.getInputBuffer(inIdx)!!
                                inBuf.clear()
                                val count = minOf(inBuf.remaining() / 2, pendingShorts - pendingCursor)
                                val outBytes = ByteBuffer.allocate(count * 2).order(ByteOrder.LITTLE_ENDIAN)
                                outBytes.asShortBuffer().put(shortChunk, pendingCursor, count)
                                outBytes.rewind()
                                inBuf.put(outBytes)
                                val ptsUs = (framesFed * 1_000_000L) / stats.sampleRateHz
                                encoder.queueInputBuffer(inIdx, 0, count * 2, ptsUs, 0)
                                pendingCursor += count
                                framesFed += count / stats.channels.coerceAtLeast(1)
                            }
                        }
                    }

                    val outIdx = encoder.dequeueOutputBuffer(encInfo, TIMEOUT_US)
                    when {
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            watchdog.markProgress()
                            muxTrack = muxer.addTrack(encoder.outputFormat)
                            muxer.start()
                            muxStarted = true
                        }
                        outIdx >= 0 -> {
                            watchdog.markProgress()
                            val outBuf = encoder.getOutputBuffer(outIdx)
                            if (outBuf != null && encInfo.size > 0 && muxStarted &&
                                (encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0
                            ) {
                                outBuf.position(encInfo.offset)
                                outBuf.limit(encInfo.offset + encInfo.size)
                                muxer.writeSampleData(muxTrack, outBuf, encInfo)
                                val pct = (60 + ((framesFed * 32L) / totalFrames.coerceAtLeast(1L))).toInt()
                                    .coerceIn(60, 92)
                                if (pct - lastReported >= 6) {
                                    lastReported = pct
                                    onProgress(pct)
                                }
                            }
                            encoder.releaseOutputBuffer(outIdx, false)
                            if ((encInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outputDone = true
                        }
                        else -> watchdog.checkStalled("audio DSP encoder")
                    }
                }
            }
            MediaIoHelpers.safeStopMuxerOrThrow(muxer, muxStarted)
            muxStarted = false
            completedOk = true
        } finally {
            runCatching { encoder?.stop() }
            runCatching { encoder?.release() }
            if (!completedOk && muxStarted) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
        }
    }

    private fun readEvenBytes(input: BufferedInputStream, target: ByteArray): Int {
        var total = 0
        while (total < target.size) {
            val n = input.read(target, total, target.size - total)
            if (n < 0) break
            total += n
        }
        return total and 1.inv()
    }

    private fun MediaFormat.getIntegerOrDefault(key: String, defaultVal: Int): Int =
        if (containsKey(key)) getInteger(key) else defaultVal
}
