package com.nexo.tool.core.mediaandroid

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import java.io.BufferedInputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.util.concurrent.Executors

/**
 * Shared I/O, safety, codec watchdog, streaming MP3, and cancellation helpers for :core:media-android.
 */
object MediaIoHelpers {

    const val DEFAULT_STALL_TIMEOUT_MS = 15_000L
    const val MIN_COPY_BUFFER_BYTES = 2 * 1024 * 1024
    const val MAX_COPY_BUFFER_BYTES = 16 * 1024 * 1024
    const val STREAM_CHUNK_BYTES = 64 * 1024

    val exportDispatcher: ExecutorCoroutineDispatcher by lazy {
        Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "nexocut-export").apply {
                priority = (Thread.NORM_PRIORITY - 1).coerceAtLeast(Thread.MIN_PRIORITY)
                isDaemon = true
            }
        }.asCoroutineDispatcher()
    }

    inline fun <T> runCancellableCatching(block: () -> T): Result<T> =
        try {
            Result.success(block())
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Result.failure(t)
        }

    fun allocateCopyBuffer(
        extractor: MediaExtractor,
        minBytes: Int = MIN_COPY_BUFFER_BYTES
    ): ByteBuffer {
        var maxInputSize = minBytes
        for (i in 0 until extractor.trackCount) {
            val fmt = runCatching { extractor.getTrackFormat(i) }.getOrNull() ?: continue
            if (fmt.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                val trackMax = runCatching { fmt.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE) }.getOrDefault(0)
                if (trackMax > maxInputSize) maxInputSize = trackMax
            }
        }
        val safeSize = maxInputSize.coerceIn(minBytes, MAX_COPY_BUFFER_BYTES)
        return ByteBuffer.allocate(safeSize)
    }

    fun applyBackgroundCodecPriority(format: MediaFormat, turboMode: Boolean = true) {
        runCatching { format.setInteger(MediaFormat.KEY_PRIORITY, if (turboMode) 0 else 1) }
    }

    fun computeDynamicVideoBitrate(
        width: Int,
        height: Int,
        fps: Int,
        trackBitrateBps: Int,
        retrieverBitrateBps: Int = 0
    ): Int {
        val pixels = width.coerceAtLeast(16).toLong() * height.coerceAtLeast(16).toLong()
        val safeFps = fps.coerceIn(15, 60)
        // Scale bitrate ceiling by pixel count & frame rate (e.g., 1080p30 ~16Mbps, 4K30 ~40Mbps, 4K60 ~55Mbps)
        val fpsFactor = if (safeFps > 30) 1.4 else 1.0
        val estimatedBps = (pixels * 4.5 * fpsFactor).toLong()
        val ceilingBps = (pixels * 6.0 * fpsFactor).toLong().coerceIn(8_000_000L, 60_000_000L).toInt()
        val floorBps = (pixels * 0.8).toLong().coerceIn(1_200_000L, 8_000_000L).toInt()
        val base = when {
            trackBitrateBps > 0 -> trackBitrateBps
            retrieverBitrateBps > 0 -> retrieverBitrateBps
            else -> estimatedBps.toInt()
        }
        return base.coerceIn(floorBps, ceilingBps)
    }

    /**
     * Computes linear brightness multiplier in [0f, 1f] for a trailing fade-to-black effect
     * over the last [fadeOutDurationUs] microseconds of [startUs, endUs].
     */
    fun computeFadeOutBrightness(
        ptsUs: Long,
        startUs: Long,
        endUs: Long,
        fadeOutDurationUs: Long
    ): Float {
        if (fadeOutDurationUs <= 0L) return 1f
        val spanUs = (endUs - startUs).coerceAtLeast(1L)
        val effectiveFadeUs = fadeOutDurationUs.coerceAtMost(spanUs)
        val fadeStartUs = endUs - effectiveFadeUs
        if (ptsUs <= fadeStartUs) return 1f
        if (ptsUs >= endUs) return 0f
        return ((endUs - ptsUs).toFloat() / effectiveFadeUs.toFloat()).coerceIn(0f, 1f)
    }

    fun resolveUniqueOutputFile(dir: File, desiredName: String): File {
        dir.mkdirs()
        val candidate = File(dir, desiredName)
        if (!candidate.exists()) return candidate
        val dotIdx = desiredName.lastIndexOf('.')
        val stem = if (dotIdx > 0) desiredName.substring(0, dotIdx) else desiredName
        val ext = if (dotIdx > 0) desiredName.substring(dotIdx) else ""
        var counter = 1
        while (counter < 10_000) {
            val next = File(dir, "$stem ($counter)$ext")
            if (!next.exists()) return next
            counter++
        }
        return File(dir, "${stem}_${System.currentTimeMillis()}$ext")
    }

    fun createTempWorkingFile(finalFile: File): File {
        val parent = finalFile.parentFile ?: File(".")
        parent.mkdirs()
        return File(parent, ".${finalFile.name}.tmp").also {
            if (it.exists()) it.delete()
        }
    }

    fun commitTempFile(tempFile: File, desiredFinalFile: File): File {
        require(tempFile.exists() && tempFile.length() > 0L) {
            "Export produced an empty or missing temporary file"
        }
        val target = resolveUniqueOutputFile(desiredFinalFile.parentFile ?: File("."), desiredFinalFile.name)
        if (tempFile.renameTo(target)) return target
        tempFile.inputStream().use { input ->
            target.outputStream().use { output -> input.copyTo(output, STREAM_CHUNK_BYTES) }
        }
        tempFile.delete()
        return target
    }

    fun safeStopMuxerOrThrow(muxer: MediaMuxer?, started: Boolean) {
        if (muxer == null) return
        if (started) {
            muxer.stop()
        }
    }

    fun hasAllFilesAccess(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            runCatching { Environment.isExternalStorageManager() }.getOrDefault(false)

    /**
     * Maps a primary-volume SAF tree URI directly to a POSIX [File] directory when
     * `MANAGE_EXTERNAL_STORAGE` is granted so muxers can write and rename() with zero copy overhead.
     */
    fun resolveDirectDirectoryFromTreeUri(treeUriString: String?): File? {
        if (!hasAllFilesAccess() || treeUriString.isNullOrBlank()) return null
        val docId = runCatching { DocumentsContract.getTreeDocumentId(Uri.parse(treeUriString)) }.getOrNull()
            ?.takeIf { it.isNotBlank() } ?: return null
        val parts = docId.split(':', limit = 2)
        if (parts.size != 2 || !parts[0].equals("primary", ignoreCase = true)) return null
        val relPath = parts[1].trim('/')
        val dir = if (relPath.isEmpty()) Environment.getExternalStorageDirectory()
        else File(Environment.getExternalStorageDirectory(), relPath)
        dir.mkdirs()
        return dir.takeIf { it.isDirectory && it.canWrite() }
    }

    fun resolvePreferredOutputDirectory(context: Context, isAudio: Boolean): File {
        val type = if (isAudio) Environment.DIRECTORY_MUSIC else Environment.DIRECTORY_MOVIES
        if (hasAllFilesAccess()) {
            val publicDir = File(Environment.getExternalStoragePublicDirectory(type), "NexoCut")
            publicDir.mkdirs()
            if (publicDir.isDirectory && publicDir.canWrite()) return publicDir
        }
        val base = context.getExternalFilesDir(type) ?: File(context.filesDir, if (isAudio) "Music" else "Movies")
        return File(base, "NexoCut").apply { mkdirs() }
    }

    fun scanExportedMediaFile(context: Context, file: File, mimeType: String) {
        runCatching {
            MediaScannerConnection.scanFile(
                context.applicationContext,
                arrayOf(file.absolutePath),
                arrayOf(mimeType),
                null
            )
        }
    }

    fun checkAvailableSpace(dir: File, requiredBytes: Long, safetyFactor: Double = 1.15) {
        if (requiredBytes <= 0L) return
        val parent = if (dir.exists()) dir else dir.parentFile ?: dir
        val usable = parent.usableSpace
        if (usable <= 0L) return
        val needed = (requiredBytes * safetyFactor).toLong()
        require(usable >= needed) {
            val needMb = (needed / (1024L * 1024L)).coerceAtLeast(1L)
            val freeMb = usable / (1024L * 1024L)
            "Not enough free storage space (need ~${needMb} MB, available ${freeMb} MB)"
        }
    }

    fun cleanupStaleCacheDirs(cacheDir: File, maxAgeMs: Long = 24L * 60L * 60L * 1000L): Int {
        val cutoff = System.currentTimeMillis() - maxAgeMs
        var deleted = 0
        listOf("nexocut_thumbs", "saf_export").forEach { name ->
            val dir = File(cacheDir, name)
            if (!dir.isDirectory) return@forEach
            dir.listFiles()?.forEach { file ->
                if (file.isFile && (file.lastModified() < cutoff || file.name.endsWith(".tmp"))) {
                    if (file.delete()) deleted++
                }
            }
        }
        return deleted
    }

    fun readId3v2SizeFromHeader(header: ByteArray, length: Int = header.size): Int {
        if (length >= 10 &&
            header[0] == 'I'.code.toByte() &&
            header[1] == 'D'.code.toByte() &&
            header[2] == '3'.code.toByte()
        ) {
            val size = ((header[6].toInt() and 0x7F) shl 21) or
                ((header[7].toInt() and 0x7F) shl 14) or
                ((header[8].toInt() and 0x7F) shl 7) or
                (header[9].toInt() and 0x7F)
            return 10 + size
        }
        return 0
    }

    fun skipId3v2Header(input: BufferedInputStream): Int {
        input.mark(16)
        val header = ByteArray(10)
        var read = 0
        while (read < 10) {
            val n = input.read(header, read, 10 - read)
            if (n < 0) break
            read += n
        }
        val tagSize = readId3v2SizeFromHeader(header, read)
        if (tagSize <= 0) {
            input.reset()
            return 0
        }
        var remaining = (tagSize - read).toLong()
        while (remaining > 0L) {
            val skipped = input.skip(remaining)
            if (skipped > 0L) {
                remaining -= skipped
            } else {
                if (input.read() < 0) break
                remaining--
            }
        }
        return tagSize
    }

    fun copyStreamRangeChunked(
        input: InputStream,
        output: OutputStream,
        bytesToSkip: Long,
        bytesToCopy: Long,
        chunkBytes: Int = STREAM_CHUNK_BYTES,
        checkCancelled: () -> Unit = {},
        onBytesCopied: (Long) -> Unit = {}
    ): Long {
        var skipLeft = bytesToSkip.coerceAtLeast(0L)
        while (skipLeft > 0L) {
            checkCancelled()
            val skipped = input.skip(skipLeft)
            if (skipped > 0L) {
                skipLeft -= skipped
            } else {
                if (input.read() < 0) return 0L
                skipLeft--
            }
        }
        val buf = ByteArray(chunkBytes.coerceAtLeast(4096))
        var copied = 0L
        val limit = if (bytesToCopy < 0L) Long.MAX_VALUE else bytesToCopy
        while (copied < limit) {
            checkCancelled()
            val toRead = minOf(buf.size.toLong(), limit - copied).toInt()
            val n = input.read(buf, 0, toRead)
            if (n < 0) break
            output.write(buf, 0, n)
            copied += n
            onBytesCopied(copied)
        }
        return copied
    }

    fun findMp3DurationBytesAndSkip(
        streamFactory: () -> InputStream?
    ): Pair<Int, Long> {
        val headerStream = streamFactory() ?: error("Unable to open MP3 stream")
        val id3Bytes = headerStream.use { raw ->
            BufferedInputStream(raw).use { skipId3v2Header(it) }
        }
        var total = 0L
        val buf = ByteArray(STREAM_CHUNK_BYTES)
        streamFactory()?.use { raw ->
            while (true) {
                val n = raw.read(buf)
                if (n < 0) break
                total += n
            }
        } ?: error("Unable to measure MP3 stream length")
        return id3Bytes to total
    }

    class CodecProgressWatchdog(
        private val timeoutMs: Long = DEFAULT_STALL_TIMEOUT_MS,
        private val nowMs: () -> Long = { System.currentTimeMillis() }
    ) {
        private var lastProgressAtMs = nowMs()

        fun markProgress() {
            lastProgressAtMs = nowMs()
        }

        fun checkStalled(stage: String) {
            val elapsed = nowMs() - lastProgressAtMs
            if (elapsed > timeoutMs) {
                throw IllegalStateException("MediaCodec stalled during $stage (${elapsed}ms without progress)")
            }
        }
    }
}
