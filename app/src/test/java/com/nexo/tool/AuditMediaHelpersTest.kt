package com.nexo.tool

import com.nexo.tool.core.mediaandroid.MediaIoHelpers
import com.nexo.tool.core.mediaandroid.RealAudioDspExporter
import com.nexo.tool.core.nativeengine.ReferenceCoreEngine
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
}
