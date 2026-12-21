package com.nexo.tool.core.mediaandroid

import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import com.nexo.tool.core.model.MergeMediaItem
import com.nexo.tool.core.model.MergePlan
import java.io.File
import java.nio.ByteBuffer

/**
 * Normalizing merge pipeline when source video clips differ in codec, resolution, or rotation.
 * Adds background codec priority, cooperative cancellation, stall watchdogs, and strict muxer stop.
 */
internal object SmartMediaMergeTranscoder {

    private const val TIMEOUT_US = 10_000L
    private const val TARGET_BITRATE_BPS = 3_500_000
    private const val AUDIO_BITRATE = 128_000

    private data class ClipSpec(
        val width: Int,
        val height: Int,
        val rotation: Int,
        val videoMime: String?,
        val audioMime: String?,
        val hasVideo: Boolean,
        val hasAudio: Boolean
    )

    fun requiresNormalization(context: Context, plan: MergePlan): Boolean {
        val specs = plan.items.map { inspectClipSpec(context, Uri.parse(it.uriString)) }
        if (specs.isEmpty()) return false
        val first = specs.first()
        return specs.any { spec ->
            spec.videoMime != first.videoMime ||
                spec.width != first.width ||
                spec.height != first.height ||
                spec.rotation != first.rotation ||
                spec.audioMime != first.audioMime ||
                spec.hasAudio != first.hasAudio
        }
    }

