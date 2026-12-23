package com.nexo.tool

import com.nexo.tool.core.mediaandroid.AppStorageManager
import com.nexo.tool.core.mediaandroid.LosslessMuxSanitizer
import com.nexo.tool.core.mediaandroid.MediaIoHelpers
import com.nexo.tool.core.mediaandroid.RealAudioDspExporter
import com.nexo.tool.core.nativeengine.ReferenceCoreEngine
import java.nio.ByteBuffer
import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.abs

class AuditMediaHelpersTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val engine = ReferenceCoreEngine()

    @Test
    fun `resolveUniqueOutputFile appends incremental suffixes without overwriting`() {
        val dir = tempFolder.newFolder("out")
        val first = MediaIoHelpers.resolveUniqueOutputFile(dir, "clip_part01.mp4")
        assertEquals("clip_part01.mp4", first.name)
        first.writeText("one")

        val second = MediaIoHelpers.resolveUniqueOutputFile(dir, "clip_part01.mp4")
        assertEquals("clip_part01 (1).mp4", second.name)
        second.writeText("two")

        val third = MediaIoHelpers.resolveUniqueOutputFile(dir, "clip_part01.mp4")
        assertEquals("clip_part01 (2).mp4", third.name)
    }

    @Test
    fun `commitTempFile moves non-empty temp and rejects missing or empty files`() {
        val dir = tempFolder.newFolder("atomic")
        val target = File(dir, "final.mp4")
        val tmp = MediaIoHelpers.createTempWorkingFile(target)
        tmp.writeBytes(byteArrayOf(1, 2, 3, 4))

        val committed = MediaIoHelpers.commitTempFile(tmp, target)
        assertEquals(target.absolutePath, committed.absolutePath)
        assertTrue(committed.exists())
        assertEquals(4L, committed.length())
        assertFalse(tmp.exists())

        val emptyTmp = MediaIoHelpers.createTempWorkingFile(target)
        emptyTmp.createNewFile()
        var threwEmpty = false
        try {
            MediaIoHelpers.commitTempFile(emptyTmp, target)
        } catch (_: IllegalArgumentException) {
            threwEmpty = true
        }
        assertTrue(threwEmpty)
    }

    @Test
    fun `streaming id3v2 skip and chunked range copy slice exact audio bytes`() {
        val id3PayloadSize = 18
        val header = ByteArray(10).apply {
            this[0] = 'I'.code.toByte()
            this[1] = 'D'.code.toByte()
            this[2] = '3'.code.toByte()
            this[9] = id3PayloadSize.toByte()
        }
        val tagPayload = ByteArray(id3PayloadSize) { 0x41 }
        val audioBody = ByteArray(120) { i -> (i and 0x7F).toByte() }
        val mp3Bytes = header + tagPayload + audioBody

        assertEquals(10 + id3PayloadSize, MediaIoHelpers.readId3v2SizeFromHeader(header))

        val skipped = BufferedInputStream(ByteArrayInputStream(mp3Bytes)).use {
            MediaIoHelpers.skipId3v2Header(it)
        }
        assertEquals(28, skipped)

        val (offset, total) = MediaIoHelpers.findMp3DurationBytesAndSkip { ByteArrayInputStream(mp3Bytes) }
        assertEquals(28, offset)
        assertEquals(mp3Bytes.size.toLong(), total)

        val sliced = ByteArrayOutputStream()
        val copied = MediaIoHelpers.copyStreamRangeChunked(
            input = ByteArrayInputStream(mp3Bytes),
            output = sliced,
            bytesToSkip = offset.toLong() + 20L,
            bytesToCopy = 35L,
            chunkBytes = 4096
        )
        assertEquals(35L, copied)
        assertArrayEquals(audioBody.copyOfRange(20, 55), sliced.toByteArray())
    }

    @Test
    fun `computeDynamicVideoBitrate scales ceiling above 10Mbps for 4K60 and stays bounded`() {
        val uhd60 = MediaIoHelpers.computeDynamicVideoBitrate(3840, 2160, 60, trackBitrateBps = 50_000_000)
        assertEquals(50_000_000, uhd60)

        val uhdCapped = MediaIoHelpers.computeDynamicVideoBitrate(3840, 2160, 60, trackBitrateBps = 120_000_000)
        assertEquals(60_000_000, uhdCapped)

        val fhd30Retriever = MediaIoHelpers.computeDynamicVideoBitrate(
            width = 1920,
            height = 1080,
            fps = 30,
            trackBitrateBps = 0,
            retrieverBitrateBps = 12_000_000
        )
        assertEquals(12_000_000, fhd30Retriever)
    }

    @Test
    fun `codec progress watchdog detects stall after timeout and resets on progress`() {
        var now = 1_000L
        val watchdog = MediaIoHelpers.CodecProgressWatchdog(timeoutMs = 15_000L, nowMs = { now })

        now = 10_000L
        watchdog.checkStalled("encode")

        now = 15_500L
        watchdog.markProgress()
        watchdog.checkStalled("encode")

        now = 31_000L
        var stalled = false
        try {
            watchdog.checkStalled("drain")
        } catch (e: IllegalStateException) {
            stalled = e.message?.contains("drain") == true
        }
        assertTrue(stalled)
    }

    @Test
    fun `runCancellableCatching rethrows CancellationException and wraps normal errors`() {
        var rethrown = false
        try {
            MediaIoHelpers.runCancellableCatching { throw CancellationException("cancelled") }
        } catch (_: CancellationException) {
            rethrown = true
        }
        assertTrue(rethrown)

        val failure = MediaIoHelpers.runCancellableCatching { error("boom") }
        assertTrue(failure.isFailure)
        assertEquals("boom", failure.exceptionOrNull()?.message)
    }

    @Test
    fun `chunked PCM16 DSP matches ReferenceCoreEngine bit-for-bit across fade and normalize`() {
        val sampleRate = 8_000
        val channels = 2
        val totalFrames = 2_400
        val pcm = ShortArray(totalFrames * channels) { i -> ((i * 37 % 6000) - 3000).toShort() }
        val maxAbs = pcm.maxOf { abs(it.toInt()) }

        val reference = engine.applyFadeEnvelopePcm16(
            pcmSamples = pcm,
            sampleRateHz = sampleRate,
            channels = channels,
            fadeInMs = 80L,
            fadeOutMs = 100L,
            normalizePeak = true
        )

        val normGain = RealAudioDspExporter.computePeakNormalizationGain(maxAbs, normalizePeak = true)
        val chunkSize = 512
        val chunkedOut = ShortArray(pcm.size)
        var cursor = 0
        while (cursor < pcm.size) {
            val count = minOf(chunkSize, pcm.size - cursor)
            val chunk = pcm.copyOfRange(cursor, cursor + count)
            RealAudioDspExporter.applyChunkEnvelopePcm16(
                chunk = chunk,
                sampleCount = count,
                startFrameOffset = (cursor / channels).toLong(),
                totalFrames = totalFrames.toLong(),
                sampleRateHz = sampleRate,
                channels = channels,
                fadeInMs = 80L,
                fadeOutMs = 100L,
                normGain = normGain,
                coreEngine = engine
            )
            System.arraycopy(chunk, 0, chunkedOut, cursor, count)
            cursor += count
        }

        assertArrayEquals(reference, chunkedOut)
    }

    @Test
    fun `lossless mux sanitizer strips colliding flags, drops leading non-keyframes, and drops negative priming`() {
        assertEquals(1, LosslessMuxSanitizer.mapExtractorFlagsToBufferFlags(1))
        assertEquals(1, LosslessMuxSanitizer.mapExtractorFlagsToBufferFlags(1 or 2 or 4))
        assertEquals(0, LosslessMuxSanitizer.mapExtractorFlagsToBufferFlags(2 or 4))

        val sanitizer = LosslessMuxSanitizer(hasVideoTrack = true, maxBufferedVideoFrames = 4)
        val emitted = mutableListOf<Triple<Int, Long, Int>>()
        val buf = ByteBuffer.wrap(byteArrayOf(1, 2, 3, 4))
        val emit: (Int, ByteBuffer, Int, Long, Int) -> Unit = { track, _, _, pts, flags ->
            emitted.add(Triple(track, pts, flags))
        }

        // Negative audio priming, pre-keyframe audio, and leading non-keyframe video must be dropped
        sanitizer.ingest(dstTrack = 1, isVideo = false, buffer = buf, offset = 0, size = 4, rawPtsUs = -23_220L, rawExtractorFlags = 1, emit = emit)
        sanitizer.ingest(dstTrack = 1, isVideo = false, buffer = buf, offset = 0, size = 4, rawPtsUs = 0L, rawExtractorFlags = 1, emit = emit)
        sanitizer.ingest(dstTrack = 0, isVideo = true, buffer = buf, offset = 0, size = 4, rawPtsUs = 0L, rawExtractorFlags = 4, emit = emit)

        // First real IDR keyframe starts output; B-frames with earlier PTS must not flatten to duplicate 0
        sanitizer.ingest(dstTrack = 0, isVideo = true, buffer = buf, offset = 0, size = 4, rawPtsUs = 66_667L, rawExtractorFlags = 1 or 4, emit = emit)
        sanitizer.ingest(dstTrack = 0, isVideo = true, buffer = buf, offset = 0, size = 4, rawPtsUs = 0L, rawExtractorFlags = 0, emit = emit)
        sanitizer.ingest(dstTrack = 0, isVideo = true, buffer = buf, offset = 0, size = 4, rawPtsUs = 33_333L, rawExtractorFlags = 2, emit = emit)
        sanitizer.ingest(dstTrack = 0, isVideo = true, buffer = buf, offset = 0, size = 4, rawPtsUs = 100_000L, rawExtractorFlags = 0, emit = emit)
        sanitizer.finish(emit)

        assertEquals(
            listOf(
                Triple(0, 66_667L, 1),
                Triple(0, 0L, 0),
                Triple(0, 33_333L, 0),
                Triple(0, 100_000L, 0)
            ),
            emitted
        )
        assertEquals(4, sanitizer.writtenVideoSamples)
        assertEquals(0, sanitizer.writtenAudioSamples)
        assertTrue(sanitizer.hasNonMonotonicVideoPts)
    }

    @Test
    fun `classifyAudioSample skips negative priming at startUs zero and stops only at EOF or endUs`() {
        assertEquals(
            LosslessMuxSanitizer.AudioSampleDecision.SKIP,
            LosslessMuxSanitizer.classifyAudioSample(sampleTrackIndex = 1, samplePtsUs = -21_333L, startUs = 0L, endUs = 60_000_000L)
        )
        assertEquals(
            LosslessMuxSanitizer.AudioSampleDecision.ACCEPT,
            LosslessMuxSanitizer.classifyAudioSample(sampleTrackIndex = 1, samplePtsUs = 0L, startUs = 0L, endUs = 60_000_000L)
        )
        assertEquals(
            LosslessMuxSanitizer.AudioSampleDecision.SKIP,
            LosslessMuxSanitizer.classifyAudioSample(sampleTrackIndex = 1, samplePtsUs = 29_950_000L, startUs = 30_000_000L, endUs = 60_000_000L)
        )
        assertEquals(
            LosslessMuxSanitizer.AudioSampleDecision.END_OF_RANGE,
            LosslessMuxSanitizer.classifyAudioSample(sampleTrackIndex = -1, samplePtsUs = -1L, startUs = 0L, endUs = 60_000_000L)
        )
        assertEquals(
            LosslessMuxSanitizer.AudioSampleDecision.END_OF_RANGE,
            LosslessMuxSanitizer.classifyAudioSample(sampleTrackIndex = 1, samplePtsUs = 60_000_001L, startUs = 0L, endUs = 60_000_000L)
        )
    }

    @Test
    fun `lossless mux sanitizer enforces strictly increasing audio pts after flush`() {
        val sanitizer = LosslessMuxSanitizer(hasVideoTrack = true, maxBufferedVideoFrames = 1)
        val emitted = mutableListOf<Pair<Int, Long>>()
        val buf = ByteBuffer.wrap(byteArrayOf(7, 8, 9, 10))
        val emit: (Int, ByteBuffer, Int, Long, Int) -> Unit = { track, _, _, pts, _ ->
            emitted.add(track to pts)
        }

        sanitizer.ingest(0, isVideo = true, buf, 0, 4, rawPtsUs = 0L, rawExtractorFlags = 1, emit = emit)
        sanitizer.ingest(1, isVideo = false, buf, 0, 4, rawPtsUs = 0L, rawExtractorFlags = 1, emit = emit)
        sanitizer.ingest(1, isVideo = false, buf, 0, 4, rawPtsUs = 23_220L, rawExtractorFlags = 1, emit = emit)
        sanitizer.ingest(1, isVideo = false, buf, 0, 4, rawPtsUs = 23_220L, rawExtractorFlags = 1, emit = emit)
        sanitizer.ingest(1, isVideo = false, buf, 0, 4, rawPtsUs = 10_000L, rawExtractorFlags = 1, emit = emit)
        sanitizer.ingest(1, isVideo = false, buf, 0, 4, rawPtsUs = 46_440L, rawExtractorFlags = 1, emit = emit)
        sanitizer.finish(emit)

        assertEquals(listOf(0 to 0L, 1 to 0L, 1 to 23_220L, 1 to 46_440L), emitted)
    }

    @Test
    fun `computeFadeOutBrightness ramps linearly to black over trailing window`() {
        val startUs = 10_000_000L
        val endUs = 20_000_000L
        val fadeUs = 1_000_000L

        assertEquals(1f, MediaIoHelpers.computeFadeOutBrightness(18_500_000L, startUs, endUs, fadeUs), 0.0001f)
        assertEquals(1f, MediaIoHelpers.computeFadeOutBrightness(19_000_000L, startUs, endUs, fadeUs), 0.0001f)
        assertEquals(0.5f, MediaIoHelpers.computeFadeOutBrightness(19_500_000L, startUs, endUs, fadeUs), 0.0001f)
        assertEquals(0.1f, MediaIoHelpers.computeFadeOutBrightness(19_900_000L, startUs, endUs, fadeUs), 0.0001f)
        assertEquals(0f, MediaIoHelpers.computeFadeOutBrightness(20_000_000L, startUs, endUs, fadeUs), 0.0001f)
        assertEquals(0f, MediaIoHelpers.computeFadeOutBrightness(20_100_000L, startUs, endUs, fadeUs), 0.0001f)
        assertEquals(1f, MediaIoHelpers.computeFadeOutBrightness(19_900_000L, startUs, endUs, 0L), 0.0001f)
        // Short clip shorter than fade window clamps effective fade to clip span
        assertEquals(0.5f, MediaIoHelpers.computeFadeOutBrightness(500_000L, 0L, 1_000_000L, 2_000_000L), 0.0001f)
    }

    @Test
    fun `app storage manager purges temp files, stale covers and thumbs, and enforces byte cap`() {
        val cacheRoot = tempFolder.newFolder("app_cache")
        val thumbsDir = File(cacheRoot, "nexocut_thumbs").apply { mkdirs() }
        val coversDir = File(cacheRoot, "nexocut_covers").apply { mkdirs() }
        val safDir = File(cacheRoot, "saf_export").apply { mkdirs() }

        val rootTmp = File(cacheRoot, ".aborted.pcm.tmp").apply { writeBytes(ByteArray(128)) }
        val safTmp = File(safDir, ".part01.mp4.tmp").apply { writeBytes(ByteArray(128)) }
        val staleCover = File(coversDir, "old_cover.jpg").apply {
            writeBytes(ByteArray(64))
            setLastModified(1_000L)
        }
        val oldThumb = File(thumbsDir, "thumb_1.jpg").apply {
            writeBytes(ByteArray(600))
            setLastModified(100_000L)
        }
        val newThumb = File(thumbsDir, "thumb_2.jpg").apply {
            writeBytes(ByteArray(600))
            setLastModified(102_000L)
        }

        val deleted = AppStorageManager.cleanupCacheOnStartup(
            cacheDir = cacheRoot,
            nowMs = 105_000L,
            mediaCacheMaxAgeMs = 20_000L,
            tempExportMaxAgeMs = 20_000L,
            maxMediaCacheBytes = 800L
        )

        assertTrue(deleted >= 4)
        assertFalse(rootTmp.exists())
        assertFalse(safTmp.exists())
        assertFalse(staleCover.exists())
        assertFalse(oldThumb.exists())
        assertTrue(newThumb.exists())

        val wiped = AppStorageManager.clearAllAppCaches(cacheRoot)
        assertEquals(1, wiped)
        assertFalse(newThumb.exists())
    }
}
