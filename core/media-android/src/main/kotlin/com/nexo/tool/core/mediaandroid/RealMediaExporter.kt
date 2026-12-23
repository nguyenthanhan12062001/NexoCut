package com.nexo.tool.core.mediaandroid

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.provider.DocumentsContract
import com.nexo.tool.core.model.AudioTrimPlan
import com.nexo.tool.core.model.ExportJob
import com.nexo.tool.core.model.VideoCoverEmbedMode
import com.nexo.tool.core.nativeengine.NexoCoreEngine
import java.io.File

data class ExportedMediaFile(
    val location: String,
    val displayName: String
)

/**
 * On-device lossless media trimming & muxing using Android MediaExtractor + MediaMuxer.
 * Saves atomically via .tmp files with orientation preservation, dynamic buffers, streaming MP3,
 * unique filenames, free-space validation, and cooperative cancellation.
 */
object RealMediaExporter {

    fun resolveOutputDirectory(context: Context, isAudio: Boolean): File =
        MediaIoHelpers.resolvePreferredOutputDirectory(context, isAudio)

    fun exportVideoSegment(
        context: Context,
        coreEngine: NexoCoreEngine,
        job: ExportJob,
        customOutputTreeUri: String? = null,
        checkCancelled: () -> Unit = {},
        onProgress: (Int) -> Unit
    ): Result<ExportedMediaFile> = MediaIoHelpers.runCancellableCatching {
        checkCancelled()
        val sourceUri = Uri.parse(requireNotNull(job.sourceUriString) { "Missing source video URI" })
        val estimatedBytes = estimateSourceSpanBytes(context, sourceUri, job.exportEndMs - job.exportStartMs)
        val exportTarget = AppStorageManager.prepareExportTarget(
            context = context,
            desiredName = job.fileName,
            isAudio = false,
            customOutputTreeUri = customOutputTreeUri,
            requiredBytesEstimate = estimatedBytes
        )
        val tempFile = exportTarget.tempFile

        val startUs = job.exportStartMs.coerceAtLeast(0L) * 1_000L
        val endUs = job.exportEndMs.coerceAtLeast(job.exportStartMs + 500L) * 1_000L
        val spanUs = (endUs - startUs).coerceAtLeast(1_000L)
        val customCoverUri = job.cover.uriString?.takeIf { job.cover.isCustomCover && job.cover.hasImage }
        val fallbackThumbUri = job.cover.uriString?.takeIf { job.cover.hasImage }
        val badgeSpec = job.episodeBadge?.takeIf { it.config.enabled }
        val useIntroFrame = shouldBurnIntroFrame(job.videoCoverEmbedMode, customCoverUri != null, badgeSpec)
        val preparedCoverBitmap = if (badgeSpec != null || useIntroFrame) {
            EpisodeBadgeRenderer.resolveCoverBitmap(context, sourceUri, startUs, customCoverUri, badgeSpec, fallbackThumbUri)
        } else null
        val introBitmap = if (useIntroFrame) preparedCoverBitmap else null

        try {
            val fadeOutUs = job.fadeOutToBlackMs.coerceAtLeast(0L) * 1_000L
            if (job.frameAccurate || introBitmap != null || fadeOutUs > 0L) {
                FrameAccurateVideoTrimmer.exportSegment(
                    context = context,
                    sourceUri = sourceUri,
                    startUs = startUs,
                    endUs = endUs,
                    outFile = tempFile,
                    coverIntroBitmap = introBitmap,
                    fadeOutDurationUs = fadeOutUs,
                    checkCancelled = checkCancelled,
                    onProgress = onProgress
                )
            } else {
                val losslessOutcome = exportLosslessVideoMuxer(
                    context = context,
                    sourceUri = sourceUri,
                    startUs = startUs,
                    endUs = endUs,
                    spanUs = spanUs,
                    outFile = tempFile,
                    checkCancelled = checkCancelled,
                    onProgress = onProgress
                )
                if (losslessOutcome.needsReencodeRepair) {
                    checkCancelled()
                    FrameAccurateVideoTrimmer.exportSegment(
                        context = context,
                        sourceUri = sourceUri,
                        startUs = startUs,
                        endUs = endUs,
                        outFile = tempFile,
                        coverIntroBitmap = null,
                        fadeOutDurationUs = 0L,
                        checkCancelled = checkCancelled,
                        onProgress = onProgress
                    )
                }
            }

            checkCancelled()
            if (preparedCoverBitmap != null) {
                onProgress(90)
                val jpegBytes = EpisodeBadgeRenderer.compressToJpeg(preparedCoverBitmap)
                Mp4CoverAtomEmbedder.injectCoverAtom(tempFile, "image/jpeg", jpegBytes, coreEngine)
                if (badgeSpec?.config?.saveSeparateJpg == true) {
                    EpisodeBadgeRenderer.saveLooseCoverJpg(context, job.fileName, jpegBytes, customOutputTreeUri, checkCancelled)
                }
            } else if (customCoverUri != null) {
                onProgress(90)
                Id3CoverEmbedder.loadCoverArt(context, customCoverUri)?.let { coverArt ->
                    Mp4CoverAtomEmbedder.injectCoverAtom(tempFile, coverArt.mimeType, coverArt.bytes, coreEngine)
                }
            }

            checkCancelled()
            if (exportTarget.useSafTree || exportTarget.usePublicMediaStore) onProgress(94)
            val result = AppStorageManager.finalizeExportTempFile(
                context = context,
                target = exportTarget,
                mimeType = "video/mp4",
                isAudio = false,
                checkCancelled = checkCancelled
            )
            onProgress(100)
            result
        } catch (t: Throwable) {
            tempFile.delete()
            throw t
        } finally {
            preparedCoverBitmap?.recycle()
        }
    }