    fun mergeNormalizedVideo(
        context: Context,
        plan: MergePlan,
        outFile: File,
        checkCancelled: () -> Unit = {},
        onProgress: (Int) -> Unit
    ): File {
        if (outFile.exists()) outFile.delete()
        val firstSpec = inspectClipSpec(context, Uri.parse(plan.items.first().uriString))
        val targetW = normalizeDim(firstSpec.width, 1280)
        val targetH = normalizeDim(firstSpec.height, 720)
        val includeAudio = plan.items.any { inspectClipSpec(context, Uri.parse(it.uriString)).hasAudio }
        val targetBitrate = MediaIoHelpers.computeDynamicVideoBitrate(targetW, targetH, 30, TARGET_BITRATE_BPS)

        val outVideoFmt = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, targetW, targetH).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, targetBitrate)
            setInteger(MediaFormat.KEY_FRAME_RATE, 30)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
            MediaIoHelpers.applyBackgroundCodecPriority(this)
        }
        val outAudioFmt = MediaFormat.createAudioFormat(
            MediaFormat.MIMETYPE_AUDIO_AAC,
            MergeAudioTrackHelper.TARGET_SAMPLE_RATE,
            MergeAudioTrackHelper.TARGET_CHANNELS
        ).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, AUDIO_BITRATE)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 64 * 1024)
            MediaIoHelpers.applyBackgroundCodecPriority(this)
        }

        var vEncoder: MediaCodec? = null
        var aEncoder: MediaCodec? = null
        var blitter: EglVideoSurfaceBlitter? = null
        var muxer: MediaMuxer? = null
        var muxStarted = false
        var completedOk = false

        try {
            vEncoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC).apply {
                configure(outVideoFmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            }
            blitter = EglVideoSurfaceBlitter(vEncoder.createInputSurface())
            vEncoder.start()

            if (includeAudio) {
                aEncoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).apply {
                    configure(outAudioFmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                    start()
                }
            }

            muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            if (firstSpec.rotation != 0) muxer.setOrientationHint(firstSpec.rotation)
            var muxVideoTrack = -1
            var muxAudioTrack = -1
            val watchdog = MediaIoHelpers.CodecProgressWatchdog()

            fun tryStartMuxer() {
                if (!muxStarted && muxVideoTrack >= 0 && (!includeAudio || muxAudioTrack >= 0)) {
                    muxer.start()
                    muxStarted = true
                }
            }

            val pendingVideoSamples = mutableListOf<Pair<ByteArray, MediaCodec.BufferInfo>>()
            val pendingAudioSamples = mutableListOf<Pair<ByteArray, MediaCodec.BufferInfo>>()

            fun flushPendingIfStarted() {
                if (!muxStarted) return
                pendingVideoSamples.forEach { (bytes, info) ->
                    muxer.writeSampleData(muxVideoTrack, ByteBuffer.wrap(bytes), info)
                }
                pendingVideoSamples.clear()
                pendingAudioSamples.forEach { (bytes, info) ->
                    muxer.writeSampleData(muxAudioTrack, ByteBuffer.wrap(bytes), info)
                }
                pendingAudioSamples.clear()
            }

            fun drainVideoEncoder(endOfStream: Boolean): Boolean {
                if (endOfStream) vEncoder.signalEndOfInputStream()
                val info = MediaCodec.BufferInfo()
                while (true) {
                    checkCancelled()
                    val idx = vEncoder.dequeueOutputBuffer(info, if (endOfStream) TIMEOUT_US else 0L)
                    when {
                        idx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                            watchdog.checkStalled("merge video encoder")
                            if (!endOfStream) return false
                        }
                        idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            watchdog.markProgress()
                            muxVideoTrack = muxer.addTrack(vEncoder.outputFormat)
                            tryStartMuxer()
                            flushPendingIfStarted()
                        }
                        idx >= 0 -> {
                            watchdog.markProgress()
                            val buf = vEncoder.getOutputBuffer(idx)
                            if (buf != null && info.size > 0 && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                                val bytes = ByteArray(info.size)
                                buf.position(info.offset)
                                buf.get(bytes)
                                val copyInfo = cloneInfo(info, bytes.size)
                                if (muxStarted) muxer.writeSampleData(muxVideoTrack, ByteBuffer.wrap(bytes), copyInfo)
                                else pendingVideoSamples.add(bytes to copyInfo)
                            }
                            vEncoder.releaseOutputBuffer(idx, false)
                            if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) return true
                        }
                    }
                }
            }

            fun drainAudioEncoder(endOfStream: Boolean): Boolean {
                val enc = aEncoder ?: return true
                val info = MediaCodec.BufferInfo()
                while (true) {
                    checkCancelled()
                    val idx = enc.dequeueOutputBuffer(info, if (endOfStream) TIMEOUT_US else 0L)
                    when {
                        idx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                            watchdog.checkStalled("merge audio encoder")
                            if (!endOfStream) return false
                        }
                        idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            watchdog.markProgress()
                            muxAudioTrack = muxer.addTrack(enc.outputFormat)
                            tryStartMuxer()
                            flushPendingIfStarted()
                        }
                        idx >= 0 -> {
                            watchdog.markProgress()
                            val buf = enc.getOutputBuffer(idx)
                            if (buf != null && info.size > 0 && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                                val bytes = ByteArray(info.size)
                                buf.position(info.offset)
                                buf.get(bytes)
                                val copyInfo = cloneInfo(info, bytes.size)
                                if (muxStarted) muxer.writeSampleData(muxAudioTrack, ByteBuffer.wrap(bytes), copyInfo)
                                else pendingAudioSamples.add(bytes to copyInfo)
                            }
                            enc.releaseOutputBuffer(idx, false)
                            if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) return true
                        }
                    }
                }
            }

            var timelineOffsetUs = 0L
            var audioSampleFramesFed = 0L
            val totalClips = plan.items.size

            plan.items.forEachIndexed { idx, item ->
                checkCancelled()
                val clipDurationUs = transcodeSingleClipVideo(
                    context = context,
                    item = item,
                    targetW = targetW,
                    targetH = targetH,
                    targetRotation = firstSpec.rotation,
                    timelineOffsetUs = timelineOffsetUs,
                    blitter = blitter,
                    watchdog = watchdog,
                    checkCancelled = checkCancelled,
                    drainVideo = { drainVideoEncoder(false) }
                )
                if (aEncoder != null) {
                    audioSampleFramesFed = MergeAudioTrackHelper.transcodeClipAudio(
                        context = context,
                        item = item,
                        clipDurationUs = clipDurationUs,
                        encoder = aEncoder,
                        totalFramesFedBefore = audioSampleFramesFed,
                        checkCancelled = checkCancelled,
                        drainAudio = { drainAudioEncoder(false) }
                    )
                }
                timelineOffsetUs += clipDurationUs + 33_333L
                onProgress((10 + (((idx + 1) * 76) / totalClips)).coerceIn(10, 86))
            }

            if (aEncoder != null) {
                val inIdx = aEncoder.dequeueInputBuffer(TIMEOUT_US)
                if (inIdx >= 0) {
                    val eosPts = (audioSampleFramesFed * 1_000_000L) / MergeAudioTrackHelper.TARGET_SAMPLE_RATE
                    aEncoder.queueInputBuffer(inIdx, 0, 0, eosPts, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                }
                while (!drainAudioEncoder(endOfStream = true)) {
                    checkCancelled()
                }
            }
            while (!drainVideoEncoder(endOfStream = true)) {
                checkCancelled()
            }
            flushPendingIfStarted()
            MediaIoHelpers.safeStopMuxerOrThrow(muxer, muxStarted)
            muxStarted = false
            completedOk = true
            onProgress(92)
            return outFile
        } finally {
            runCatching { vEncoder?.stop() }
            runCatching { vEncoder?.release() }
            runCatching { aEncoder?.stop() }
            runCatching { aEncoder?.release() }
            runCatching { blitter?.close() }
            if (!completedOk && muxStarted) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
        }
    }

    private fun transcodeSingleClipVideo(
        context: Context,
        item: MergeMediaItem,
        targetW: Int,
        targetH: Int,
        targetRotation: Int,
        timelineOffsetUs: Long,
        blitter: EglVideoSurfaceBlitter,
        watchdog: MediaIoHelpers.CodecProgressWatchdog,
        checkCancelled: () -> Unit,
        drainVideo: () -> Unit
    ): Long {
        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        try {
            extractor.setDataSource(context, Uri.parse(item.uriString), null)
            val vIdx = findTrack(extractor, "video/")
            require(vIdx >= 0) { "'${item.displayName}' has no video track" }
            val fmt = extractor.getTrackFormat(vIdx)
            MediaIoHelpers.applyBackgroundCodecPriority(fmt)
            extractor.selectTrack(vIdx)

            val srcW = fmt.getIntOrDefault(MediaFormat.KEY_WIDTH, targetW)
            val srcH = fmt.getIntOrDefault(MediaFormat.KEY_HEIGHT, targetH)
            val rot = fmt.getIntOrDefault(MediaFormat.KEY_ROTATION, 0)
            blitter.setAspectFitTransform(srcW, srcH, rot - targetRotation, targetW, targetH)

            val mime = fmt.getString(MediaFormat.KEY_MIME) ?: error("Missing video MIME type")
            decoder = MediaCodec.createDecoderByType(mime).apply {
                configure(fmt, blitter.decoderOutputSurface, null, 0)
                start()
            }

            val decInfo = MediaCodec.BufferInfo()
            var inDone = false
            var outDone = false
            var firstPts = Long.MIN_VALUE
            var maxRelPts = 0L

            while (!outDone) {
                checkCancelled()
                if (!inDone) {
                    val inIdx = decoder.dequeueInputBuffer(TIMEOUT_US)
                    if (inIdx >= 0) {
                        watchdog.markProgress()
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
                if (outIdx >= 0) {
                    watchdog.markProgress()
                    val eos = (decInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                    val doRender = decInfo.size > 0
                    decoder.releaseOutputBuffer(outIdx, doRender)
                    if (doRender && blitter.awaitNewImage()) {
                        if (firstPts == Long.MIN_VALUE) firstPts = decInfo.presentationTimeUs
                        val relPts = (decInfo.presentationTimeUs - firstPts).coerceAtLeast(0L)
                        if (relPts > maxRelPts) maxRelPts = relPts
                        blitter.drawAndSwap(timelineOffsetUs + relPts)
                    }
                    drainVideo()
                    if (eos) outDone = true
                } else {
                    watchdog.checkStalled("merge video decoder")
                    drainVideo()
                }
            }
            return maxRelPts.coerceAtLeast(item.durationMs * 1_000L)
        } finally {
            runCatching { decoder?.stop() }
            runCatching { decoder?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun inspectClipSpec(context: Context, uri: Uri): ClipSpec {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(context, uri, null)
            val vIdx = findTrack(extractor, "video/")
            val aIdx = findTrack(extractor, "audio/")
            val vFmt = if (vIdx >= 0) extractor.getTrackFormat(vIdx) else null
            val aFmt = if (aIdx >= 0) extractor.getTrackFormat(aIdx) else null
            ClipSpec(
                width = vFmt?.getIntOrDefault(MediaFormat.KEY_WIDTH, 1280) ?: 0,
                height = vFmt?.getIntOrDefault(MediaFormat.KEY_HEIGHT, 720) ?: 0,
                rotation = vFmt?.getIntOrDefault(MediaFormat.KEY_ROTATION, 0) ?: 0,
                videoMime = vFmt?.getString(MediaFormat.KEY_MIME),
                audioMime = aFmt?.getString(MediaFormat.KEY_MIME),
                hasVideo = vIdx >= 0,
                hasAudio = aIdx >= 0
            )
        } finally {
            runCatching { extractor.release() }
        }
    }

    private fun cloneInfo(info: MediaCodec.BufferInfo, size: Int) = MediaCodec.BufferInfo().apply {
        set(0, size, info.presentationTimeUs, info.flags)
    }

    private fun normalizeDim(raw: Int, fallback: Int): Int {
        val valid = if (raw >= 16) raw else fallback
        return (valid.coerceAtMost(1920) / 2 * 2).coerceAtLeast(16)
    }

    private fun findTrack(extractor: MediaExtractor, prefix: String): Int =
        (0 until extractor.trackCount).firstOrNull { i ->
            extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME)?.startsWith(prefix) == true
        } ?: -1

    private fun MediaFormat.getIntOrDefault(key: String, defaultVal: Int): Int =
        runCatching { if (containsKey(key)) getInteger(key) else defaultVal }.getOrDefault(defaultVal)
}
