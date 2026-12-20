package com.nexo.tool.core.mediaandroid

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import com.nexo.tool.core.model.AudioTrimPlan
import com.nexo.tool.core.model.ExportJob
import com.nexo.tool.core.nativeengine.NexoCoreEngine
import java.io.File
import java.nio.ByteBuffer

data class ExportedMediaFile(
    val location: String,
    val displayName: String
)

/**
 * On-device lossless media trimming & muxing using Android MediaExtractor + MediaMuxer.
 * Saves to either a user-selected SAF folder (zero broad permissions) or app-specific storage.
 */
object RealMediaExporter {

    private const val COPY_BUFFER_BYTES = 1024 * 1024 // 1 MB

    fun resolveOutputDirectory(context: Context, isAudio: Boolean): File {
        val type = if (isAudio) Environment.DIRECTORY_MUSIC else Environment.DIRECTORY_MOVIES
        val base = context.getExternalFilesDir(type) ?: File(context.filesDir, if (isAudio) "Music" else "Movies")
        return File(base, "NexoCut").apply { mkdirs() }
    }

    fun exportVideoSegment(
        context: Context,
        job: ExportJob,
        customOutputTreeUri: String? = null,
        onProgress: (Int) -> Unit
    ): Result<ExportedMediaFile> = runCatching {
        val sourceUri = Uri.parse(requireNotNull(job.sourceUriString) { "Missing source video URI" })
        val useSaf = !customOutputTreeUri.isNullOrBlank()
        val targetDir = if (useSaf) File(context.cacheDir, "saf_export").apply { mkdirs() }
        else resolveOutputDirectory(context, isAudio = false)
        val workingFile = File(targetDir, job.fileName)
        if (workingFile.exists()) workingFile.delete()

        val startUs = job.exportStartMs.coerceAtLeast(0L) * 1_000L
        val endUs = job.exportEndMs.coerceAtLeast(job.exportStartMs + 500L) * 1_000L
        val spanUs = (endUs - startUs).coerceAtLeast(1_000L)

        if (job.frameAccurate) {
            FrameAccurateVideoTrimmer.exportSegment(
                context = context,
                sourceUri = sourceUri,
                startUs = startUs,
                endUs = endUs,
                outFile = workingFile,
                onProgress = onProgress
            )
        } else {
            val extractor = MediaExtractor()
            var muxer: MediaMuxer? = null
            try {
                extractor.setDataSource(context, sourceUri, null)
                val trackIndexMap = mutableMapOf<Int, Int>()
                muxer = MediaMuxer(workingFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

                for (i in 0 until extractor.trackCount) {
                    val format = extractor.getTrackFormat(i)
                    val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                    if (mime.startsWith("video/") || mime.startsWith("audio/")) {
                        extractor.selectTrack(i)
                        trackIndexMap[i] = muxer.addTrack(format)
                    }
                }
                require(trackIndexMap.isNotEmpty()) { "No video or audio tracks found in source file" }

                muxer.start()
                onProgress(12)

                extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                val buffer = ByteBuffer.allocate(COPY_BUFFER_BYTES)
                val bufferInfo = MediaCodec.BufferInfo()
                var lastReported = 12
                var firstPtsOffsetUs = Long.MIN_VALUE

                while (true) {
                    bufferInfo.offset = 0
                    val sampleSize = extractor.readSampleData(buffer, 0)
                    if (sampleSize < 0) break
                    val sampleTimeUs = extractor.sampleTime
                    if (sampleTimeUs > endUs) break

                    val dstTrack = trackIndexMap[extractor.sampleTrackIndex]
                    if (dstTrack != null) {
                        if (firstPtsOffsetUs == Long.MIN_VALUE) firstPtsOffsetUs = sampleTimeUs
                        bufferInfo.size = sampleSize
                        bufferInfo.presentationTimeUs = (sampleTimeUs - firstPtsOffsetUs).coerceAtLeast(0L)
                        bufferInfo.flags = extractor.sampleFlags
                        muxer.writeSampleData(dstTrack, buffer, bufferInfo)

                        val pct = (12 + (((sampleTimeUs - startUs).coerceAtLeast(0L) * 76L) / spanUs)).toInt()
                            .coerceIn(12, 88)
                        if (pct - lastReported >= 6) {
                            lastReported = pct
                            onProgress(pct)
                        }
                    }
                    extractor.advance()
                }
            } finally {
                runCatching { muxer?.stop() }
                runCatching { muxer?.release() }
                runCatching { extractor.release() }
            }
        }

        val exportedCoverFile = job.pairedCoverName?.let { coverName ->
            val coverFile = File(targetDir, coverName)
            savePairedCover(context, sourceUri, job.cover.uriString, startUs, coverFile)
            coverFile.takeIf { it.exists() }
        }

        val result = if (useSaf) {
            onProgress(92)
            val treeUri = Uri.parse(customOutputTreeUri)
            val mediaUri = copyFileToSafTree(context, workingFile, treeUri, "video/mp4", job.fileName)
            if (exportedCoverFile != null) {
                runCatching { copyFileToSafTree(context, exportedCoverFile, treeUri, "image/jpeg", exportedCoverFile.name) }
                exportedCoverFile.delete()
            }
            workingFile.delete()
            ExportedMediaFile(location = mediaUri.toString(), displayName = job.fileName)
        } else {
            ExportedMediaFile(location = workingFile.absolutePath, displayName = workingFile.name)
        }
        onProgress(100)
        result
    }

    fun exportAudioTrack(
        context: Context,
        coreEngine: NexoCoreEngine,
        job: ExportJob,
        plan: AudioTrimPlan,
        customOutputTreeUri: String? = null,
        onProgress: (Int) -> Unit
    ): Result<ExportedMediaFile> = runCatching {
        val sourceUri = Uri.parse(requireNotNull(plan.sourceUriString ?: job.sourceUriString) {
            "Missing source audio URI"
        })
        val useSaf = !customOutputTreeUri.isNullOrBlank()
        val targetDir = if (useSaf) File(context.cacheDir, "saf_export").apply { mkdirs() }
        else resolveOutputDirectory(context, isAudio = true)
        val mime = context.contentResolver.getType(sourceUri).orEmpty().lowercase()
        val isMp3Source = mime.contains("mpeg") || plan.sourceFileName.lowercase().endsWith(".mp3")
        val usesDsp = plan.fadeInMs > 0L || plan.fadeOutMs > 0L || plan.normalizeAudio

        val (workingFile, outputMime) = when {
            usesDsp -> {
                val outName = job.fileName.substringBeforeLast('.') + ".m4a"
                RealAudioDspExporter.exportProcessedAacM4a(
                    context = context,
                    coreEngine = coreEngine,
                    sourceUri = sourceUri,
                    plan = plan,
                    outFile = File(targetDir, outName),
                    onProgress = onProgress
                ) to "audio/mp4"
            }
            isMp3Source -> {
                exportMp3WithId3(context, coreEngine, sourceUri, plan, File(targetDir, job.fileName), onProgress) to "audio/mpeg"
            }
            else -> {
                val outName = job.fileName.substringBeforeLast('.') + ".m4a"
                exportAudioContainerViaMuxer(context, sourceUri, plan, File(targetDir, outName), onProgress) to "audio/mp4"
            }
        }

        val result = if (useSaf) {
            onProgress(94)
            val treeUri = Uri.parse(customOutputTreeUri)
            val docUri = copyFileToSafTree(context, workingFile, treeUri, outputMime, workingFile.name)
            workingFile.delete()
            ExportedMediaFile(location = docUri.toString(), displayName = workingFile.name)
        } else {
            ExportedMediaFile(location = workingFile.absolutePath, displayName = workingFile.name)
        }
        onProgress(100)
        result
    }

    internal fun copyFileToSafTree(
        context: Context,
        sourceFile: File,
        treeUri: Uri,
        mimeType: String,
        displayName: String
    ): Uri {
        val resolver = context.contentResolver
        val treeDocId = DocumentsContract.getTreeDocumentId(treeUri)
        val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, treeDocId)
        val targetDocUri = DocumentsContract.createDocument(resolver, parentDocUri, mimeType, displayName)
            ?: error("Permission revoked or cannot create '$displayName' in selected output folder")
        val output = resolver.openOutputStream(targetDocUri)
            ?: error("Cannot open output stream for '$displayName'")
        output.use { out ->
            sourceFile.inputStream().use { input -> input.copyTo(out) }
        }
        return targetDocUri
    }

