package com.nexo.tool.core.mediaandroid

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import com.nexo.tool.core.model.AudioTrimPlan
import com.nexo.tool.core.nativeengine.NexoCoreEngine
import java.io.File

/**
 * Container muxing and streaming MP3 export helpers extracted from [RealMediaExporter].
 */
internal object RealMediaExportHelpers {

    fun exportAudioContainerViaMuxer(
        context: Context,
        sourceUri: Uri,
        plan: AudioTrimPlan,
        outFile: File,
        checkCancelled: () -> Unit,
        onProgress: (Int) -> Unit
    ): File {
        val startUs = plan.trimStartMs.coerceAtLeast(0L) * 1_000L
        val endUs = plan.trimEndMs.coerceAtLeast(plan.trimStartMs + 500L) * 1_000L
        val spanUs = (endUs - startUs).coerceAtLeast(1_000L)
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        var completedOk = false
        try {
            extractor.setDataSource(context, sourceUri, null)
            val audioTrackIdx = (0 until extractor.trackCount).firstOrNull { i ->
                extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: error("Source file does not contain an audio track")

            extractor.selectTrack(audioTrackIdx)
            muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val dstTrack = muxer.addTrack(extractor.getTrackFormat(audioTrackIdx))
            muxer.start()
            muxerStarted = true
            onProgress(15)

            extractor.seekTo(startUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
            val buffer = MediaIoHelpers.allocateCopyBuffer(extractor)
            val info = MediaCodec.BufferInfo()
            var basePts = Long.MIN_VALUE
            var lastReported = 15

            while (true) {
                checkCancelled()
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
                val pct = (15 + (((pts - startUs).coerceAtLeast(0L) * 76L) / spanUs)).toInt().coerceIn(15, 91)
                if (pct - lastReported >= 8) {
                    lastReported = pct
                    onProgress(pct)
                }
                extractor.advance()
            }
            MediaIoHelpers.safeStopMuxerOrThrow(muxer, muxerStarted)
            muxerStarted = false
            completedOk = true
            return outFile
        } finally {
            if (!completedOk && muxerStarted) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { extractor.release() }
        }
    }

    fun exportMp3WithId3Streaming(
        context: Context,
        coreEngine: NexoCoreEngine,
        sourceUri: Uri,
        plan: AudioTrimPlan,
        outFile: File,
        checkCancelled: () -> Unit,
        onProgress: (Int) -> Unit
    ): File {
        val resolver = context.contentResolver
        val (audioStartOffset, totalFileBytes) = MediaIoHelpers.findMp3DurationBytesAndSkip {
            resolver.openInputStream(sourceUri)
        }
        checkCancelled()
        onProgress(35)

        val audioBytesLen = (totalFileBytes - audioStartOffset).coerceAtLeast(1L)
        val totalMs = plan.totalDurationMs.coerceAtLeast(1L)
        val relStart = (audioBytesLen * plan.trimStartMs.coerceAtLeast(0L)) / totalMs
        val relEnd = ((audioBytesLen * plan.trimEndMs.coerceAtLeast(plan.trimStartMs)) / totalMs)
            .coerceIn(relStart, audioBytesLen)
        val bytesToCopy = (relEnd - relStart).coerceAtLeast(0L)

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
            val stream = resolver.openInputStream(sourceUri) ?: error("Unable to open source MP3 file")
            stream.use { input ->
                var lastPct = 40
                MediaIoHelpers.copyStreamRangeChunked(
                    input = input,
                    output = out,
                    bytesToSkip = audioStartOffset.toLong() + relStart,
                    bytesToCopy = bytesToCopy,
                    checkCancelled = checkCancelled
                ) { copied ->
                    if (bytesToCopy > 0L) {
                        val pct = (40 + ((copied * 50L) / bytesToCopy)).toInt().coerceIn(40, 90)
                        if (pct - lastPct >= 10) {
                            lastPct = pct
                            onProgress(pct)
                        }
                    }
                }
            }
        }
        return outFile
    }
}
