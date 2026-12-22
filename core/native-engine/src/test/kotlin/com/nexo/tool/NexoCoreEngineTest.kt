package com.nexo.tool

import com.nexo.tool.core.model.EngineErrorCode
import com.nexo.tool.core.model.EngineException
import com.nexo.tool.core.model.ExportJobStatus
import com.nexo.tool.core.nativeengine.JniNativeBridge
import com.nexo.tool.core.nativeengine.ReferenceCoreEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class NexoCoreEngineTest {

    private val engine = ReferenceCoreEngine()

    @Test
    fun `uniform split type B matches exact overlap contract`() {
        val result = engine.planUniformSplitTypeB(
            totalDurationMs = 180_000L, // 3:00
            segmentDurationMs = 60_000L, // 1:00
            overlapMs = 3_000L // 3s
        )
        assertTrue(result.isSuccess)
        val segs = result.getOrThrow()
        assertEquals(3, segs.size)

        // Part 1: 0:00 - 1:00 (0s overlap)
        assertEquals(0L, segs[0].exportStartMs)
        assertEquals(60_000L, segs[0].exportEndMs)
        assertEquals(0L, segs[0].appliedOverlapMs)

        // Part 2: 0:57 - 2:00 (3s overlap, 63s total)
        assertEquals(57_000L, segs[1].exportStartMs)
        assertEquals(120_000L, segs[1].exportEndMs)
        assertEquals(3_000L, segs[1].appliedOverlapMs)
        assertEquals(63_000L, segs[1].exportDurationMs)

        // Part 3: 1:57 - 3:00 (3s overlap, 63s total)
        assertEquals(117_000L, segs[2].exportStartMs)
        assertEquals(180_000L, segs[2].exportEndMs)
        assertEquals(3_000L, segs[2].appliedOverlapMs)
    }

    @Test
    fun `uniform split merges short tail when enabled`() {
        val result = engine.planUniformSplitTypeB(
            totalDurationMs = 125_000L, // 2:05 (5s tail)
            segmentDurationMs = 60_000L,
            overlapMs = 2_000L,
            mergeShortTail = true,
            minTailDurationMs = 10_000L
        )
        val segs = result.getOrThrow()
        assertEquals(2, segs.size)
        assertEquals(125_000L, segs[1].exportEndMs)
        assertEquals(58_000L, segs[1].exportStartMs)
    }

    @Test
    fun `custom split deduplicates sorts and clamps boundaries`() {
        val result = engine.planCustomSplitTypeB(
            totalDurationMs = 150_000L,
            cutPointsMs = listOf(90_000L, 45_000L, 45_000L, -100L, 200_000L),
            overlapMs = 2_000L
        )
        val segs = result.getOrThrow()
        assertEquals(3, segs.size)
        assertEquals(0L, segs[0].exportStartMs)
        assertEquals(45_000L, segs[0].exportEndMs)
        assertEquals(43_000L, segs[1].exportStartMs)
        assertEquals(90_000L, segs[1].exportEndMs)
        assertEquals(88_000L, segs[2].exportStartMs)
        assertEquals(150_000L, segs[2].exportEndMs)
    }

    @Test
    fun `invalid inputs return typed EngineException`() {
        val badDuration = engine.planUniformSplitTypeB(0L, 60_000L, 3_000L)
        assertTrue(badDuration.isFailure)
        assertEquals(EngineErrorCode.INVALID_DURATION, (badDuration.exceptionOrNull() as EngineException).code)

        val badOverlap = engine.planUniformSplitTypeB(120_000L, 60_000L, -1L)
        assertTrue(badOverlap.isFailure)
        assertEquals(EngineErrorCode.INVALID_OVERLAP, (badOverlap.exceptionOrNull() as EngineException).code)
    }

    @Test
    fun `artifact pair naming sanitizes base filename and pads part index`() {
        val pair = engine.buildSegmentArtifactNames("my.vlog clip", 2, "mp4", "jpg")
        assertEquals("my_vlog_clip_part02.mp4", pair.mediaFileName)
        assertEquals("my_vlog_clip_part02_cover.jpg", pair.coverFileName)
    }

    @Test
    fun `job state machine enforces valid transitions`() {
        assertTrue(engine.canTransitionJobState(ExportJobStatus.QUEUED, ExportJobStatus.RUNNING))
        assertTrue(engine.canTransitionJobState(ExportJobStatus.RUNNING, ExportJobStatus.COMPLETED))
        assertFalse(engine.canTransitionJobState(ExportJobStatus.COMPLETED, ExportJobStatus.RUNNING))
        assertFalse(engine.canTransitionJobState(ExportJobStatus.CANCELLED, ExportJobStatus.QUEUED))
    }

    @Test
    fun `fade gain envelope ramps in and out smoothly`() {
        assertEquals(0f, engine.computeFadeGain(0L, 10_000L, 2_000L, 2_000L), 0.001f)
        assertEquals(0.5f, engine.computeFadeGain(1_000L, 10_000L, 2_000L, 2_000L), 0.001f)
        assertEquals(1f, engine.computeFadeGain(5_000L, 10_000L, 2_000L, 2_000L), 0.001f)
        assertEquals(0.5f, engine.computeFadeGain(9_000L, 10_000L, 2_000L, 2_000L), 0.001f)
        assertEquals(0f, engine.computeFadeGain(10_000L, 10_000L, 2_000L, 2_000L), 0.001f)
    }

    @Test
    fun `id3v23 tag builder emits valid header and apic frame`() {
        val bytes = engine.buildId3v23Tag(
            title = "Sunset",
            artist = "NexoTool",
            album = "Studio",
            coverMimeType = "image/jpeg",
            coverBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xD9.toByte())
        ).getOrThrow()

        assertEquals('I'.code.toByte(), bytes[0])
        assertEquals('D'.code.toByte(), bytes[1])
        assertEquals('3'.code.toByte(), bytes[2])
        assertEquals(3.toByte(), bytes[3])
        val ascii = String(bytes, Charsets.ISO_8859_1)
        assertTrue(ascii.contains("TIT2"))
        assertTrue(ascii.contains("TPE1"))
        assertTrue(ascii.contains("APIC"))
    }

    @Test
    fun `applyFadeEnvelopePcm16 normalizes quiet audio and applies fade ramps`() {
        // 1000 Hz stereo, 1 second (1000 frames = 2000 samples) at low amplitude 4000
        val pcm = ShortArray(2000) { 4000 }
        val processed = engine.applyFadeEnvelopePcm16(
            pcmSamples = pcm,
            sampleRateHz = 1000,
            channels = 2,
            fadeInMs = 200L,
            fadeOutMs = 200L,
            normalizePeak = true
        )
        assertEquals(0, processed[0].toInt())
        assertEquals(0, processed[1].toInt())
        // Center sample boosted toward ~ 0.95 * 32767 = 31128
        assertTrue(processed[1000] in 30500..32767)
        // Tail sample fades toward 0
        assertTrue(processed[1998] in 0..1000)
    }

    @Test
    fun `mp4 udta cover box builder emits valid covr atom for jpeg and png`() {
        assertEquals(0, engine.buildMp4UdtaCoverBox("image/jpeg", ByteArray(0)).getOrThrow().size)

        val stub = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xD9.toByte())
        val jpegUdta = engine.buildMp4UdtaCoverBox("image/jpeg", stub).getOrThrow()
        assertEquals(85 + stub.size, jpegUdta.size)
        val ascii = String(jpegUdta, Charsets.ISO_8859_1)
        assertTrue(ascii.contains("udta"))
        assertTrue(ascii.contains("meta"))
        assertTrue(ascii.contains("hdlr"))
        assertTrue(ascii.contains("ilst"))
        assertTrue(ascii.contains("covr"))
        assertTrue(ascii.contains("data"))
        assertEquals(13.toByte(), jpegUdta[80])

        val pngUdta = engine.buildMp4UdtaCoverBox("image/png", stub).getOrThrow()
        assertEquals(14.toByte(), pngUdta[80])
    }

    @Test
    fun `jni bridge fails fast without native library when fallback is disabled`() {
        val debugBridge = JniNativeBridge(allowFallback = true)
        assertFalse(debugBridge.isNativeLoaded)
        assertEquals("jvm-contract-mirror", debugBridge.engineBackendName)

        var threw = false
        try {
            JniNativeBridge(allowFallback = false)
        } catch (_: IllegalStateException) {
            threw = true
        }
        assertTrue(threw)
    }

    @Test
    fun `applyFadeEnvelopePcm16InPlace matches full-buffer envelope across split chunks`() {
        val totalFrames = 1000
        val channels = 2
        val sampleRateHz = 1000
        val pcm = ShortArray(totalFrames * channels) { idx -> (4000 + (idx % 300)).toShort() }
        val expected = engine.applyFadeEnvelopePcm16(
            pcmSamples = pcm,
            sampleRateHz = sampleRateHz,
            channels = channels,
            fadeInMs = 200L,
            fadeOutMs = 200L,
            normalizePeak = false
        )

        val chunks = listOf(0 to 300, 300 to 700, 700 to 1000)
        val actual = ShortArray(pcm.size)
        for ((startFrame, endFrame) in chunks) {
            val sampleCount = (endFrame - startFrame) * channels
            val directBuf = ByteBuffer.allocateDirect(sampleCount * 2).order(ByteOrder.LITTLE_ENDIAN)
            directBuf.asShortBuffer().put(pcm, startFrame * channels, sampleCount)
            engine.applyFadeEnvelopePcm16InPlace(
                directBuffer = directBuf,
                sampleCount = sampleCount,
                startFrameOffset = startFrame.toLong(),
                totalFrames = totalFrames.toLong(),
                sampleRateHz = sampleRateHz,
                channels = channels,
                fadeInMs = 200L,
                fadeOutMs = 200L,
                normGain = 1f
            )
            directBuf.asShortBuffer().get(actual, startFrame * channels, sampleCount)
        }
        assertEquals(expected.toList(), actual.toList())
    }
}
