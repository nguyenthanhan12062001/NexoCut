package com.nexo.tool.core.mediaandroid

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import com.nexo.tool.core.model.ExportJob
import com.nexo.tool.core.model.MergeMediaKind
import com.nexo.tool.core.model.MergePlan
import java.io.BufferedInputStream
import java.io.File

/**
 * On-device stream concatenation for multiple Video or Audio files.
 * Streams MP3 files in fixed chunks (zero readBytes), uses dynamic buffers, .tmp atomic commits,
 * unique filenames, free-space validation, strict muxer stop, and cooperative cancellation.
 */
object RealMediaMerger {

    private const val DEFAULT_GAP_US = 33_333L

    fun mergeMedia(
        context: Context,
        job: ExportJob,
        plan: MergePlan,
        customOutputTreeUri: String? = null,
        checkCancelled: () -> Unit = {},
        onProgress: (Int) -> Unit
    ): Result<ExportedMediaFile> = MediaIoHelpers.runCancellableCatching {
        checkCancelled()
        require(plan.items.size >= 2) { "Select at least 2 files to merge" }
        val isAudio = plan.mediaKind == MergeMediaKind.AUDIO
        val directCustomDir = MediaIoHelpers.resolveDirectDirectoryFromTreeUri(customOutputTreeUri)
        val useSaf = directCustomDir == null && !customOutputTreeUri.isNullOrBlank()
        val targetDir = when {
            directCustomDir != null -> directCustomDir
            useSaf -> File(context.cacheDir, "saf_export").apply { mkdirs() }
            else -> RealMediaExporter.resolveOutputDirectory(context, isAudio = isAudio)
        }

        val stem = plan.outputBaseName
            .trim()
            .ifBlank { if (isAudio) "merged_audio" else "merged_video" }
            .replace(Regex("[^A-Za-z0-9._-]"), "_")

        val allMp3 = isAudio && plan.items.all { item ->
            val mime = item.mimeType.lowercase()
            mime.contains("mpeg") || item.displayName.lowercase().endsWith(".mp3")
        }

        val (outName, mimeType) = when {
            allMp3 -> "$stem.mp3" to "audio/mpeg"
            isAudio -> "$stem.m4a" to "audio/mp4"
            else -> "$stem.mp4" to "video/mp4"
        }
        val desiredFinal = if (useSaf) File(targetDir, outName)
        else MediaIoHelpers.resolveUniqueOutputFile(targetDir, outName)
        val tempFile = MediaIoHelpers.createTempWorkingFile(desiredFinal)

        try {
            when {
                allMp3 -> mergeMp3FilesStreaming(context, plan, tempFile, checkCancelled, onProgress)
                isAudio -> mergeWithMuxer(context, plan, includeVideo = false, tempFile, checkCancelled, onProgress)
                SmartMediaMergeTranscoder.requiresNormalization(context, plan) ->
                    SmartMediaMergeTranscoder.mergeNormalizedVideo(context, plan, tempFile, checkCancelled, onProgress)
                else -> mergeWithMuxer(context, plan, includeVideo = true, tempFile, checkCancelled, onProgress)
            }

            checkCancelled()
            val exported = if (useSaf) {
                onProgress(94)
                val treeUri = Uri.parse(customOutputTreeUri)
                val docUri = RealMediaExporter.copyFileToSafTree(
                    context, tempFile, treeUri, mimeType, desiredFinal.name, checkCancelled
                )
                tempFile.delete()
                ExportedMediaFile(location = docUri.toString(), displayName = desiredFinal.name)
            } else {
                val committed = MediaIoHelpers.commitTempFile(tempFile, desiredFinal)
                MediaIoHelpers.scanExportedMediaFile(context, committed, mimeType)
                ExportedMediaFile(location = committed.absolutePath, displayName = committed.name)
            }
            onProgress(100)
            exported
        } catch (t: Throwable) {
            tempFile.delete()
            throw t
        }
    }

    private fun mergeMp3FilesStreaming(
        context: Context,
        plan: MergePlan,
        outFile: File,
        checkCancelled: () -> Unit,
        onProgress: (Int) -> Unit
    ): File {
        if (outFile.exists()) outFile.delete()
        val total = plan.items.size
        outFile.outputStream().use { out ->
            plan.items.forEachIndexed { idx, item ->
                checkCancelled()
                val uri = Uri.parse(item.uriString)
                val rawStream = context.contentResolver.openInputStream(uri)
                    ?: error("Cannot read '${item.displayName}'")
                rawStream.use { raw ->
                    BufferedInputStream(raw).use { buffered ->
                        MediaIoHelpers.skipId3v2Header(buffered)
                        MediaIoHelpers.copyStreamRangeChunked(
                            input = buffered,
                            output = out,
                            bytesToSkip = 0L,
                            bytesToCopy = -1L,
                            checkCancelled = checkCancelled
                        )
                    }
                }
                onProgress((((idx + 1) * 88) / total).coerceIn(5, 90))
            }
        }
        return outFile
    }