    private data class LosslessMuxOutcome(
        val hadAudioTrack: Boolean,
        val writtenAudioSamples: Int,
        val hasNonMonotonicVideoPts: Boolean
    ) {
        val needsReencodeRepair: Boolean
            get() = (hadAudioTrack && writtenAudioSamples == 0) || hasNonMonotonicVideoPts
    }

    private fun exportLosslessVideoMuxer(
        context: Context,
        sourceUri: Uri,
        startUs: Long,
        endUs: Long,
        spanUs: Long,
        outFile: File,
        checkCancelled: () -> Unit,
        onProgress: (Int) -> Unit
    ): LosslessMuxOutcome {
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        var completedOk = false
        try {
            extractor.setDataSource(context, sourceUri, null)
            val trackIndexMap = mutableMapOf<Int, Int>()
            val videoDstTracks = mutableSetOf<Int>()
            val audioDstTracks = mutableSetOf<Int>()
            muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            var rotationHint = 0
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("video/")) {
                    if (format.containsKey(MediaFormat.KEY_ROTATION)) {
                        rotationHint = runCatching { format.getInteger(MediaFormat.KEY_ROTATION) }.getOrDefault(0)
                    }
                    extractor.selectTrack(i)
                    val dst = muxer.addTrack(format)
                    trackIndexMap[i] = dst
                    videoDstTracks.add(dst)
                } else if (mime.startsWith("audio/")) {
                    extractor.selectTrack(i)
                    val dst = muxer.addTrack(format)
                    trackIndexMap[i] = dst
                    audioDstTracks.add(dst)
                }
            }
            require(trackIndexMap.isNotEmpty()) { "No video or audio tracks found in source file" }
            if (rotationHint != 0) muxer.setOrientationHint(rotationHint)

            muxer.start()
            muxerStarted = true
            onProgress(12)

