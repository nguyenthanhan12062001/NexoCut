package com.nexo.tool

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.nexo.tool.app.ExportQueueStore
import com.nexo.tool.app.RecentProjectsStore
import com.nexo.tool.core.common.DispatcherProvider
import com.nexo.tool.core.mediaandroid.MediaPipelineRepository
import com.nexo.tool.core.model.AudioTrimPlan
import com.nexo.tool.core.model.CoverRef
import com.nexo.tool.core.model.CoverSourceKind
import com.nexo.tool.core.model.EpisodeBadgeConfig
import com.nexo.tool.core.model.ExportJob
import com.nexo.tool.core.model.ExportJobStatus
import com.nexo.tool.core.model.ExportMediaType
import com.nexo.tool.core.model.MediaSourceInfo
import com.nexo.tool.core.model.MergePlan
import com.nexo.tool.core.model.RecentProject
import com.nexo.tool.core.model.VideoCompressPlan
import com.nexo.tool.core.model.VideoSegment
import com.nexo.tool.core.nativeengine.ReferenceCoreEngine
import com.nexo.tool.feature.exportqueue.api.ExportQueueUiEvent
import com.nexo.tool.feature.exportqueue.impl.ExportQueueViewModel
import com.nexo.tool.feature.videosplitter.api.VideoSplitterUiEvent
import com.nexo.tool.feature.videosplitter.impl.VideoSplitterViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AuditFeaturesAndStoresTest {

    private val testDispatcher = StandardTestDispatcher()
    private val engine = ReferenceCoreEngine()
    private lateinit var context: Context

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        context = ApplicationProvider.getApplicationContext()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `splitter handles 100 segments with single sequential batch call and reuses cached thumbnails`() = runTest(testDispatcher) {
        var batchCalls = 0
        var lastBatchSize = 0
        var singleExtractCalls = 0
        val repo = object : BaseFakeRepo() {
            override suspend fun inspectMedia(uriString: String) = Result.success(
                MediaSourceInfo(uriString, "long.mp4", durationMs = 2_000_000L, sizeBytes = 50_000_000L, width = 1920, height = 1080)
            )
            override suspend fun extractVideoFrame(uriString: String, timeUs: Long, fileName: String): String {
                singleExtractCalls++
                return "file:///cache/$fileName"
            }
            override suspend fun extractVideoFramesBatch(
                uriString: String,
                requests: List<Triple<Int, Long, String>>,
                onFrameReady: (segmentIndex: Int, thumbUri: String) -> Unit
            ) {
                batchCalls++
                lastBatchSize = requests.size
                requests.forEach { (idx, _, name) -> onFrameReady(idx, "file:///cache/$name") }
            }
        }
        val vm = VideoSplitterViewModel(engine, repo, testDispatchers())
        vm.onEvent(VideoSplitterUiEvent.PickSourceVideo("content://video/long"))
        advanceUntilIdle()

        batchCalls = 0
        vm.onEvent(VideoSplitterUiEvent.SplitByParts(100))
        advanceUntilIdle()
        assertEquals(100, vm.uiState.value.segments.size)
        assertEquals(1, batchCalls)
        assertTrue("Expected uncached subset to be extracted, got $lastBatchSize", lastBatchSize in 1..99)
        assertTrue(vm.uiState.value.segments.all { it.cover.hasImage })
        assertEquals(0, singleExtractCalls)
    }

    @Test
    fun `splitter preserves timestamp-anchored cover across custom cuts, supports undo redo and selection filtering`() = runTest(testDispatcher) {
        val queued = mutableListOf<ExportJob>()
        val repo = BaseFakeRepo()
        val vm = VideoSplitterViewModel(engine, repo, testDispatchers(), onJobsQueued = { queued.addAll(it) })

        vm.onEvent(VideoSplitterUiEvent.PickSourceVideo("content://video/1"))
        advanceUntilIdle()

        vm.onEvent(VideoSplitterUiEvent.AddCustomCutAt(60_000L))
        advanceUntilIdle()
        assertEquals(2, vm.uiState.value.segments.size)

        vm.onEvent(
            VideoSplitterUiEvent.UpdateSegmentCover(
                segmentIndex = 2,
                cover = CoverRef(CoverSourceKind.URI, "content://cover/second", isCustomCover = true)
            )
        )
        advanceUntilIdle()

        // Insert a cut before 60s -> original segment 2 shifts to index 3, cover must follow 60s anchor
        vm.onEvent(VideoSplitterUiEvent.AddCustomCutAt(30_000L))
        advanceUntilIdle()
        assertEquals(3, vm.uiState.value.segments.size)
        assertFalse(vm.uiState.value.segments[1].cover.isCustomCover)
        assertTrue(vm.uiState.value.segments[2].cover.isCustomCover)

        assertTrue(vm.uiState.value.canUndoCuts)
        vm.onEvent(VideoSplitterUiEvent.UndoCustomCut)
        advanceUntilIdle()
        assertEquals(2, vm.uiState.value.segments.size)
        assertTrue(vm.uiState.value.segments[1].cover.isCustomCover)
        assertTrue(vm.uiState.value.canRedoCuts)

        vm.onEvent(VideoSplitterUiEvent.RedoCustomCut)
        advanceUntilIdle()
        assertEquals(3, vm.uiState.value.segments.size)

        vm.onEvent(VideoSplitterUiEvent.ToggleSegmentSelected(1))
        assertEquals(2, vm.uiState.value.selectedSegmentCount)
        vm.onEvent(VideoSplitterUiEvent.RequestBatchExport)
        advanceUntilIdle()
        assertEquals(2, queued.size)
        assertEquals(listOf("p_part02.mp4", "p_part03.mp4"), queued.map { it.fileName })
    }

    @Test
    fun `export queue cancelJob awaits prior runner cancellation before starting next and cancelAll cancels everything`() = runTest(testDispatcher) {
        val events = mutableListOf<String>()
        var firstCleanupDone = false
        val repo = object : BaseFakeRepo() {
            override fun processJobProgress(job: ExportJob): Flow<ExportJob> = flow {
                events.add("start:${job.id}")
                emit(job.copy(status = ExportJobStatus.RUNNING, progressPercent = 25))
                try {
                    delay(500L)
                    emit(job.copy(status = ExportJobStatus.COMPLETED, progressPercent = 100, outputPath = "/tmp/${job.fileName}"))
                } catch (ce: CancellationException) {
                    withContext(NonCancellable) {
                        delay(100L)
                        firstCleanupDone = true
                        events.add("cleaned:${job.id}")
                    }
                    throw ce
                }
            }
        }
        val vm = ExportQueueViewModel(engine, repo)
        val j1 = sampleJob("j1", ExportJobStatus.QUEUED)
        val j2 = sampleJob("j2", ExportJobStatus.QUEUED)
        val j3 = sampleJob("j3", ExportJobStatus.QUEUED)
        vm.onEvent(ExportQueueUiEvent.EnqueueJobs(listOf(j3, j2, j1)))
        advanceTimeBy(100L)

        vm.onEvent(ExportQueueUiEvent.CancelJob("j1"))
        advanceTimeBy(50L)
        assertFalse(firstCleanupDone)
        assertFalse(events.contains("start:j2"))

        advanceTimeBy(120L)
        assertTrue(firstCleanupDone)
        assertTrue(events.contains("start:j2"))

        vm.onEvent(ExportQueueUiEvent.CancelAll)
        advanceUntilIdle()
        assertTrue(vm.uiState.value.jobs.all { it.status == ExportJobStatus.CANCELLED })
        assertFalse(vm.uiState.value.hasActiveOrQueued)
    }

    @Test
    fun `recent projects store enforces 50 item cap and supports deleteById`() {
        val store = RecentProjectsStore(context)
        store.clear()
        for (i in 1..60) {
            store.record(RecentProject(id = "r$i", fileName = "file_$i.mp4", subtitle = "sub", isAudio = false, sourceUriString = "u$i"))
        }
        val all = store.readAll()
        assertEquals(50, all.size)
        assertEquals("r60", all.first().id)

        val afterDelete = store.deleteById("r60")
        assertEquals(49, afterDelete.size)
        assertFalse(afterDelete.any { it.id == "r60" })
    }

    @Test
    fun `export queue store persists snapshot and normalizes running video jobs to queued on restore`() {
        val store = ExportQueueStore(context)
        store.save(
            listOf(
                sampleJob("run_v", ExportJobStatus.RUNNING, ExportMediaType.VIDEO_PART, fadeOutToBlackMs = 1_000L),
                sampleJob("run_a", ExportJobStatus.RUNNING, ExportMediaType.AUDIO_TRACK),
                sampleJob("done_a", ExportJobStatus.COMPLETED, ExportMediaType.AUDIO_TRACK, outputPath = "/tmp/a.m4a")
            )
        )
        val restored = store.restore()
        assertEquals(2, restored.size)
        val videoJob = restored.first { it.id == "run_v" }
        assertEquals(ExportJobStatus.QUEUED, videoJob.status)
        assertEquals(0, videoJob.progressPercent)
        assertEquals(1_000L, videoJob.fadeOutToBlackMs)
        assertEquals(ExportJobStatus.COMPLETED, restored.first { it.id == "done_a" }.status)
    }

    @Test
    fun `splitter mergeLastTwoSegments merges short tail into previous and supports undo`() = runTest(testDispatcher) {
        val repo = object : BaseFakeRepo() {
            override suspend fun inspectMedia(uriString: String) = Result.success(
                MediaSourceInfo(uriString, "tail.mp4", durationMs = 188_000L, sizeBytes = 9_000_000L, width = 1920, height = 1080)
            )
        }
        val vm = VideoSplitterViewModel(engine, repo, testDispatchers())
        vm.onEvent(VideoSplitterUiEvent.PickSourceVideo("content://video/tail"))
        advanceUntilIdle()
        assertEquals(4, vm.uiState.value.segments.size)
        assertEquals(8_000L, vm.uiState.value.segments.last().coreEndMs - vm.uiState.value.segments.last().coreStartMs)

        vm.onEvent(VideoSplitterUiEvent.MergeLastTwoSegments)
        advanceUntilIdle()
        assertEquals(3, vm.uiState.value.segments.size)
        assertEquals(188_000L, vm.uiState.value.segments.last().coreEndMs)
        assertEquals(120_000L, vm.uiState.value.segments.last().coreStartMs)
        assertTrue(vm.uiState.value.canUndoCuts)

        vm.onEvent(VideoSplitterUiEvent.UndoCustomCut)
        advanceUntilIdle()
        assertEquals(4, vm.uiState.value.segments.size)
        assertEquals(180_000L, vm.uiState.value.segments.last().coreStartMs)
    }

    @Test
    fun `splitter fadeOutToBlack enables re-encode and sets 1000ms on queued jobs`() = runTest(testDispatcher) {
        val queued = mutableListOf<ExportJob>()
        val repo = BaseFakeRepo()
        val vm = VideoSplitterViewModel(engine, repo, testDispatchers()) { queued.addAll(it) }
        vm.onEvent(VideoSplitterUiEvent.PickSourceVideo("content://video/fade"))
        advanceUntilIdle()
        vm.onEvent(VideoSplitterUiEvent.ToggleFadeOutToBlack(true))
        vm.onEvent(VideoSplitterUiEvent.RequestBatchExport)
        advanceUntilIdle()
        assertTrue(queued.isNotEmpty())
        assertTrue(queued.all { it.frameAccurate && it.fadeOutToBlackMs == 1_000L })
    }

    @Test
    fun `splitter clearCustomCovers clears batch and custom covers and restores first frame`() = runTest(testDispatcher) {
        val queued = mutableListOf<ExportJob>()
        val repo = BaseFakeRepo()
        val vm = VideoSplitterViewModel(engine, repo, testDispatchers()) { queued.addAll(it) }
        vm.onEvent(VideoSplitterUiEvent.PickSourceVideo("content://video/cover_clear"))
        advanceUntilIdle()
        val initialFirstFrame = vm.uiState.value.segments.first().cover.uriString
        assertTrue(!initialFirstFrame.isNullOrBlank())

        vm.onEvent(VideoSplitterUiEvent.ApplyBatchCover(CoverRef(CoverSourceKind.URI, "content://img/batch.jpg", isCustomCover = true)))
        advanceUntilIdle()
        assertTrue(vm.uiState.value.batchCover.isCustomCover)
        assertTrue(vm.uiState.value.segments.all { it.cover.isCustomCover })

        vm.onEvent(VideoSplitterUiEvent.ClearCustomCovers)
        advanceUntilIdle()
        assertFalse(vm.uiState.value.batchCover.hasImage)
        assertTrue(vm.uiState.value.segments.all { !it.cover.isCustomCover && it.cover.hasImage })
        assertEquals(initialFirstFrame, vm.uiState.value.segments.first().cover.uriString)

        vm.onEvent(VideoSplitterUiEvent.RequestBatchExport)
        advanceUntilIdle()
        assertTrue(queued.all { !it.cover.isCustomCover })
    }

    private fun testDispatchers() = object : DispatcherProvider {
        override val main = testDispatcher
        override val default = testDispatcher
        override val io = testDispatcher
    }

    private fun sampleJob(
        id: String,
        status: ExportJobStatus,
        mediaType: ExportMediaType = ExportMediaType.VIDEO_PART,
        outputPath: String? = null,
        fadeOutToBlackMs: Long = 0L
    ) = ExportJob(
        id = id,
        fileName = "$id.mp4",
        mediaType = mediaType,
        status = status,
        progressPercent = if (status == ExportJobStatus.RUNNING) 45 else 0,
        outputPath = outputPath,
        fadeOutToBlackMs = fadeOutToBlackMs
    )

    private open class BaseFakeRepo : MediaPipelineRepository {
        override suspend fun inspectMedia(uriString: String) = Result.success(
            MediaSourceInfo(uriString, "sample.mp4", durationMs = 120_000L, sizeBytes = 8_000_000L, width = 1920, height = 1080)
        )
        override suspend fun extractEmbeddedCover(uriString: String, cacheKey: String): String? = null
        override suspend fun extractVideoFrame(uriString: String, timeUs: Long, fileName: String): String = "file:///cache/$fileName"
        override suspend fun cachePickedCoverImage(uriString: String, cacheKey: String): String = "file:///cache/$cacheKey.jpg"
        override suspend fun loadWaveformPeaks(sourceFileName: String, buckets: Int, sourceUriString: String?) = emptyList<Float>()
        override suspend fun buildVideoBatchJobs(
            baseFileName: String,
            segments: List<VideoSegment>,
            sourceUriString: String?,
            frameAccurate: Boolean,
            fadeOutToBlackMs: Long,
            episodeBadge: EpisodeBadgeConfig?,
            totalSegments: Int
        ): List<ExportJob> = segments.map {
            ExportJob("job_${it.index}", "p_part0${it.index}.mp4", mediaType = ExportMediaType.VIDEO_PART, status = ExportJobStatus.QUEUED, progressPercent = 0, cover = it.cover, frameAccurate = frameAccurate, fadeOutToBlackMs = fadeOutToBlackMs)
        }
        override suspend fun buildAudioExportJob(plan: AudioTrimPlan): ExportJob = error("unused")
        override suspend fun buildMergeJob(plan: MergePlan): ExportJob = error("unused")
        override suspend fun buildCompressJob(plan: VideoCompressPlan): ExportJob = error("unused")
        override fun processJobProgress(job: ExportJob): Flow<ExportJob> = emptyFlow()
    }
}