    private fun exportAudioContainerViaMuxer(
        context: Context,
        sourceUri: Uri,
        plan: AudioTrimPlan,
        outFile: File,
        onProgress: (Int) -> Unit
    ): File {
        if (outFile.exists()) outFile.delete()
        val startUs = plan.trimStartMs.coerceAtLeast(0L) * 1_000L
        val endUs = plan.trimEndMs.coerceAtLeast(plan.trimStartMs + 500L) * 1_000L
        val spanUs = (endUs - startUs).coerceAtLeast(1_000L)

        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        try {
            extractor.setDataSource(context, sourceUri, null)
            val audioTrackIdx = (0 until extractor.trackCount).firstOrNull { i ->
                extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: error("Source file does not contain an audio track")

            val format = extractor.getTrackFormat(audioTrackIdx)
            extractor.selectTrack(audioTrackIdx)
            muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val dstTrack = muxer.addTrack(format)
            muxer.start()
            onProgress(15)

            extractor.seekTo(startUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
            val buffer = ByteBuffer.allocate(COPY_BUFFER_BYTES)
            val info = MediaCodec.BufferInfo()
            var basePts = Long.MIN_VALUE
            var lastReported = 15

            while (true) {
                info.offset = 0
                val sampleSize = extractor.readSampleData(buffer, 0)
                if (sampleSize < 0) break
                val pts = extractor.sampleTime
                if (pts > endUs) break
                if (basePts == Long.MIN_VALUE) basePts = pts
                info.size = sampleSize
                info.presentationTimeUs = (pts - basePts).coerceAtLeast(0L)
                info.flags = extractor.sampleFlags
                muxer.writeSampleData(dstTrack, buffer, info)

                val pct = (15 + (((pts - startUs).coerceAtLeast(0L) * 76L) / spanUs)).toInt()
                    .coerceIn(15, 91)
                if (pct - lastReported >= 8) {
                    lastReported = pct
                    onProgress(pct)
                }
                extractor.advance()
            }
            return outFile
        } finally {
            runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun exportMp3WithId3(
        context: Context,
        coreEngine: NexoCoreEngine,
        sourceUri: Uri,
        plan: AudioTrimPlan,
        outFile: File,
        onProgress: (Int) -> Unit
    ): File {
        if (outFile.exists()) outFile.delete()
        val raw = context.contentResolver.openInputStream(sourceUri)?.use { it.readBytes() }
            ?: error("Unable to open source MP3 file")
        onProgress(35)

        val audioStartOffset = findId3v2EndOffset(raw)
        val audioBytesLen = (raw.size - audioStartOffset).coerceAtLeast(1)
        val totalMs = plan.totalDurationMs.coerceAtLeast(1L)
        val sliceStart = audioStartOffset + ((audioBytesLen.toLong() * plan.trimStartMs.coerceAtLeast(0L)) / totalMs).toInt()
        val sliceEnd = (audioStartOffset + ((audioBytesLen.toLong() * plan.trimEndMs.coerceAtLeast(plan.trimStartMs)) / totalMs).toInt())
            .coerceIn(sliceStart, raw.size)

        onProgress(65)
        val coverArt = Id3CoverEmbedder.loadCoverArt(context, plan.id3.cover.uriString)
        val id3Tag = coreEngine.buildId3v23Tag(
            title = plan.id3.title,
            artist = plan.id3.artist,
            album = plan.id3.album,
            coverMimeType = coverArt?.mimeType ?: "image/jpeg",
            coverBytes = coverArt?.bytes ?: ByteArray(0)
        ).getOrDefault(ByteArray(0))

        outFile.outputStream().use { out ->
            if (id3Tag.isNotEmpty()) out.write(id3Tag)
            out.write(raw, sliceStart, (sliceEnd - sliceStart).coerceAtLeast(0))
        }
        return outFile
    }

    internal fun findId3v2EndOffset(bytes: ByteArray): Int {
        if (bytes.size >= 10 &&
            bytes[0] == 'I'.code.toByte() &&
            bytes[1] == 'D'.code.toByte() &&
            bytes[2] == '3'.code.toByte()
        ) {
            val size = ((bytes[6].toInt() and 0x7F) shl 21) or
                ((bytes[7].toInt() and 0x7F) shl 14) or
                ((bytes[8].toInt() and 0x7F) shl 7) or
                (bytes[9].toInt() and 0x7F)
            return (10 + size).coerceAtMost(bytes.size)
        }
        return 0
    }

    private fun savePairedCover(
        context: Context,
        sourceVideoUri: Uri,
        customCoverUriString: String?,
        frameTimeUs: Long,
        targetCoverFile: File
    ) {
        if (customCoverUriString != null) {
            val copied = runCatching {
                context.contentResolver.openInputStream(Uri.parse(customCoverUriString))?.use { input ->
                    targetCoverFile.outputStream().use { output -> input.copyTo(output) }
                }
                true
            }.getOrDefault(false)
            if (copied) return
        }
        RealMediaInspector.extractVideoFrameToCache(
            context,
            sourceVideoUri.toString(),
            frameTimeUs,
            targetCoverFile.name
        )?.let { cachedUri ->
            runCatching {
                File(requireNotNull(Uri.parse(cachedUri).path)).copyTo(targetCoverFile, overwrite = true)
            }
        }
    }
}
