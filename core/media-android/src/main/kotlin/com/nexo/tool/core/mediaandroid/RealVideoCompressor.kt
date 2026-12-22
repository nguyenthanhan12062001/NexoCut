package com.nexo.tool.core.mediaandroid

import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import com.nexo.tool.core.model.ExportJob
import com.nexo.tool.core.model.VideoCompressPlan
import java.io.File

/**
 * Hardware-accelerated on-device H.264/AVC or optional HEVC/H.265 video compressor using
 * MediaExtractor + MediaCodec (Decoder -> EGL14 SurfaceTexture -> Encoder) + MediaMuxer,
 * with atomic .tmp commits, dynamic buffers, stall watchdogs, background priority, and cancellation.
 */
object RealVideoCompressor {

    private const val TIMEOUT_US = 10_000L

    fun isHevcEncoderAvailable(): Boolean = runCatching {
        val list = MediaCodecList(MediaCodecList.REGULAR_CODECS)
        list.codecInfos.any { info ->
            info.isEncoder && info.supportedTypes.any { it.equals(MediaFormat.MIMETYPE_VIDEO_HEVC, ignoreCase = true) }
        }
    }.getOrDefault(false)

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
        checkCancelled: () -> Unit = {},
        onProgress: (Int) -> Unit
    ): Result<ExportedMediaFile> = MediaIoHelpers.runCancellableCatching {
        checkCancelled()
        val sourceUri = Uri.parse(plan.sourceUriString)
        val directCustomDir = MediaIoHelpers.resolveDirectDirectoryFromTreeUri(customOutputTreeUri)
        val useSaf = directCustomDir == null && !customOutputTreeUri.isNullOrBlank()
        val targetDir = when {
            directCustomDir != null -> directCustomDir
            useSaf -> File(context.cacheDir, "saf_export").apply { mkdirs() }
            else -> RealMediaExporter.resolveOutputDirectory(context, isAudio = false)
        }

        val stem = plan.outputBaseName.trim().ifBlank { "compressed_video" }
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
        val desiredFinal = if (useSaf) File(targetDir, "$stem.mp4")
        else MediaIoHelpers.resolveUniqueOutputFile(targetDir, "$stem.mp4")
        val tempFile = MediaIoHelpers.createTempWorkingFile(desiredFinal)

        try {
            transcodeVideoAndCopyAudio(context, sourceUri, plan, tempFile, checkCancelled, onProgress)
            checkCancelled()
            val exported = if (useSaf) {
                onProgress(95)
                val treeUri = Uri.parse(customOutputTreeUri)
                val docUri = RealMediaExporter.copyFileToSafTree(
                    context, tempFile, treeUri, "video/mp4", desiredFinal.name, checkCancelled
                )
                tempFile.delete()
                ExportedMediaFile(location = docUri.toString(), displayName = desiredFinal.name)
            } else {
                val committed = MediaIoHelpers.commitTempFile(tempFile, desiredFinal)
                MediaIoHelpers.scanExportedMediaFile(context, committed, "video/mp4")
                ExportedMediaFile(location = committed.absolutePath, displayName = committed.name)
            }
            onProgress(100)
            exported
        } catch (t: Throwable) {
            tempFile.delete()
            throw t
        }
    }

    private fun transcodeVideoAndCopyAudio(
        context: Context,
        sourceUri: Uri,
        plan: VideoCompressPlan,
        outFile: File,
        checkCancelled: () -> Unit,
        onProgress: (Int) -> Unit
    ) {
        val videoExtractor = MediaExtractor()
        val audioExtractor = if (plan.keepAudio) MediaExtractor() else null
        var decoder: MediaCodec? = null
        var encoder: MediaCodec? = null
        var blitter: EglVideoSurfaceBlitter? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        var completedOk = false

        try {
            videoExtractor.setDataSource(context, sourceUri, null)
            val srcVideoTrack = findTrack(videoExtractor, "video/")
            require(srcVideoTrack >= 0) { "No video track found in source file" }
            val inputFormat = videoExtractor.getTrackFormat(srcVideoTrack)
            MediaIoHelpers.applyBackgroundCodecPriority(inputFormat)
            videoExtractor.selectTrack(srcVideoTrack)

            val srcW = if (inputFormat.containsKey(MediaFormat.KEY_WIDTH)) inputFormat.getInteger(MediaFormat.KEY_WIDTH)
            else plan.srcWidth.coerceAtLeast(16)
            val srcH = if (inputFormat.containsKey(MediaFormat.KEY_HEIGHT)) inputFormat.getInteger(MediaFormat.KEY_HEIGHT)
            else plan.srcHeight.coerceAtLeast(16)
            val rotation = if (inputFormat.containsKey(MediaFormat.KEY_ROTATION)) inputFormat.getInteger(MediaFormat.KEY_ROTATION) else 0
            val durationUs = if (inputFormat.containsKey(MediaFormat.KEY_DURATION)) {
                inputFormat.getLong(MediaFormat.KEY_DURATION).coerceAtLeast(1_000L)
            } else plan.durationMs.coerceAtLeast(1L) * 1_000L
            val sourceFps = if (inputFormat.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                runCatching { inputFormat.getInteger(MediaFormat.KEY_FRAME_RATE) }.getOrDefault(30)
            } else 30
            val targetFps = if (plan.targetFps > 0) plan.targetFps.coerceIn(15, 60) else sourceFps.coerceIn(15, 60)
            val minFrameStepUs = if (plan.targetFps > 0) (900_000L / targetFps) else 0L

            val (targetW, targetH) = computeTargetDimensions(srcW, srcH, plan.maxLongSidePx)
            val useHevc = plan.useHevc && isHevcEncoderAvailable()
            val outputMime = if (useHevc) MediaFormat.MIMETYPE_VIDEO_HEVC else MediaFormat.MIMETYPE_VIDEO_AVC
            val targetBitrate = plan.targetBitrateBps.coerceIn(300_000, 30_000_000)

            val outVideoFormat = MediaFormat.createVideoFormat(outputMime, targetW, targetH).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, targetBitrate)
                setInteger(MediaFormat.KEY_FRAME_RATE, targetFps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
                MediaIoHelpers.applyBackgroundCodecPriority(this)
            }

            encoder = MediaCodec.createEncoderByType(outputMime).apply {
                configure(outVideoFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            }
            blitter = EglVideoSurfaceBlitter(encoder.createInputSurface())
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
            val decInfo = MediaCodec.BufferInfo()
            val encInfo = MediaCodec.BufferInfo()
            var inputDone = false
            var decoderDone = false
            var encoderDone = false
            var lastReported = 5
            val watchdog = MediaIoHelpers.CodecProgressWatchdog()

            fun drainEncoder(endOfStream: Boolean) {
                if (endOfStream) encoder.signalEndOfInputStream()
                while (true) {
                    checkCancelled()
                    val outIdx = encoder.dequeueOutputBuffer(encInfo, if (endOfStream) TIMEOUT_US else 0L)
                    when {
                        outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                            watchdog.checkStalled("compress encoder")
                            if (!endOfStream) break
                        }
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            watchdog.markProgress()
                            muxVideoTrack = muxer.addTrack(encoder.outputFormat)
                            if (audioExtractor != null && srcAudioTrack >= 0) {
                                muxAudioTrack = muxer.addTrack(audioExtractor.getTrackFormat(srcAudioTrack))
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
                checkCancelled()
                if (!inputDone) {
                    val inIdx = decoder.dequeueInputBuffer(TIMEOUT_US)
                    if (inIdx >= 0) {
                        watchdog.markProgress()
                        val sampleSize = videoExtractor.readSampleData(decoder.getInputBuffer(inIdx)!!, 0)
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
                        watchdog.markProgress()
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
                        watchdog.checkStalled("compress decoder")
                        drainEncoder(endOfStream = false)
                    }
                } else {
                    drainEncoder(endOfStream = true)
                }
            }

            if (muxerStarted && audioExtractor != null && srcAudioTrack >= 0 && muxAudioTrack >= 0) {
                copyAudioSamples(audioExtractor, muxer, muxAudioTrack, durationUs, checkCancelled)
            }
            MediaIoHelpers.safeStopMuxerOrThrow(muxer, muxerStarted)
            muxerStarted = false
            completedOk = true
            onProgress(92)
        } finally {
            runCatching { decoder?.stop() }
            runCatching { decoder?.release() }
            runCatching { encoder?.stop() }
            runCatching { encoder?.release() }
            runCatching { blitter?.close() }
            if (!completedOk && muxerStarted) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { videoExtractor.release() }
            runCatching { audioExtractor?.release() }
        }
    }

    private fun copyAudioSamples(
        extractor: MediaExtractor,
        muxer: MediaMuxer,
        dstTrack: Int,
        maxDurationUs: Long,
        checkCancelled: () -> Unit
    ) {
        val buf = MediaIoHelpers.allocateCopyBuffer(extractor)
        val info = MediaCodec.BufferInfo()
        var firstPts = Long.MIN_VALUE
        while (true) {
            checkCancelled()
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
