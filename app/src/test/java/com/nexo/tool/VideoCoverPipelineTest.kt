package com.nexo.tool

import com.nexo.tool.core.common.DispatcherProvider
import com.nexo.tool.core.mediaandroid.Mp4CoverAtomEmbedder
import com.nexo.tool.core.model.AudioTrimPlan
import com.nexo.tool.core.model.CoverRef
import com.nexo.tool.core.model.CoverSourceKind
import com.nexo.tool.core.model.EpisodeBadgeConfig
import com.nexo.tool.core.model.ExportJob
import com.nexo.tool.core.model.ExportJobStatus
import com.nexo.tool.core.model.ExportMediaType
import com.nexo.tool.core.model.MediaSourceInfo
import com.nexo.tool.core.model.MergePlan
import com.nexo.tool.core.model.VideoCompressPlan
import com.nexo.tool.core.model.VideoCoverEmbedMode
import com.nexo.tool.core.model.VideoSegment
import com.nexo.tool.core.nativeengine.ReferenceCoreEngine
import com.nexo.tool.feature.videosplitter.api.VideoSplitterUiEvent
import com.nexo.tool.feature.videosplitter.impl.VideoSplitterViewModel
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.StandardCharsets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class VideoCoverPipelineTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val testDispatcher = StandardTestDispatcher()
    private val engine = ReferenceCoreEngine()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `mp4 cover atom embedder injects covr into trailing moov without moving mdat`() {
        val ftyp = box("ftyp", "isom\u0000\u0000\u0002\u0000isom".toByteArray(StandardCharsets.ISO_8859_1))
        val mdatPayload = ByteArray(64) { 0x2A }
        val mdat = box("mdat", mdatPayload)
        val initialChunkOffset = ftyp.size + 8
        val stco = fullBox("stco", buildStcoPayload(initialChunkOffset))
        val stbl = box("stbl", stco)
        val minf = box("minf", stbl)
        val mdia = box("mdia", minf)
        val trak = box("trak", mdia)
        val moov = box("moov", trak)

        val mp4File = File(tempFolder.root, "trailing_moov.mp4")
        mp4File.writeBytes(ftyp + mdat + moov)

        val coverBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0xFF.toByte(), 0xD9.toByte())
        val injected = Mp4CoverAtomEmbedder.injectCoverAtom(mp4File, "image/jpeg", coverBytes, engine)
        assertTrue(injected)

        val bytes = mp4File.readBytes()
        val raw = String(bytes, StandardCharsets.ISO_8859_1)
        assertTrue(raw.contains("udta"))
        assertTrue(raw.contains("covr"))
        assertTrue(bytes.size > ftyp.size + mdat.size + moov.size)
        // Chunk offset inside stco must remain unchanged because moov is after mdat
        val stcoOffsetPos = findTagOffset(bytes, "stco") + 12
        assertEquals(initialChunkOffset, readInt32(bytes, stcoOffsetPos))
    }

    @Test
    fun `mp4 cover atom embedder shifts stco offset when moov precedes mdat`() {
        val ftyp = box("ftyp", "isom\u0000\u0000\u0002\u0000isom".toByteArray(StandardCharsets.ISO_8859_1))
        val placeholderStco = fullBox("stco", buildStcoPayload(0))
        val moovTemplate = box("moov", box("trak", box("mdia", box("minf", box("stbl", placeholderStco)))))
        val oldMdatStart = ftyp.size + moovTemplate.size
        val oldChunkOffset = oldMdatStart + 8

        val realStco = fullBox("stco", buildStcoPayload(oldChunkOffset))
        val realMoov = box("moov", box("trak", box("mdia", box("minf", box("stbl", realStco)))))
        val mdat = box("mdat", ByteArray(48) { 0x55 })

        val mp4File = File(tempFolder.root, "faststart_moov.mp4")
        mp4File.writeBytes(ftyp + realMoov + mdat)

        val coverBytes = byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 0x01, 0x02)
        val expectedUdtaSize = engine.buildMp4UdtaCoverBox("image/png", coverBytes).getOrThrow().size
        val injected = Mp4CoverAtomEmbedder.injectCoverAtom(mp4File, "image/png", coverBytes, engine)
        assertTrue(injected)

        val bytes = mp4File.readBytes()
        val stcoEntryPos = findTagOffset(bytes, "stco") + 12
        val shiftedOffset = readInt32(bytes, stcoEntryPos)
        assertEquals(oldChunkOffset + expectedUdtaSize, shiftedOffset)
        val mdatHeaderPos = ftyp.size + realMoov.size + expectedUdtaSize
        assertEquals("mdat", String(bytes, mdatHeaderPos + 4, 4, StandardCharsets.ISO_8859_1))
    }

    @Test
    fun `splitter viewmodel keeps custom covers and applies batch cover without loose jpg files`() = runTest(testDispatcher) {
        val queuedJobs = mutableListOf<ExportJob>()
        var embedMode = VideoCoverEmbedMode.MP4_METADATA_ATOM
        val fakeRepo = FakeSplitMediaRepo { embedMode }
        val testDispatchers = object : DispatcherProvider {
            override val main = testDispatcher
            override val default = testDispatcher
            override val io = testDispatcher
        }
        val vm = VideoSplitterViewModel(
            coreEngine = engine,
            mediaRepository = fakeRepo,
            dispatchers = testDispatchers,
            onJobsQueued = { queuedJobs.addAll(it) }
        )

        vm.onEvent(VideoSplitterUiEvent.PickSourceVideo("content://media/video/1"))
        advanceUntilIdle()
        assertEquals(3, vm.uiState.value.segments.size)

        // Single-segment cover survives async thumbnail & mode recomputation
        vm.onEvent(VideoSplitterUiEvent.PrepareCoverTarget(2))
        assertEquals(2, vm.uiState.value.activeCoverTargetIndex)
        vm.onEvent(
            VideoSplitterUiEvent.UpdateSegmentCover(
                segmentIndex = 2,
                cover = CoverRef(CoverSourceKind.URI, "content://picker/photo_2", isCustomCover = true)
            )
        )
        advanceUntilIdle()
        assertNull(vm.uiState.value.activeCoverTargetIndex)
        assertTrue(vm.uiState.value.segments[1].cover.isCustomCover)
        assertEquals("file:///cache/seg_60000.jpg", vm.uiState.value.segments[1].cover.uriString)

        // Apply batch cover to all segments and change setting to VIDEO_INTRO_FRAME
        embedMode = VideoCoverEmbedMode.VIDEO_INTRO_FRAME
        vm.onEvent(
            VideoSplitterUiEvent.ApplyBatchCover(
                CoverRef(CoverSourceKind.URI, "content://picker/batch_cover", isCustomCover = true)
            )
        )
        advanceUntilIdle()
        assertTrue(vm.uiState.value.batchCover.isCustomCover)
        assertEquals(3, vm.uiState.value.segments.size)
        vm.uiState.value.segments.forEach { seg ->
            assertTrue(seg.cover.isCustomCover)
            assertEquals("file:///cache/batch_cover.jpg", seg.cover.uriString)
        }

        // Adjusting duration to produce more segments keeps batch cover for new segments
        vm.onEvent(VideoSplitterUiEvent.AdjustSegmentDuration(-15_000L))
        advanceUntilIdle()
        assertTrue(vm.uiState.value.segments.size > 3)
        assertTrue(vm.uiState.value.segments.all { it.cover.isCustomCover })

        vm.onEvent(VideoSplitterUiEvent.RequestBatchExport)
        advanceUntilIdle()
        assertEquals(vm.uiState.value.segments.size, queuedJobs.size)
        assertTrue(queuedJobs.all { it.pairedCoverName == null })
        assertTrue(queuedJobs.all { it.videoCoverEmbedMode == VideoCoverEmbedMode.VIDEO_INTRO_FRAME })
        assertTrue(queuedJobs.all { it.cover.isCustomCover })
    }

    @Test
    fun `splitter extracts thumbnails for newly added segments after duration change and keeps job cover`() = runTest(testDispatcher) {
        val queuedJobs = mutableListOf<ExportJob>()
        val fakeRepo = FakeSplitMediaRepo { VideoCoverEmbedMode.MP4_METADATA_ATOM }
        val testDispatchers = object : DispatcherProvider {
            override val main = testDispatcher
            override val default = testDispatcher
            override val io = testDispatcher
        }
        val vm = VideoSplitterViewModel(
            coreEngine = engine,
            mediaRepository = fakeRepo,
            dispatchers = testDispatchers,
            onJobsQueued = { queuedJobs.addAll(it) }
        )

        vm.onEvent(VideoSplitterUiEvent.PickSourceVideo("content://media/video/1"))
        advanceUntilIdle()
        assertEquals(3, vm.uiState.value.segments.size)
        assertTrue(vm.uiState.value.segments.all { it.cover.hasImage && !it.cover.isCustomCover })

        vm.onEvent(VideoSplitterUiEvent.AdjustSegmentDuration(-15_000L))
        advanceUntilIdle()
        assertTrue(vm.uiState.value.segments.size > 3)
        assertTrue(vm.uiState.value.segments.all { it.cover.hasImage && !it.cover.isCustomCover })

        vm.onEvent(VideoSplitterUiEvent.RequestBatchExport)
        advanceUntilIdle()
        assertEquals(vm.uiState.value.segments.size, queuedJobs.size)
        assertTrue(queuedJobs.all { it.cover.hasImage && !it.cover.isCustomCover })
    }

    private class FakeSplitMediaRepo(
        private val embedModeProvider: () -> VideoCoverEmbedMode
    ) : com.nexo.tool.core.mediaandroid.MediaPipelineRepository {
        override suspend fun inspectMedia(uriString: String) = Result.success(
            MediaSourceInfo(
                uriString = uriString,
                displayName = "sample.mp4",
                durationMs = 180_000L,
                sizeBytes = 10_000_000L,
                width = 1920,
                height = 1080
            )
        )

        override suspend fun extractEmbeddedCover(uriString: String, cacheKey: String): String? = null
        override suspend fun extractVideoFrame(uriString: String, timeUs: Long, fileName: String): String =
            "file:///cache/$fileName"

        override suspend fun cachePickedCoverImage(uriString: String, cacheKey: String): String =
            "file:///cache/$cacheKey.jpg"

        override suspend fun loadWaveformPeaks(sourceFileName: String, buckets: Int, sourceUriString: String?) = emptyList<Float>()

        override suspend fun buildVideoBatchJobs(
            baseFileName: String,
            segments: List<VideoSegment>,
            sourceUriString: String?,
            frameAccurate: Boolean,
            fadeOutToBlackMs: Long,
            episodeBadge: EpisodeBadgeConfig?,
            totalSegments: Int
        ): List<ExportJob> = segments.map { seg ->
            ExportJob(
                id = "job_${seg.index}",
                fileName = "${baseFileName}_part0${seg.index}.mp4",
                pairedCoverName = null,
                mediaType = ExportMediaType.VIDEO_PART,
                status = ExportJobStatus.QUEUED,
                progressPercent = 0,
                cover = seg.cover,
                sourceUriString = sourceUriString,
                exportStartMs = seg.exportStartMs,
                exportEndMs = seg.exportEndMs,
                frameAccurate = frameAccurate,
                fadeOutToBlackMs = fadeOutToBlackMs,
                videoCoverEmbedMode = embedModeProvider()
            )
        }

        override suspend fun buildAudioExportJob(plan: AudioTrimPlan): ExportJob = error("unused")
        override suspend fun buildMergeJob(plan: MergePlan): ExportJob = error("unused")
        override suspend fun buildCompressJob(plan: VideoCompressPlan): ExportJob = error("unused")
        override fun processJobProgress(job: ExportJob): Flow<ExportJob> = emptyFlow()
    }

    private fun box(type: String, payload: ByteArray): ByteArray {
        val total = 8 + payload.size
        return ByteArrayOutputStream(total).apply {
            writeInt32(total)
            write(type.toByteArray(StandardCharsets.ISO_8859_1))
            write(payload)
        }.toByteArray()
    }

    private fun fullBox(type: String, payload: ByteArray): ByteArray {
        val total = 12 + payload.size
        return ByteArrayOutputStream(total).apply {
            writeInt32(total)
            write(type.toByteArray(StandardCharsets.ISO_8859_1))
            writeInt32(0)
            write(payload)
        }.toByteArray()
    }

    private fun buildStcoPayload(chunkOffset: Int): ByteArray =
        ByteArrayOutputStream(8).apply {
            writeInt32(1)
            writeInt32(chunkOffset)
        }.toByteArray()

    private fun ByteArrayOutputStream.writeInt32(v: Int) {
        write((v ushr 24) and 0xFF)
        write((v ushr 16) and 0xFF)
        write((v ushr 8) and 0xFF)
        write(v and 0xFF)
    }

    private fun findTagOffset(bytes: ByteArray, tag: String): Int {
        val t = tag.toByteArray(StandardCharsets.ISO_8859_1)
        for (i in 0..(bytes.size - 4)) {
            if (bytes[i] == t[0] && bytes[i + 1] == t[1] && bytes[i + 2] == t[2] && bytes[i + 3] == t[3]) {
                return i
            }
        }
        error("Tag $tag not found")
    }

    private fun readInt32(buf: ByteArray, offset: Int): Int =
        ((buf[offset].toInt() and 0xFF) shl 24) or
            ((buf[offset + 1].toInt() and 0xFF) shl 16) or
            ((buf[offset + 2].toInt() and 0xFF) shl 8) or
            (buf[offset + 3].toInt() and 0xFF)
}
