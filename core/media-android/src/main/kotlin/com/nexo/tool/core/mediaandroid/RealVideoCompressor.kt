package com.nexo.tool.core.mediaandroid

import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import com.nexo.tool.core.model.ExportJob
import com.nexo.tool.core.model.VideoCompressPlan
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.min

/**
 * Hardware-accelerated on-device H.264/AVC video compressor using MediaExtractor + MediaCodec
 * (Decoder -> EGL14 SurfaceTexture -> Encoder) + MediaMuxer, preserving audio losslessly.
 */
object RealVideoCompressor {

    private const val TIMEOUT_US = 10_000L
    private const val COPY_BUFFER_BYTES = 1024 * 1024

    fun computeTargetDimensions(srcWidth: Int, srcHeight: Int, maxLongSide: Int): Pair<Int, Int> {
        val w = srcWidth.coerceAtLeast(16)
        val h = srcHeight.coerceAtLeast(16)
        val longSide = maxOf(w, h)
        val scale = if (maxLongSide in 1 until longSide) maxLongSide.toFloat() / longSide else 1f
        val targetW = ((w * scale).toInt() / 2 * 2).coerceAtLeast(16)
        val targetH = ((h * scale).toInt() / 2 * 2).coerceAtLeast(16)
        return targetW to targetH
    }

    fun compressVideo(
        context: Context,
        job: ExportJob,
        plan: VideoCompressPlan,
        customOutputTreeUri: String? = null,
        onProgress: (Int) -> Unit
    ): Result<ExportedMediaFile> = runCatching {
        val sourceUri = Uri.parse(plan.sourceUriString)
        val useSaf = !customOutputTreeUri.isNullOrBlank()
        val targetDir = if (useSaf) File(context.cacheDir, "saf_export").apply { mkdirs() }
        else RealMediaExporter.resolveOutputDirectory(context, isAudio = false)

        val stem = plan.outputBaseName.trim().ifBlank { "compressed_video" }
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
        val workingFile = File(targetDir, "$stem.mp4")
        if (workingFile.exists()) workingFile.delete()

        transcodeVideoAndCopyAudio(context, sourceUri, plan, workingFile, onProgress)

        val exported = if (useSaf) {
            onProgress(95)
            val treeUri = Uri.parse(customOutputTreeUri)
            val docUri = RealMediaExporter.copyFileToSafTree(
                context, workingFile, treeUri, "video/mp4", workingFile.name
            )
            workingFile.delete()
            ExportedMediaFile(location = docUri.toString(), displayName = workingFile.name)
        } else {
            ExportedMediaFile(location = workingFile.absolutePath, displayName = workingFile.name)
        }
        onProgress(100)
        exported
    }

