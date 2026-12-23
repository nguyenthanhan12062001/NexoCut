package com.nexo.tool.core.mediaandroid

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import java.io.File
import java.nio.ByteBuffer

/**
 * Frame-accurate video trimmer that decodes from the preceding sync frame,
 * drops frames outside [startUs, endUs], and re-encodes via EGL14 + H.264/AVC MediaCodec
 * with dynamic bitrate scaling, interleaved audio/video muxing, stall watchdog, and cancellation.
 */
internal object FrameAccurateVideoTrimmer {

    private const val TIMEOUT_US = 10_000L
    private const val INTRO_HOLD_DURATION_US = 500_000L

    fun exportSegment(
        context: Context,
        sourceUri: Uri,
        startUs: Long,
        endUs: Long,
        outFile: File,
        coverIntroBitmap: Bitmap? = null,
        fadeOutDurationUs: Long = 0L,
        checkCancelled: () -> Unit = {},
        onProgress: (Int) -> Unit
    ) {
        if (outFile.exists()) outFile.delete()
        val spanUs = (endUs - startUs).coerceAtLeast(1_000L)
        val retrieverBitrateBps = readRetrieverBitrate(context, sourceUri)

        val videoExtractor = MediaExtractor()
        val audioExtractor = MediaExtractor()
        var decoder: MediaCodec? = null
        var encoder: MediaCodec? = null
        var blitter: EglVideoSurfaceBlitter? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        var completedOk = false

        try {
            videoExtractor.setDataSource(context, sourceUri, null)
            val srcVideoIdx = findTrack(videoExtractor, "video/")
            require(srcVideoIdx >= 0) { "No video track found in source file" }
            val inputFormat = videoExtractor.getTrackFormat(srcVideoIdx)
            MediaIoHelpers.applyBackgroundCodecPriority(inputFormat)
            videoExtractor.selectTrack(srcVideoIdx)
            if (startUs > 0L) videoExtractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

            val width = inputFormat.getIntOrDefault(MediaFormat.KEY_WIDTH, 1280).coerceAtLeast(16) / 2 * 2
            val height = inputFormat.getIntOrDefault(MediaFormat.KEY_HEIGHT, 720).coerceAtLeast(16) / 2 * 2
            val rotation = inputFormat.getIntOrDefault(MediaFormat.KEY_ROTATION, 0)
            val fps = inputFormat.getIntOrDefault(MediaFormat.KEY_FRAME_RATE, 30).coerceIn(15, 60)
            val trackBitrate = inputFormat.getIntOrDefault(MediaFormat.KEY_BIT_RATE, 0)
            val targetBitrate = MediaIoHelpers.computeDynamicVideoBitrate(
                width = width,
                height = height,
                fps = fps,
                trackBitrateBps = trackBitrate,
                retrieverBitrateBps = retrieverBitrateBps
            )

            val outVideoFormat = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, targetBitrate)
                setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
                MediaIoHelpers.applyBackgroundCodecPriority(this)
            }

            encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC).apply {
                configure(outVideoFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            }
            blitter = EglVideoSurfaceBlitter(encoder.createInputSurface())
            encoder.start()

            val inputMime = inputFormat.getString(MediaFormat.KEY_MIME) ?: error("Missing video MIME type")
            decoder = MediaCodec.createDecoderByType(inputMime).apply {
                configure(inputFormat, blitter.decoderOutputSurface, null, 0)
                start()
            }

            audioExtractor.setDataSource(context, sourceUri, null)
            val srcAudioIdx = findTrack(audioExtractor, "audio/")
            val hasUsableAudio = if (srcAudioIdx >= 0) {
                audioExtractor.selectTrack(srcAudioIdx)
                if (startUs > 0L) audioExtractor.seekTo(startUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                advanceAudioToStart(audioExtractor, startUs, endUs, checkCancelled)
            } else false
            val audioBuf = if (hasUsableAudio) MediaIoHelpers.allocateCopyBuffer(audioExtractor) else null
            val audioInfo = MediaCodec.BufferInfo()
            var lastAudioOutPtsUs = Long.MIN_VALUE
            var audioDone = !hasUsableAudio

            muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            if (rotation != 0) muxer.setOrientationHint(rotation)

            var muxVideoTrack = -1
            var muxAudioTrack = -1
            val decInfo = MediaCodec.BufferInfo()
            val encInfo = MediaCodec.BufferInfo()
            var inputDone = false
            var decoderDone = false
            var encoderDone = false
            var firstFrameWritten = false
            var lastReported = 10
            val watchdog = MediaIoHelpers.CodecProgressWatchdog()

            val introFrameCount = if (coverIntroBitmap != null) {
                ((INTRO_HOLD_DURATION_US * fps) / 1_000_000L).toInt().coerceIn(2, 30)
            } else 0
            val frameStepUs = (1_000_000L / fps.toLong()).coerceAtLeast(16_667L)
            val ptsOffsetUs = introFrameCount.toLong() * frameStepUs
            val totalOutSpanUs = (spanUs + ptsOffsetUs).coerceAtLeast(1_000L)

            fun interleaveAudioUpTo(targetOutPtsUs: Long) {
                if (!muxerStarted || audioDone || muxAudioTrack < 0 || audioBuf == null) return
                while (true) {
                    checkCancelled()
                    val pts = audioExtractor.sampleTime
                    when (LosslessMuxSanitizer.classifyAudioSample(audioExtractor.sampleTrackIndex, pts, startUs, endUs)) {
                        LosslessMuxSanitizer.AudioSampleDecision.END_OF_RANGE -> {
                            audioDone = true
                            break
                        }
                        LosslessMuxSanitizer.AudioSampleDecision.SKIP -> {
                            if (!audioExtractor.advance()) {
                                audioDone = true
                                break
                            }
                            continue
                        }
                        LosslessMuxSanitizer.AudioSampleDecision.ACCEPT -> {
                            val outPts = ptsOffsetUs + (pts - startUs).coerceAtLeast(0L)
                            if (outPts > targetOutPtsUs) break
                            audioInfo.offset = 0
                            val size = audioExtractor.readSampleData(audioBuf, 0)
                            if (size < 0) {
                                audioDone = true
                                break
                            }
                            if (lastAudioOutPtsUs == Long.MIN_VALUE || outPts > lastAudioOutPtsUs) {
                                audioInfo.size = size
                                audioInfo.presentationTimeUs = outPts
                                audioInfo.flags = LosslessMuxSanitizer.mapExtractorFlagsToBufferFlags(audioExtractor.sampleFlags)
                                muxer.writeSampleData(muxAudioTrack, audioBuf, audioInfo)
                                lastAudioOutPtsUs = outPts
                            }
                            if (!audioExtractor.advance()) {
                                audioDone = true
                                break
                            }
                        }
                    }
                }
            }

            fun drainEncoder(endOfStream: Boolean) {
                if (endOfStream) encoder.signalEndOfInputStream()
                while (true) {
                    checkCancelled()
                    val outIdx = encoder.dequeueOutputBuffer(encInfo, if (endOfStream) TIMEOUT_US else 0L)
                    when {
                        outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                            watchdog.checkStalled("video encoder drain")
                            if (!endOfStream) break
                        }
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            watchdog.markProgress()
                            muxVideoTrack = muxer.addTrack(encoder.outputFormat)
                            if (hasUsableAudio) {
                                muxAudioTrack = muxer.addTrack(audioExtractor.getTrackFormat(srcAudioIdx))
                            }
                            muxer.start()
                            muxerStarted = true
                        }
                        outIdx >= 0 -> {
                            watchdog.markProgress()
                            val data = encoder.getOutputBuffer(outIdx)
                            if (data != null && encInfo.size > 0 && muxerStarted &&
                                (encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0
                            ) {
                                interleaveAudioUpTo(encInfo.presentationTimeUs)
                                data.position(encInfo.offset)
                                data.limit(encInfo.offset + encInfo.size)
                                muxer.writeSampleData(muxVideoTrack, data, encInfo)
                                val pct = (10 + ((encInfo.presentationTimeUs * 76L) / totalOutSpanUs)).toInt()
                                    .coerceIn(10, 86)
                                if (pct - lastReported >= 6) {
                                    lastReported = pct
                                    onProgress(pct)
                                }
                            }
                            encoder.releaseOutputBuffer(outIdx, false)
                            if ((encInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                encoderDone = true
                                break
                            }
                        }
                    }
                }
            }

            if (coverIntroBitmap != null && introFrameCount > 0) {
                val orientedCover = prepareCoverSurfaceBitmap(coverIntroBitmap, width, height, rotation)
                try {
                    for (i in 0 until introFrameCount) {
                        checkCancelled()
                        firstFrameWritten = true
                        blitter.drawBitmapFrame(orientedCover, i.toLong() * frameStepUs, uploadTexture = i == 0)
                        drainEncoder(endOfStream = false)
                    }
                } finally {
                    orientedCover.recycle()
                }
            }

            while (!encoderDone) {
                checkCancelled()
                if (!inputDone) {
                    val inIdx = decoder.dequeueInputBuffer(TIMEOUT_US)
                    if (inIdx >= 0) {
                        watchdog.markProgress()
                        val inBuf = decoder.getInputBuffer(inIdx)!!
                        val size = videoExtractor.readSampleData(inBuf, 0)
                        val pts = videoExtractor.sampleTime
                        if (size < 0 || pts > endUs + 200_000L) {
                            decoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            val decFlags = LosslessMuxSanitizer.mapExtractorFlagsToBufferFlags(videoExtractor.sampleFlags)
                            decoder.queueInputBuffer(inIdx, 0, size, pts, decFlags)
                            videoExtractor.advance()
                        }
                    }
                }

                if (!decoderDone) {
                    val decIdx = decoder.dequeueOutputBuffer(decInfo, TIMEOUT_US)
                    if (decIdx >= 0) {
                        watchdog.markProgress()
                        val eos = (decInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                        val pts = decInfo.presentationTimeUs
                        val inRange = decInfo.size > 0 && pts >= startUs && pts <= endUs
                        decoder.releaseOutputBuffer(decIdx, inRange)
                        if (inRange && blitter.awaitNewImage()) {
                            firstFrameWritten = true
                            val brightness = MediaIoHelpers.computeFadeOutBrightness(pts, startUs, endUs, fadeOutDurationUs)
                            blitter.drawAndSwap(
                                presentationTimeUs = ptsOffsetUs + (pts - startUs).coerceAtLeast(0L),
                                brightness = brightness
                            )
                        }
                        if (eos || pts > endUs) {
                            decoderDone = true
                            drainEncoder(endOfStream = true)
                        } else {
                            drainEncoder(endOfStream = false)
                        }
                    } else {
                        watchdog.checkStalled("video decoder")
                        drainEncoder(endOfStream = false)
                    }
                } else {
                    drainEncoder(endOfStream = true)
                }
            }

            require(firstFrameWritten) { "No frames found inside selected time range" }
            if (muxerStarted && !audioDone) {
                interleaveAudioUpTo(Long.MAX_VALUE)
            }
            MediaIoHelpers.safeStopMuxerOrThrow(muxer, muxerStarted)
            muxerStarted = false
            completedOk = true
            onProgress(90)
        } finally {
            runCatching { decoder?.stop() }
            runCatching { decoder?.release() }
            runCatching { encoder?.stop() }
            runCatching { encoder?.release() }
            runCatching { blitter?.close() }
            if (!completedOk && muxerStarted) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { videoExtractor.release() }
            runCatching { audioExtractor.release() }
        }
    }

    private fun readRetrieverBitrate(context: Context, sourceUri: Uri): Int = runCatching {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, sourceUri)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toIntOrNull() ?: 0
        } finally {
            runCatching { retriever.release() }
        }
    }.getOrDefault(0)

    private fun prepareCoverSurfaceBitmap(
        source: Bitmap,
        dstWidth: Int,
        dstHeight: Int,
        videoRotationDeg: Int
    ): Bitmap {
        val rot = ((videoRotationDeg % 360) + 360) % 360
        val visibleW = if (rot == 90 || rot == 270) dstHeight.toFloat() else dstWidth.toFloat()
        val visibleH = if (rot == 90 || rot == 270) dstWidth.toFloat() else dstHeight.toFloat()
        val scale = minOf(
            visibleW / source.width.coerceAtLeast(1).toFloat(),
            visibleH / source.height.coerceAtLeast(1).toFloat()
        )
        return Bitmap.createBitmap(dstWidth, dstHeight, Bitmap.Config.ARGB_8888).also { out ->
            val canvas = Canvas(out)
            canvas.drawColor(Color.BLACK)
            canvas.translate(dstWidth / 2f, dstHeight / 2f)
            if (rot != 0) canvas.rotate((-rot).toFloat())
            canvas.scale(scale, scale)
            canvas.drawBitmap(source, -source.width / 2f, -source.height / 2f, Paint(Paint.FILTER_BITMAP_FLAG))
        }
    }

    private fun advanceAudioToStart(
        extractor: MediaExtractor,
        startUs: Long,
        endUs: Long,
        checkCancelled: () -> Unit
    ): Boolean {
        while (true) {
            checkCancelled()
            when (LosslessMuxSanitizer.classifyAudioSample(extractor.sampleTrackIndex, extractor.sampleTime, startUs, endUs)) {
                LosslessMuxSanitizer.AudioSampleDecision.END_OF_RANGE -> return false
                LosslessMuxSanitizer.AudioSampleDecision.SKIP -> {
                    if (!extractor.advance()) return false
                }
                LosslessMuxSanitizer.AudioSampleDecision.ACCEPT -> return true
            }
        }
    }

    private fun findTrack(extractor: MediaExtractor, prefix: String): Int =
        (0 until extractor.trackCount).firstOrNull { i ->
            extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME)?.startsWith(prefix) == true
        } ?: -1

    private fun MediaFormat.getIntOrDefault(key: String, defaultVal: Int): Int =
        runCatching { if (containsKey(key)) getInteger(key) else defaultVal }.getOrDefault(defaultVal)
}
