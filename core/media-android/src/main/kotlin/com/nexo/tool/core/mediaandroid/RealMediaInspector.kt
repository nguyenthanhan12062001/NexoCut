package com.nexo.tool.core.mediaandroid

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import com.nexo.tool.core.model.MediaSourceInfo
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.abs

/**
 * Real Android media inspection helpers (zero broad storage permissions).
 * Uses ContentResolver, MediaMetadataRetriever, and MediaExtractor/MediaCodec.
 */
object RealMediaInspector {

    fun inspectMedia(context: Context, uriString: String): Result<MediaSourceInfo> = runCatching {
        val uri = Uri.parse(uriString)
        var displayName = uri.lastPathSegment?.substringAfterLast('/') ?: "media_file"
        var sizeBytes = 0L

        context.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
            null,
            null,
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (nameIdx >= 0 && !cursor.isNull(nameIdx)) {
                    displayName = cursor.getString(nameIdx)
                }
                val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                    sizeBytes = cursor.getLong(sizeIdx)
                }
            }
        }

        val mimeType = context.contentResolver.getType(uri).orEmpty()
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()?.coerceAtLeast(1_000L) ?: 10_000L
            val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                ?.toIntOrNull() ?: 0
            val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                ?.toIntOrNull() ?: 0
            val bitrateBps = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)
                ?.toIntOrNull() ?: 0
            val hasVideo = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) == "yes"
            val title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
            val artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
            val album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)

            MediaSourceInfo(
                uriString = uriString,
                displayName = displayName,
                durationMs = durationMs,
                sizeBytes = sizeBytes,
                width = width,
                height = height,
                bitrateBps = bitrateBps,
                mimeType = mimeType,
                title = title?.takeIf { it.isNotBlank() },
                artist = artist?.takeIf { it.isNotBlank() },
                album = album?.takeIf { it.isNotBlank() },
                isAudioOnly = !hasVideo || mimeType.startsWith("audio/")
            )
        } finally {
            runCatching { retriever.release() }
        }
    }

    fun extractEmbeddedCoverToCache(context: Context, uriString: String, cacheKey: String): String? =
        runCatching {
            val uri = Uri.parse(uriString)
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, uri)
                val bytes = retriever.embeddedPicture ?: return@runCatching null
                val dir = File(context.cacheDir, "nexocut_covers").apply { mkdirs() }
                val outFile = File(dir, "art_${cacheKey.hashCode().toUInt()}.jpg")
                outFile.writeBytes(bytes)
                Uri.fromFile(outFile).toString()
            } finally {
                runCatching { retriever.release() }
            }
        }.getOrNull()

    data class FrameRequest(
        val key: Int,
        val timeUs: Long,
        val fileName: String
    )

    fun extractVideoFrameToCache(
        context: Context,
        uriString: String,
        timeUs: Long,
        fileName: String
    ): String? = runCatching {
        val retriever = openRetriever(context, uriString)
        try {
            decodeScaledFrameToCache(context, retriever, timeUs, fileName)
        } finally {
            runCatching { retriever.release() }
        }
    }.getOrNull()

    fun extractVideoFramesBatch(
        context: Context,
        uriString: String,
        requests: List<FrameRequest>,
        checkCancelled: () -> Unit = {},
        onFrameReady: (Int, String) -> Unit
    ) {
        if (requests.isEmpty()) return
        val retriever = runCatching { openRetriever(context, uriString) }.getOrNull() ?: return
        try {
            for (req in requests) {
                checkCancelled()
                val uri = runCatching {
                    decodeScaledFrameToCache(context, retriever, req.timeUs, req.fileName)
                }.getOrNull()
                if (uri != null) {
                    onFrameReady(req.key, uri)
                }
            }
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun openRetriever(context: Context, uriString: String): MediaMetadataRetriever {
        val uri = Uri.parse(uriString)
        return MediaMetadataRetriever().apply {
            when {
                uri.scheme == "file" && !uri.path.isNullOrBlank() -> setDataSource(uri.path)
                uri.scheme == null && uriString.startsWith("/") -> setDataSource(uriString)
                else -> setDataSource(context, uri)
            }
        }
    }

    private fun decodeScaledFrameToCache(
        context: Context,
        retriever: MediaMetadataRetriever,
        timeUs: Long,
        fileName: String
    ): String? {
        val rawBitmap = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            retriever.getScaledFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 480, 480)
                ?: retriever.getScaledFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_NEXT_SYNC, 480, 480)
                ?: retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: retriever.getFrameAtTime(-1L)
        } else {
            retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_NEXT_SYNC)
                ?: retriever.getFrameAtTime(-1L)
        } ?: return null

        val maxSide = maxOf(rawBitmap.width, rawBitmap.height)
        val thumb = if (maxSide > 480) {
            val ratio = 480f / maxSide.toFloat()
            android.graphics.Bitmap.createScaledBitmap(
                rawBitmap,
                (rawBitmap.width * ratio).toInt().coerceAtLeast(1),
                (rawBitmap.height * ratio).toInt().coerceAtLeast(1),
                true
            )
        } else {
            rawBitmap
        }
        val dir = File(context.cacheDir, "nexocut_thumbs").apply { mkdirs() }
        val outFile = File(dir, fileName)
        outFile.outputStream().use { out ->
            thumb.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, out)
        }
        if (thumb !== rawBitmap) thumb.recycle()
        rawBitmap.recycle()
        return Uri.fromFile(outFile).toString()
    }

    fun cachePickedCoverImage(
        context: Context,
        uriString: String,
        cacheKey: String
    ): String? = runCatching {
        val uri = Uri.parse(uriString)
        val rawBytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?.takeIf { it.isNotEmpty() } ?: return@runCatching null
        val dir = File(context.cacheDir, "nexocut_covers").apply { mkdirs() }
        val safeKey = cacheKey.replace(Regex("[^A-Za-z0-9_-]"), "_")
        val outFile = File(dir, "picked_${safeKey}_${uriString.hashCode().toUInt()}.jpg")

        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, bounds)
        val sample = computeInSampleSize(bounds.outWidth, bounds.outHeight, 1280)
        val decodeOpts = android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }
        val decoded = android.graphics.BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, decodeOpts)
        if (decoded != null) {
            val maxSide = maxOf(decoded.width, decoded.height)
            val scaled = if (maxSide > 1280) {
                val ratio = 1280f / maxSide.toFloat()
                android.graphics.Bitmap.createScaledBitmap(
                    decoded,
                    (decoded.width * ratio).toInt().coerceAtLeast(1),
                    (decoded.height * ratio).toInt().coerceAtLeast(1),
                    true
                )
            } else {
                decoded
            }
            outFile.outputStream().use { out ->
                scaled.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, out)
            }
            if (scaled !== decoded) scaled.recycle()
            decoded.recycle()
        } else {
            outFile.writeBytes(rawBytes)
        }
        Uri.fromFile(outFile).toString()
    }.getOrNull()

    private fun computeInSampleSize(width: Int, height: Int, maxTargetPx: Int): Int {
        var inSampleSize = 1
        var longest = maxOf(width, height)
        while (longest / 2 >= maxTargetPx && inSampleSize < 32) {
            inSampleSize *= 2
            longest /= 2
        }
        return inSampleSize
    }

    /**
     * Decodes a real audio track into normalized amplitude buckets for the waveform canvas.
     * Samples up to [maxDecodeSeconds] so very long files stay snappy and memory-light.
     */
    fun extractWaveformPeaks(
        context: Context,
        uriString: String,
        buckets: Int = 58,
        maxDecodeSeconds: Int = 90
    ): Result<List<Float>> = runCatching {
        val uri = Uri.parse(uriString)
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(context, uri, null)
            val audioTrackIndex = (0 until extractor.trackCount).firstOrNull { idx ->
                extractor.getTrackFormat(idx).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: return@runCatching emptyList()

            val format = extractor.getTrackFormat(audioTrackIndex)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: return@runCatching emptyList()
            val durationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) {
                format.getLong(MediaFormat.KEY_DURATION).coerceAtLeast(1_000_000L)
            } else {
                30_000_000L
            }
            val effectiveDurationUs = durationUs.coerceAtMost(maxDecodeSeconds * 1_000_000L)

            extractor.selectTrack(audioTrackIndex)
            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            val bucketMax = FloatArray(buckets)
            val info = MediaCodec.BufferInfo()
            var sawInputEos = false
            var sawOutputEos = false

            while (!sawOutputEos) {
                if (!sawInputEos) {
                    val inIdx = codec.dequeueInputBuffer(5_000L)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx) ?: continue
                        val sampleSize = extractor.readSampleData(inBuf, 0)
                        val sampleTime = extractor.sampleTime
                        if (sampleSize < 0 || sampleTime > effectiveDurationUs) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            sawInputEos = true
                        } else {
                            codec.queueInputBuffer(inIdx, 0, sampleSize, sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(info, 5_000L)
                if (outIdx >= 0) {
                    val outBuf = codec.getOutputBuffer(outIdx)
                    if (outBuf != null && info.size > 0) {
                        val bucketIdx = ((info.presentationTimeUs.toDouble() / effectiveDurationUs.toDouble()) * buckets)
                            .toInt().coerceIn(0, buckets - 1)
                        val peak = computePcmPeak(outBuf, info.offset, info.size)
                        if (peak > bucketMax[bucketIdx]) {
                            bucketMax[bucketIdx] = peak
                        }
                    }
                    codec.releaseOutputBuffer(outIdx, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        sawOutputEos = true
                    }
                }
            }

            val globalMax = bucketMax.maxOrNull()?.coerceAtLeast(0.01f) ?: 1f
            bucketMax.map { (it / globalMax).coerceIn(0.12f, 1.0f) }
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun computePcmPeak(buffer: ByteBuffer, offset: Int, size: Int): Float {
        buffer.position(offset)
        val samples = size / 2
        var maxSample = 0
        val step = (samples / 64).coerceAtLeast(1)
        var i = 0
        while (i + 1 < size) {
            val lo = buffer.get(offset + i).toInt() and 0xFF
            val hi = buffer.get(offset + i + 1).toInt()
            val sample = abs((hi shl 8) or lo)
            if (sample > maxSample) maxSample = sample
            i += 2 * step
        }
        return (maxSample / 32768f).coerceIn(0f, 1f)
    }
}