    private fun transcodeVideoAndCopyAudio(
        context: Context,
        sourceUri: Uri,
        plan: VideoCompressPlan,
        outFile: File,
        onProgress: (Int) -> Unit
    ) {
        val videoExtractor = MediaExtractor()
        val audioExtractor = if (plan.keepAudio) MediaExtractor() else null
        var decoder: MediaCodec? = null
        var encoder: MediaCodec? = null
        var blitter: EglVideoSurfaceBlitter? = null
        var muxer: MediaMuxer? = null

        try {
            videoExtractor.setDataSource(context, sourceUri, null)
            val srcVideoTrack = findTrack(videoExtractor, "video/")
            require(srcVideoTrack >= 0) { "No video track found in source file" }
            val inputFormat = videoExtractor.getTrackFormat(srcVideoTrack)
            videoExtractor.selectTrack(srcVideoTrack)

            val srcW = if (inputFormat.containsKey(MediaFormat.KEY_WIDTH)) {
                inputFormat.getInteger(MediaFormat.KEY_WIDTH)
            } else plan.srcWidth.coerceAtLeast(16)
            val srcH = if (inputFormat.containsKey(MediaFormat.KEY_HEIGHT)) {
                inputFormat.getInteger(MediaFormat.KEY_HEIGHT)
            } else plan.srcHeight.coerceAtLeast(16)
            val rotation = if (inputFormat.containsKey(MediaFormat.KEY_ROTATION)) {
                inputFormat.getInteger(MediaFormat.KEY_ROTATION)
            } else 0
            val durationUs = if (inputFormat.containsKey(MediaFormat.KEY_DURATION)) {
                inputFormat.getLong(MediaFormat.KEY_DURATION).coerceAtLeast(1_000L)
            } else plan.durationMs.coerceAtLeast(1L) * 1_000L
            val sourceFps = if (inputFormat.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                runCatching { inputFormat.getInteger(MediaFormat.KEY_FRAME_RATE) }.getOrDefault(30)
            } else 30
            val targetFps = if (plan.targetFps > 0) plan.targetFps.coerceIn(15, 60) else sourceFps.coerceIn(15, 60)
            val minFrameStepUs = if (plan.targetFps > 0) (900_000L / targetFps) else 0L

            val (targetW, targetH) = computeTargetDimensions(srcW, srcH, plan.maxLongSidePx)
            val outVideoFormat = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, targetW, targetH).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, plan.targetBitrateBps.coerceIn(300_000, 12_000_000))
                setInteger(MediaFormat.KEY_FRAME_RATE, targetFps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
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

            muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            if (rotation != 0) muxer.setOrientationHint(rotation)

            var srcAudioTrack = -1
            if (audioExtractor != null) {
                audioExtractor.setDataSource(context, sourceUri, null)
                srcAudioTrack = findTrack(audioExtractor, "audio/")
                if (srcAudioTrack >= 0) audioExtractor.selectTrack(srcAudioTrack)
            }

            var muxVideoTrack = -1
            var muxAudioTrack = -1
            var muxerStarted = false
            val decInfo = MediaCodec.BufferInfo()
            val encInfo = MediaCodec.BufferInfo()
            var inputDone = false
            var decoderDone = false
            var encoderDone = false
            var lastReported = 5

            fun drainEncoder(endOfStream: Boolean) {
                if (endOfStream) encoder.signalEndOfInputStream()
                while (true) {
                    val outIdx = encoder.dequeueOutputBuffer(encInfo, if (endOfStream) TIMEOUT_US else 0L)
                    when {
                        outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> if (!endOfStream) break
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            muxVideoTrack = muxer.addTrack(encoder.outputFormat)
                            if (audioExtractor != null && srcAudioTrack >= 0) {
                                muxAudioTrack = muxer.addTrack(audioExtractor.getTrackFormat(srcAudioTrack))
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
                                val pct = (5 + ((encInfo.presentationTimeUs * 80L) / durationUs)).toInt()
                                    .coerceIn(5, 85)
                                if (pct - lastReported >= 4) {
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

            var lastEncodedPtsUs = Long.MIN_VALUE

            while (!encoderDone) {
                if (!inputDone) {
                    val inIdx = decoder.dequeueInputBuffer(TIMEOUT_US)
                    if (inIdx >= 0) {
                        val inBuf = decoder.getInputBuffer(inIdx)!!
                        val sampleSize = videoExtractor.readSampleData(inBuf, 0)
                        if (sampleSize < 0) {
                            decoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            decoder.queueInputBuffer(
                                inIdx, 0, sampleSize, videoExtractor.sampleTime, videoExtractor.sampleFlags
                            )
                            videoExtractor.advance()
                        }
                    }
                }

                if (!decoderDone) {
                    val decIdx = decoder.dequeueOutputBuffer(decInfo, TIMEOUT_US)
                    if (decIdx >= 0) {
                        val eos = (decInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                        val ptsUs = decInfo.presentationTimeUs
                        val keepFrame = minFrameStepUs <= 0L || lastEncodedPtsUs == Long.MIN_VALUE || (ptsUs - lastEncodedPtsUs) >= minFrameStepUs
                        val doRender = decInfo.size > 0 && keepFrame
                        decoder.releaseOutputBuffer(decIdx, doRender)
                        if (doRender && blitter.awaitNewImage()) {
                            lastEncodedPtsUs = ptsUs
                            blitter.drawAndSwap(ptsUs)
                        }
                        if (eos) {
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

            if (muxerStarted && audioExtractor != null && srcAudioTrack >= 0 && muxAudioTrack >= 0) {
                copyAudioSamples(audioExtractor, muxer, muxAudioTrack, durationUs)
            }
            onProgress(92)
        } finally {
            runCatching { decoder?.stop() }
            runCatching { decoder?.release() }
            runCatching { encoder?.stop() }
            runCatching { encoder?.release() }
            runCatching { blitter?.close() }
            runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { videoExtractor.release() }
            runCatching { audioExtractor?.release() }
        }
    }

    private fun copyAudioSamples(
        extractor: MediaExtractor,
        muxer: MediaMuxer,
        dstTrack: Int,
        maxDurationUs: Long
    ) {
        val buf = ByteBuffer.allocate(COPY_BUFFER_BYTES)
        val info = MediaCodec.BufferInfo()
        var firstPts = Long.MIN_VALUE
        while (true) {
            info.offset = 0
            val size = extractor.readSampleData(buf, 0)
            if (size < 0) break
            val pts = extractor.sampleTime
            if (pts > maxDurationUs + 500_000L) break
            if (firstPts == Long.MIN_VALUE) firstPts = pts
            info.size = size
            info.presentationTimeUs = (pts - firstPts).coerceAtLeast(0L)
            info.flags = extractor.sampleFlags
            muxer.writeSampleData(dstTrack, buf, info)
            extractor.advance()
        }
    }

    private fun findTrack(extractor: MediaExtractor, prefix: String): Int =
        (0 until extractor.trackCount).firstOrNull { i ->
            extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME)?.startsWith(prefix) == true
        } ?: -1
}