    private fun mergeWithMuxer(
        context: Context,
        plan: MergePlan,
        includeVideo: Boolean,
        outFile: File,
        checkCancelled: () -> Unit,
        onProgress: (Int) -> Unit
    ): File {
        if (outFile.exists()) outFile.delete()
        val info = MediaCodec.BufferInfo()
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        var completedOk = false
        var muxVideoTrack = -1
        var muxAudioTrack = -1
        var expectedVideoMime: String? = null
        var expectedAudioMime: String? = null
        var timelineOffsetUs = 0L

        try {
            val totalItems = plan.items.size
            plan.items.forEachIndexed { itemIdx, item ->
                checkCancelled()
                val uri = Uri.parse(item.uriString)
                val extractor = MediaExtractor()
                try {
                    extractor.setDataSource(context, uri, null)
                    val srcVideoIdx = if (includeVideo) findTrack(extractor, "video/") else -1
                    val srcAudioIdx = findTrack(extractor, "audio/")

                    if (includeVideo && srcVideoIdx < 0) error("'${item.displayName}' has no video track")
                    if (!includeVideo && srcAudioIdx < 0) error("'${item.displayName}' has no audio track")

                    if (muxer == null) {
                        val createdMuxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                        muxer = createdMuxer
                        if (srcVideoIdx >= 0) {
                            val vFmt = extractor.getTrackFormat(srcVideoIdx)
                            expectedVideoMime = vFmt.getString(MediaFormat.KEY_MIME)
                            if (vFmt.containsKey(MediaFormat.KEY_ROTATION)) {
                                createdMuxer.setOrientationHint(vFmt.getInteger(MediaFormat.KEY_ROTATION))
                            }
                            muxVideoTrack = createdMuxer.addTrack(vFmt)
                        }
                        if (srcAudioIdx >= 0) {
                            val aFmt = extractor.getTrackFormat(srcAudioIdx)
                            expectedAudioMime = aFmt.getString(MediaFormat.KEY_MIME)
                            muxAudioTrack = createdMuxer.addTrack(aFmt)
                        }
                        require(muxVideoTrack >= 0 || muxAudioTrack >= 0) { "No supported tracks found" }
                        createdMuxer.start()
                        muxerStarted = true
                    } else {
                        if (muxVideoTrack >= 0 && srcVideoIdx >= 0) {
                            val vMime = extractor.getTrackFormat(srcVideoIdx).getString(MediaFormat.KEY_MIME)
                            require(vMime == expectedVideoMime) {
                                "Video codec mismatch in '${item.displayName}' ($vMime vs $expectedVideoMime)."
                            }
                        }
                        if (muxAudioTrack >= 0 && srcAudioIdx >= 0) {
                            val aMime = extractor.getTrackFormat(srcAudioIdx).getString(MediaFormat.KEY_MIME)
                            require(aMime == expectedAudioMime) {
                                "Audio codec mismatch in '${item.displayName}' ($aMime vs $expectedAudioMime)."
                            }
                        }
                    }

                    if (srcVideoIdx >= 0 && muxVideoTrack >= 0) extractor.selectTrack(srcVideoIdx)
                    if (srcAudioIdx >= 0 && muxAudioTrack >= 0) extractor.selectTrack(srcAudioIdx)

                    val buffer = MediaIoHelpers.allocateCopyBuffer(extractor)
                    var firstPtsUs = Long.MIN_VALUE
                    var maxRelPtsUs = 0L

                    while (true) {
                        checkCancelled()
                        info.offset = 0
                        val sampleSize = extractor.readSampleData(buffer, 0)
                        if (sampleSize < 0) break
                        val dstTrack = when (extractor.sampleTrackIndex) {
                            srcVideoIdx -> muxVideoTrack
                            srcAudioIdx -> muxAudioTrack
                            else -> -1
                        }
                        if (dstTrack >= 0) {
                            val pts = extractor.sampleTime.coerceAtLeast(0L)
                            if (firstPtsUs == Long.MIN_VALUE) firstPtsUs = pts
                            val relPts = (pts - firstPtsUs).coerceAtLeast(0L)
                            if (relPts > maxRelPtsUs) maxRelPtsUs = relPts
                            info.size = sampleSize
                            info.presentationTimeUs = timelineOffsetUs + relPts
                            info.flags = extractor.sampleFlags
                            muxer.writeSampleData(dstTrack, buffer, info)
                        }
                        extractor.advance()
                    }
                    timelineOffsetUs += maxRelPtsUs + DEFAULT_GAP_US
                    onProgress((10 + (((itemIdx + 1) * 78) / totalItems)).coerceIn(10, 88))
                } finally {
                    runCatching { extractor.release() }
                }
            }
            MediaIoHelpers.safeStopMuxerOrThrow(muxer, muxerStarted)
            muxerStarted = false
            completedOk = true
            return outFile
        } finally {
            if (!completedOk && muxerStarted) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
        }
    }

    private fun findTrack(extractor: MediaExtractor, mimePrefix: String): Int =
        (0 until extractor.trackCount).firstOrNull { idx ->
            extractor.getTrackFormat(idx).getString(MediaFormat.KEY_MIME)?.startsWith(mimePrefix) == true
        } ?: -1
}
