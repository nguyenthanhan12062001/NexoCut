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
import android.media.MediaMuxer
import android.net.Uri
import java.io.File
import java.nio.ByteBuffer

/**
 * Frame-accurate video trimmer that decodes from the preceding sync frame,
 * drops frames outside [startUs, endUs], and re-encodes via EGL14 + H.264/AVC MediaCodec
 * with exact presentation timestamps while preserving audio in-range.
 */
internal object FrameAccurateVideoTrimmer {

    private const val TIMEOUT_US = 10_000L
    private const val COPY_BUFFER_BYTES = 1024 * 1024

    private const val INTRO_HOLD_DURATION_US = 500_000L

    fun exportSegment(
        context: Context,
        sourceUri: Uri,
        startUs: Long,
        endUs: Long,
        outFile: File,
        coverIntroBitmap: Bitmap? = null,
        onProgress: (Int) -> Unit
    ) {
        if (outFile.exists()) outFile.delete()
        val spanUs = (endUs - startUs).coerceAtLeast(1_000L)

        val videoExtractor = MediaExtractor()
        val audioExtractor = MediaExtractor()
        var decoder: MediaCodec? = null
        var encoder: MediaCodec? = null
        var blitter: EglVideoSurfaceBlitter? = null
        var muxer: MediaMuxer? = null

        try {
            videoExtractor.setDataSource(context, sourceUri, null)
            val srcVideoIdx = findTrack(videoExtractor, "video/")
            require(srcVideoIdx >= 0) { "No video track found in source file" }
            val inputFormat = videoExtractor.getTrackFormat(srcVideoIdx)
            videoExtractor.selectTrack(srcVideoIdx)
            if (startUs > 0L) videoExtractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

            val width = inputFormat.getIntOrDefault(MediaFormat.KEY_WIDTH, 1280).coerceAtLeast(16) / 2 * 2
            val height = inputFormat.getIntOrDefault(MediaFormat.KEY_HEIGHT, 720).coerceAtLeast(16) / 2 * 2
            val rotation = inputFormat.getIntOrDefault(MediaFormat.KEY_ROTATION, 0)
            val fps = inputFormat.getIntOrDefault(MediaFormat.KEY_FRAME_RATE, 30).coerceIn(15, 60)
            val srcBitrate = inputFormat.getIntOrDefault(MediaFormat.KEY_BIT_RATE, 4_000_000)
                .coerceIn(1_200_000, 10_000_000)

            val outVideoFormat = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, srcBitrate)
                setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }

            encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC).apply {
                configure(outVideoFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            }
            val inputSurface = encoder.createInputSurface()
            blitter = EglVideoSurfaceBlitter(inputSurface)
            encoder.start()

            val inputMime = inputFormat.getString(MediaFormat.KEY_MIME) ?: error("Missing video MIME type")
            decoder = MediaCodec.createDecoderByType(inputMime).apply {
                configure(inputFormat, blitter.decoderOutputSurface, null, 0)
                start()
            }

            audioExtractor.setDataSource(context, sourceUri, null)
            val srcAudioIdx = findTrack(audioExtractor, "audio/")
            if (srcAudioIdx >= 0) {
                audioExtractor.selectTrack(srcAudioIdx)
                if (startUs > 0L) audioExtractor.seekTo(startUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
            }

            muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            if (rotation != 0) muxer.setOrientationHint(rotation)

            var muxVideoTrack = -1
            var muxAudioTrack = -1
            var muxerStarted = false
            val decInfo = MediaCodec.BufferInfo()
            val encInfo = MediaCodec.BufferInfo()
            var inputDone = false
            var decoderDone = false
            var encoderDone = false
            var firstFrameWritten = false
            var lastReported = 10

            val introFrameCount = if (coverIntroBitmap != null) {
                ((INTRO_HOLD_DURATION_US * fps) / 1_000_000L).toInt().coerceIn(2, 30)
            } else {
                0
            }
            val frameStepUs = (1_000_000L / fps.toLong()).coerceAtLeast(16_667L)
            val ptsOffsetUs = introFrameCount.toLong() * frameStepUs
            val totalOutSpanUs = (spanUs + ptsOffsetUs).coerceAtLeast(1_000L)

            fun drainEncoder(endOfStream: Boolean) {
                if (endOfStream) encoder.signalEndOfInputStream()
                while (true) {
                    val outIdx = encoder.dequeueOutputBuffer(encInfo, if (endOfStream) TIMEOUT_US else 0L)
                    when {
                        outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> if (!endOfStream) break
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            muxVideoTrack = muxer.addTrack(encoder.outputFormat)
                            if (srcAudioIdx >= 0) {
                                muxAudioTrack = muxer.addTrack(audioExtractor.getTrackFormat(srcAudioIdx))
                            }
                            muxer.start()
                            muxerStarted = true
                        }
                        outIdx >= 0 -> {
                            val data = encoder.getOutputBuffer(outIdx)
                            if (data != null && encInfo.size > 0 && muxerStarted &&
                                (encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0
                            ) {
                                data.position(encInfo.offset)
                                data.limit(encInfo.offset + encInfo.size)
                                muxer.writeSampleData(muxVideoTrack, data, encInfo)
                                val pct = (10 + ((encInfo.presentationTimeUs * 72L) / totalOutSpanUs)).toInt()
                                    .coerceIn(10, 82)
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
                        firstFrameWritten = true
                        blitter.drawBitmapFrame(orientedCover, i.toLong() * frameStepUs)
                        drainEncoder(endOfStream = false)
                    }
                } finally {
                    orientedCover.recycle()
                }
            }

            while (!encoderDone) {
                if (!inputDone) {
                    val inIdx = decoder.dequeueInputBuffer(TIMEOUT_US)
                    if (inIdx >= 0) {
                        val inBuf = decoder.getInputBuffer(inIdx)!!
                        val size = videoExtractor.readSampleData(inBuf, 0)
                        val pts = videoExtractor.sampleTime
                        if (size < 0 || pts > endUs + 200_000L) {
                            decoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            decoder.queueInputBuffer(inIdx, 0, size, pts, videoExtractor.sampleFlags)
                            videoExtractor.advance()
                        }
                    }
                }

                if (!decoderDone) {
                    val decIdx = decoder.dequeueOutputBuffer(decInfo, TIMEOUT_US)
                    if (decIdx >= 0) {
                        val eos = (decInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                        val pts = decInfo.presentationTimeUs
                        val inRange = decInfo.size > 0 && pts >= startUs && pts <= endUs
                        decoder.releaseOutputBuffer(decIdx, inRange)
                        if (inRange && blitter.awaitNewImage()) {
                            firstFrameWritten = true
                            blitter.drawAndSwap(ptsOffsetUs + (pts - startUs).coerceAtLeast(0L))
                        }
                        if (eos || pts > endUs) {
                            decoderDone = true
                            drainEncoder(endOfStream = true)
                        } else {
                            drainEncoder(endOfStream = false)
                        }
                    } else {
                        drainEncoder(endOfStream = false)
                    }
                } else {
                    drainEncoder(endOfStream = true)
                }
            }

            require(firstFrameWritten) { "No frames found inside selected time range" }
            if (muxerStarted && srcAudioIdx >= 0 && muxAudioTrack >= 0) {
                copyAudioInRange(audioExtractor, muxer, muxAudioTrack, startUs, endUs, ptsOffsetUs)
            }
            onProgress(90)
        } finally {
            runCatching { decoder?.stop() }
            runCatching { decoder?.release() }
            runCatching { encoder?.stop() }
            runCatching { encoder?.release() }
            runCatching { blitter?.close() }
            runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { videoExtractor.release() }
            runCatching { audioExtractor.release() }
        }
    }

    private fun copyAudioInRange(
        extractor: MediaExtractor,
        muxer: MediaMuxer,
        dstTrack: Int,
        startUs: Long,
        endUs: Long,
        ptsOffsetUs: Long = 0L
    ) {
        val buf = ByteBuffer.allocate(COPY_BUFFER_BYTES)
        val info = MediaCodec.BufferInfo()
        var firstPts = Long.MIN_VALUE
        while (true) {
            info.offset = 0
            val size = extractor.readSampleData(buf, 0)
            if (size < 0) break
            val pts = extractor.sampleTime
            if (pts > endUs) break
            if (pts >= startUs) {
                if (firstPts == Long.MIN_VALUE) firstPts = pts
                info.size = size
                info.presentationTimeUs = ptsOffsetUs + (pts - firstPts).coerceAtLeast(0L)
                info.flags = extractor.sampleFlags
                muxer.writeSampleData(dstTrack, buf, info)
            }
            extractor.advance()
        }
    }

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
            canvas.drawBitmap(
                source,
                -source.width / 2f,
                -source.height / 2f,
                Paint(Paint.FILTER_BITMAP_FLAG)
            )
        }
    }

    private fun findTrack(extractor: MediaExtractor, prefix: String): Int =
        (0 until extractor.trackCount).firstOrNull { i ->
            extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME)?.startsWith(prefix) == true
        } ?: -1

    private fun MediaFormat.getIntOrDefault(key: String, defaultVal: Int): Int =
        runCatching { if (containsKey(key)) getInteger(key) else defaultVal }.getOrDefault(defaultVal)
}
