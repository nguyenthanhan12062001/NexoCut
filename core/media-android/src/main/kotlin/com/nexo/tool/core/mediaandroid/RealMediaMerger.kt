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
import java.io.File
import java.nio.ByteBuffer

/**
 * On-device lossless stream concatenation for multiple Video or Audio files.
 * Uses Android MediaExtractor + MediaMuxer for MP4/M4A containers and direct frame concatenation
 * (stripping ID3v2 headers) when all audio inputs are MP3.
 */
object RealMediaMerger {

    private const val COPY_BUFFER_BYTES = 1024 * 1024 // 1 MB
    private const val DEFAULT_GAP_US = 33_333L

    fun mergeMedia(
        context: Context,
        job: ExportJob,
        plan: MergePlan,
        customOutputTreeUri: String? = null,
        onProgress: (Int) -> Unit
    ): Result<ExportedMediaFile> = runCatching {
        require(plan.items.size >= 2) { "Select at least 2 files to merge" }
        val isAudio = plan.mediaKind == MergeMediaKind.AUDIO
        val useSaf = !customOutputTreeUri.isNullOrBlank()
        val targetDir = if (useSaf) File(context.cacheDir, "saf_export").apply { mkdirs() }
        else RealMediaExporter.resolveOutputDirectory(context, isAudio = isAudio)

        val stem = plan.outputBaseName
            .trim()
            .ifBlank { if (isAudio) "merged_audio" else "merged_video" }
            .replace(Regex("[^A-Za-z0-9._-]"), "_")

        val allMp3 = isAudio && plan.items.all { item ->
            val mime = item.mimeType.lowercase()
            mime.contains("mpeg") || item.displayName.lowercase().endsWith(".mp3")
        }

        val (workingFile, mimeType) = if (allMp3) {
            val outFile = File(targetDir, "$stem.mp3")
            mergeMp3Files(context, plan, outFile, onProgress) to "audio/mpeg"
        } else if (isAudio) {
            val outFile = File(targetDir, "$stem.m4a")
            mergeWithMuxer(context, plan, includeVideo = false, outFile = outFile, onProgress = onProgress) to "audio/mp4"
        } else {
            val outFile = File(targetDir, "$stem.mp4")
            if (SmartMediaMergeTranscoder.requiresNormalization(context, plan)) {
                SmartMediaMergeTranscoder.mergeNormalizedVideo(context, plan, outFile, onProgress) to "video/mp4"
            } else {
                mergeWithMuxer(context, plan, includeVideo = true, outFile = outFile, onProgress = onProgress) to "video/mp4"
            }
        }

        val exported = if (useSaf) {
            onProgress(94)
            val treeUri = Uri.parse(customOutputTreeUri)
            val docUri = RealMediaExporter.copyFileToSafTree(context, workingFile, treeUri, mimeType, workingFile.name)
            workingFile.delete()
            ExportedMediaFile(location = docUri.toString(), displayName = workingFile.name)
        } else {
            ExportedMediaFile(location = workingFile.absolutePath, displayName = workingFile.name)
        }
        onProgress(100)
        exported
    }

    private fun mergeMp3Files(
        context: Context,
        plan: MergePlan,
        outFile: File,
        onProgress: (Int) -> Unit
    ): File {
        if (outFile.exists()) outFile.delete()
        val total = plan.items.size
        outFile.outputStream().use { out ->
            plan.items.forEachIndexed { idx, item ->
                val uri = Uri.parse(item.uriString)
                val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    ?: error("Cannot read '${item.displayName}'")
                val offset = RealMediaExporter.findId3v2EndOffset(bytes)
                val length = (bytes.size - offset).coerceAtLeast(0)
                if (length > 0) out.write(bytes, offset, length)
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
        onProgress: (Int) -> Unit
    ): File {
        if (outFile.exists()) outFile.delete()
        val buffer = ByteBuffer.allocate(COPY_BUFFER_BYTES)
        val info = MediaCodec.BufferInfo()

        var muxer: MediaMuxer? = null
        var muxVideoTrack = -1
        var muxAudioTrack = -1
        var expectedVideoMime: String? = null
        var expectedAudioMime: String? = null
        var timelineOffsetUs = 0L

        try {
            val totalItems = plan.items.size
            plan.items.forEachIndexed { itemIdx, item ->
                val uri = Uri.parse(item.uriString)
                val extractor = MediaExtractor()
                try {
                    extractor.setDataSource(context, uri, null)
                    val srcVideoIdx = if (includeVideo) findTrack(extractor, "video/") else -1
                    val srcAudioIdx = findTrack(extractor, "audio/")

                    if (includeVideo && srcVideoIdx < 0) {
                        error("'${item.displayName}' has no video track")
                    }
                    if (!includeVideo && srcAudioIdx < 0) {
                        error("'${item.displayName}' has no audio track")
                    }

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
                    } else {
                        if (muxVideoTrack >= 0 && srcVideoIdx >= 0) {
                            val vMime = extractor.getTrackFormat(srcVideoIdx).getString(MediaFormat.KEY_MIME)
                            require(vMime == expectedVideoMime) {
                                "Video codec mismatch in '${item.displayName}' ($vMime vs $expectedVideoMime). Use clips with matching codec/resolution."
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

                    var firstPtsUs = Long.MIN_VALUE
                    var maxRelPtsUs = 0L

                    while (true) {
                        info.offset = 0
                        val sampleSize = extractor.readSampleData(buffer, 0)
                        if (sampleSize < 0) break
                        val srcTrack = extractor.sampleTrackIndex
                        val dstTrack = when (srcTrack) {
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
            return outFile
        } finally {
            runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
        }
    }

    private fun findTrack(extractor: MediaExtractor, mimePrefix: String): Int =
        (0 until extractor.trackCount).firstOrNull { idx ->
            extractor.getTrackFormat(idx).getString(MediaFormat.KEY_MIME)?.startsWith(mimePrefix) == true
        } ?: -1
}