            extractor.seekTo(startUs.coerceAtLeast(0L), MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val buffer = MediaIoHelpers.allocateCopyBuffer(extractor)
            val bufferInfo = MediaCodec.BufferInfo()
            val sanitizer = LosslessMuxSanitizer(hasVideoTrack = videoDstTracks.isNotEmpty())
            var lastReported = 12

            val writeSample: (Int, java.nio.ByteBuffer, Int, Long, Int) -> Unit = { dst, data, sz, ptsUs, flags ->
                bufferInfo.offset = 0
                bufferInfo.size = sz
                bufferInfo.presentationTimeUs = ptsUs
                bufferInfo.flags = flags
                muxer.writeSampleData(dst, data, bufferInfo)
            }

            while (true) {
                checkCancelled()
                val sampleSize = extractor.readSampleData(buffer, 0)
                if (sampleSize < 0) break
                val sampleTimeUs = extractor.sampleTime
                if (sampleTimeUs > endUs) break

                val dstTrack = trackIndexMap[extractor.sampleTrackIndex]
                if (dstTrack != null) {
                    sanitizer.ingest(
                        dstTrack = dstTrack,
                        isVideo = dstTrack in videoDstTracks,
                        buffer = buffer,
                        offset = 0,
                        size = sampleSize,
                        rawPtsUs = sampleTimeUs,
                        rawExtractorFlags = extractor.sampleFlags,
                        emit = writeSample
                    )
                    val pct = (12 + (((sampleTimeUs - startUs).coerceAtLeast(0L) * 76L) / spanUs)).toInt()
                        .coerceIn(12, 88)
                    if (pct - lastReported >= 6) {
                        lastReported = pct
                        onProgress(pct)
                    }
                }
                extractor.advance()
            }
            sanitizer.finish(writeSample)
            if (videoDstTracks.isNotEmpty()) {
                require(sanitizer.writtenVideoSamples > 0) { "No decodable video keyframes found in selected range" }
            }
            MediaIoHelpers.safeStopMuxerOrThrow(muxer, muxerStarted)
            muxerStarted = false
            completedOk = true
            return LosslessMuxOutcome(
                hadAudioTrack = audioDstTracks.isNotEmpty(),
                writtenAudioSamples = sanitizer.writtenAudioSamples,
                hasNonMonotonicVideoPts = sanitizer.hasNonMonotonicVideoPts
            )
        } finally {
            if (!completedOk && muxerStarted) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { extractor.release() }
        }
    }

    fun exportAudioTrack(
        context: Context,
        coreEngine: NexoCoreEngine,
        job: ExportJob,
        plan: AudioTrimPlan,
        customOutputTreeUri: String? = null,
        checkCancelled: () -> Unit = {},
        onProgress: (Int) -> Unit
    ): Result<ExportedMediaFile> = MediaIoHelpers.runCancellableCatching {
        checkCancelled()
        val sourceUri = Uri.parse(requireNotNull(plan.sourceUriString ?: job.sourceUriString) {
            "Missing source audio URI"
        })
        val mime = context.contentResolver.getType(sourceUri).orEmpty().lowercase()
        val isMp3Source = mime.contains("mpeg") || plan.sourceFileName.lowercase().endsWith(".mp3")
        val usesDsp = plan.fadeInMs > 0L || plan.fadeOutMs > 0L || plan.normalizeAudio

        val outName = when {
            usesDsp -> job.fileName.substringBeforeLast('.') + ".m4a"
            isMp3Source -> job.fileName
            else -> job.fileName.substringBeforeLast('.') + ".m4a"
        }
        val outputMime = if (!usesDsp && isMp3Source) "audio/mpeg" else "audio/mp4"
        val exportTarget = AppStorageManager.prepareExportTarget(
            context = context,
            desiredName = outName,
            isAudio = true,
            customOutputTreeUri = customOutputTreeUri
        )
        val tempFile = exportTarget.tempFile

        try {
            when {
                usesDsp -> RealAudioDspExporter.exportProcessedAacM4a(
                    context = context,
                    coreEngine = coreEngine,
                    sourceUri = sourceUri,
                    plan = plan,
                    outFile = tempFile,
                    checkCancelled = checkCancelled,
                    onProgress = onProgress
                )
                isMp3Source -> RealMediaExportHelpers.exportMp3WithId3Streaming(
                    context = context,
                    coreEngine = coreEngine,
                    sourceUri = sourceUri,
                    plan = plan,
                    outFile = tempFile,
                    checkCancelled = checkCancelled,
                    onProgress = onProgress
                )
                else -> RealMediaExportHelpers.exportAudioContainerViaMuxer(
                    context = context,
                    sourceUri = sourceUri,
                    plan = plan,
                    outFile = tempFile,
                    checkCancelled = checkCancelled,
                    onProgress = onProgress
                )
            }

            checkCancelled()
            if (exportTarget.useSafTree || exportTarget.usePublicMediaStore) onProgress(94)
            val result = AppStorageManager.finalizeExportTempFile(
                context = context,
                target = exportTarget,
                mimeType = outputMime,
                isAudio = true,
                checkCancelled = checkCancelled
            )
            onProgress(100)
            result
        } catch (t: Throwable) {
            tempFile.delete()
            throw t
        }
    }

    internal fun copyFileToSafTree(
        context: Context,
        sourceFile: File,
        treeUri: Uri,
        mimeType: String,
        displayName: String,
        checkCancelled: () -> Unit = {}
    ): Uri {
        val resolver = context.contentResolver
        val treeDocId = DocumentsContract.getTreeDocumentId(treeUri)
        val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, treeDocId)
        val targetDocUri = DocumentsContract.createDocument(resolver, parentDocUri, mimeType, displayName)
            ?: error("Permission revoked or cannot create '$displayName' in selected output folder")
        val output = resolver.openOutputStream(targetDocUri)
            ?: error("Cannot open output stream for '$displayName'")
        try {
            output.use { out ->
                sourceFile.inputStream().use { input ->
                    MediaIoHelpers.copyStreamRangeChunked(input, out, 0L, -1L, checkCancelled = checkCancelled)
                }
            }
        } catch (t: Throwable) {
            runCatching { DocumentsContract.deleteDocument(resolver, targetDocUri) }
            throw t
        }
        return targetDocUri
    }


    private fun estimateSourceSpanBytes(context: Context, uri: Uri, spanMs: Long): Long {
        if (spanMs <= 0L) return 0L
        return runCatching {
            val len = context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
            if (len > 0L) (len / 4L).coerceAtLeast(1_048_576L) else 0L
        }.getOrDefault(0L)
    }

    fun shouldBurnIntroFrame(
        embedMode: VideoCoverEmbedMode,
        hasCustomCover: Boolean,
        badgeSpec: com.nexo.tool.core.model.EpisodeBadgeJobSpec?
    ): Boolean {
        val activeBadge = badgeSpec?.takeIf { it.config.enabled }
        return (activeBadge?.config?.burnIntoIntroFrame == true) ||
            (embedMode == VideoCoverEmbedMode.VIDEO_INTRO_FRAME && (hasCustomCover || activeBadge != null))
    }

    internal fun findId3v2EndOffset(bytes: ByteArray): Int =
        MediaIoHelpers.readId3v2SizeFromHeader(bytes).coerceAtMost(bytes.size)
}
