package com.nexo.tool

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.nexo.tool.app.ExportQueueStore
import com.nexo.tool.core.common.DispatcherProvider
import com.nexo.tool.core.mediaandroid.MediaPipelineRepository
import com.nexo.tool.core.mediaandroid.RealMediaExporter
import com.nexo.tool.core.model.AudioTrimPlan
import com.nexo.tool.core.model.EpisodeBadgeConfig
import com.nexo.tool.core.model.EpisodeBadgeFormat
import com.nexo.tool.core.model.EpisodeBadgeJobSpec
import com.nexo.tool.core.model.EpisodeBadgePosition
import com.nexo.tool.core.model.EpisodeBadgeSize
import com.nexo.tool.core.model.EpisodeBadgeTemplate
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class EpisodeBadgeTest {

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
    fun `resolveLabel formats all 8 formats and honors startNumber offset`() {
        val base = EpisodeBadgeConfig(
            enabled = true,
            template = EpisodeBadgeTemplate.STUDIO_GRADIENT,
            startNumber = 5
        )
        assertEquals("Tập 5", base.copy(format = EpisodeBadgeFormat.TAP_NUM).resolveLabel(1, 8).primaryText)
        assertEquals("Tập 06", base.copy(format = EpisodeBadgeFormat.TAP_PADDED).resolveLabel(2, 8).primaryText)
        assertEquals("PART 5", base.copy(format = EpisodeBadgeFormat.PART_NUM).resolveLabel(1, 8).primaryText)
        assertEquals("PART 07", base.copy(format = EpisodeBadgeFormat.PART_PADDED).resolveLabel(3, 8).primaryText)
        assertEquals("EP 5", base.copy(format = EpisodeBadgeFormat.EP_NUM).resolveLabel(1, 8).primaryText)
        assertEquals("#08", base.copy(format = EpisodeBadgeFormat.HASH_NUM).resolveLabel(4, 8).primaryText)
        assertEquals("05 / 12", base.copy(format = EpisodeBadgeFormat.FRACTION).resolveLabel(1, 8).primaryText)
        assertEquals("Chương 06", base.copy(format = EpisodeBadgeFormat.CUSTOM, customPrefix = "Chương").resolveLabel(2, 8).primaryText)
        assertEquals("Tập 05", base.copy(format = EpisodeBadgeFormat.CUSTOM, customPrefix = "  ").resolveLabel(1, 8).primaryText)
    }

    @Test
    fun `big poster and progress fraction populate secondaryText and progressRatio`() {
        val poster = EpisodeBadgeConfig(
            enabled = true,
            template = EpisodeBadgeTemplate.BIG_POSTER,
            format = EpisodeBadgeFormat.PART_PADDED,
            startNumber = 1
        ).resolveLabel(2, 4)
        assertEquals("02", poster.primaryText)
        assertEquals("PART", poster.secondaryText)
        assertEquals(0.5f, poster.progressRatio, 0.001f)

        val posterFraction = EpisodeBadgeConfig(
            enabled = true,
            template = EpisodeBadgeTemplate.BIG_POSTER,
            format = EpisodeBadgeFormat.FRACTION,
            startNumber = 1
        ).resolveLabel(3, 6)
        assertEquals("03/06", posterFraction.primaryText)
        assertEquals(0.5f, posterFraction.progressRatio, 0.001f)

        val progress = EpisodeBadgeConfig(
            enabled = true,
            template = EpisodeBadgeTemplate.PROGRESS_FRACTION,
            format = EpisodeBadgeFormat.TAP_PADDED,
            startNumber = 1
        ).resolveLabel(3, 4)
        assertEquals("Tập 03", progress.primaryText)
        assertEquals("3/4", progress.secondaryText)
        assertEquals(0.75f, progress.progressRatio, 0.001f)
    }

    @Test
    fun `all 10 templates have unique storageKeys and support custom color overrides`() {
        val templates = EpisodeBadgeTemplate.entries
        assertEquals(10, templates.size)
        assertEquals(10, templates.map { it.storageKey }.toSet().size)
        templates.forEach { tpl ->
            assertEquals(tpl, EpisodeBadgeTemplate.fromStorageKey(tpl.storageKey))
            val defaultCfg = EpisodeBadgeConfig(template = tpl)
            assertEquals(tpl.defaultBgArgb, defaultCfg.resolvedBgArgb)
            assertEquals(tpl.defaultTextArgb, defaultCfg.resolvedTextArgb)

            val customCfg = defaultCfg.copy(bgColorArgb = 0xFF123456.toInt(), textColorArgb = 0xFFFACC15.toInt())
            assertEquals(0xFF123456.toInt(), customCfg.resolvedBgArgb)
            assertEquals(0xFFFACC15.toInt(), customCfg.resolvedTextArgb)
        }
        assertEquals(EpisodeBadgeTemplate.STUDIO_GRADIENT, EpisodeBadgeTemplate.fromStorageKey("unknown"))
    }

    @Test
    fun `viewmodel preserves true segment index and totalSegments when middle segment deselected`() = runTest(testDispatcher) {
        val queued = mutableListOf<ExportJob>()
        val repo = FakeBadgeRepo()
        val dispatchers = object : DispatcherProvider {
            override val main = testDispatcher
            override val default = testDispatcher
            override val io = testDispatcher
        }
        val vm = VideoSplitterViewModel(engine, repo, dispatchers) { queued.addAll(it) }
        vm.onEvent(VideoSplitterUiEvent.PickSourceVideo("content://video/series"))
        advanceUntilIdle()
        assertEquals(3, vm.uiState.value.segments.size)

        vm.onEvent(VideoSplitterUiEvent.ToggleEpisodeBadge(true))
        val customConfig = vm.uiState.value.episodeBadgeConfig.copy(
            template = EpisodeBadgeTemplate.NEON_FRAME,
            position = EpisodeBadgePosition.BOTTOM_RIGHT,
            size = EpisodeBadgeSize.LARGE,
            format = EpisodeBadgeFormat.CUSTOM,
            customPrefix = "Season1",
            startNumber = 10,
            bgColorArgb = 0xFF0F172A.toInt(),
            textColorArgb = 0xFF2DD4BF.toInt(),
            saveSeparateJpg = true
        )
        vm.onEvent(VideoSplitterUiEvent.UpdateEpisodeBadgeConfig(customConfig))
        vm.onEvent(VideoSplitterUiEvent.ToggleSegmentSelected(2))
        vm.onEvent(VideoSplitterUiEvent.RequestBatchExport)
        advanceUntilIdle()

        assertEquals(2, queued.size)
        assertEquals(listOf(1, 3), queued.mapNotNull { it.episodeBadge?.segmentIndex })
        assertTrue(queued.all { it.episodeBadge?.totalSegments == 3 })
        assertEquals("Season1 10", queued[0].episodeBadge?.resolveLabel()?.primaryText)
        assertEquals("Season1 12", queued[1].episodeBadge?.resolveLabel()?.primaryText)
        assertEquals(listOf("series_part01_cover.jpg", "series_part03_cover.jpg"), queued.map { it.pairedCoverName })

        vm.onEvent(VideoSplitterUiEvent.ToggleEpisodeBadge(false))
        queued.clear()
        vm.onEvent(VideoSplitterUiEvent.RequestBatchExport)
        advanceUntilIdle()
        assertTrue(queued.all { it.episodeBadge == null && it.pairedCoverName == null })
    }

    @Test
    fun `export queue store round-trips episodeBadge including custom colors and saveSeparateJpg`() {
        val store = ExportQueueStore(context)
        val badgeSpec = EpisodeBadgeJobSpec(
            config = EpisodeBadgeConfig(
                enabled = true,
                template = EpisodeBadgeTemplate.DOUBLE_BORDER_STAMP,
                position = EpisodeBadgePosition.BOTTOM_LEFT,
                size = EpisodeBadgeSize.LARGE,
                format = EpisodeBadgeFormat.CUSTOM,
                customPrefix = "Chap",
                startNumber = 3,
                bgColorArgb = 0xFFEF4444.toInt(),
                textColorArgb = 0xFFFFFFFF.toInt(),
                saveSeparateJpg = true
            ),
            segmentIndex = 2,
            totalSegments = 7
        )
        val withBadge = ExportJob(
            id = "b1",
            fileName = "ep_02.mp4",
            pairedCoverName = "ep_02_cover.jpg",
            mediaType = ExportMediaType.VIDEO_PART,
            status = ExportJobStatus.QUEUED,
            progressPercent = 0,
            episodeBadge = badgeSpec
        )
        val withoutBadge = ExportJob(
            id = "b2",
            fileName = "ep_plain.mp4",
            mediaType = ExportMediaType.VIDEO_PART,
            status = ExportJobStatus.QUEUED,
            progressPercent = 0,
            episodeBadge = null
        )

        store.save(listOf(withBadge, withoutBadge))
        val restored = store.restore()
        assertEquals(2, restored.size)

        val rBadge = restored.first { it.id == "b1" }
        assertNotNull(rBadge.episodeBadge)
        assertEquals(badgeSpec, rBadge.episodeBadge)
        assertEquals("ep_02_cover.jpg", rBadge.pairedCoverName)
        assertEquals("Chap 04", rBadge.episodeBadge?.resolveLabel()?.primaryText)

        val rPlain = restored.first { it.id == "b2" }
        assertNull(rPlain.episodeBadge)
        assertFalse(rPlain.pairedCoverName != null)
    }

    @Test
    fun `shouldBurnIntroFrame defaults true when badge enabled even under metadata embed mode`() {
        val defaultBadge = EpisodeBadgeJobSpec(
            config = EpisodeBadgeConfig(enabled = true),
            segmentIndex = 1,
            totalSegments = 3
        )
        assertTrue(defaultBadge.config.burnIntoIntroFrame)
        assertTrue(RealMediaExporter.shouldBurnIntroFrame(VideoCoverEmbedMode.MP4_METADATA_ATOM, hasCustomCover = false, badgeSpec = defaultBadge))
        assertTrue(RealMediaExporter.shouldBurnIntroFrame(VideoCoverEmbedMode.MP4_METADATA_ATOM, hasCustomCover = true, badgeSpec = defaultBadge))

        val metadataOnlyBadge = defaultBadge.copy(config = defaultBadge.config.copy(burnIntoIntroFrame = false))
        assertFalse(RealMediaExporter.shouldBurnIntroFrame(VideoCoverEmbedMode.MP4_METADATA_ATOM, hasCustomCover = false, badgeSpec = metadataOnlyBadge))
        assertTrue(RealMediaExporter.shouldBurnIntroFrame(VideoCoverEmbedMode.VIDEO_INTRO_FRAME, hasCustomCover = false, badgeSpec = metadataOnlyBadge))

        val disabledBadge = defaultBadge.copy(config = defaultBadge.config.copy(enabled = false))
        assertFalse(RealMediaExporter.shouldBurnIntroFrame(VideoCoverEmbedMode.MP4_METADATA_ATOM, hasCustomCover = true, badgeSpec = disabledBadge))
        assertTrue(RealMediaExporter.shouldBurnIntroFrame(VideoCoverEmbedMode.VIDEO_INTRO_FRAME, hasCustomCover = true, badgeSpec = null))
    }

    @Test
    fun `export queue store persists burnIntoIntroFrame false accurately`() {
        val store = ExportQueueStore(context)
        val spec = EpisodeBadgeJobSpec(
            config = EpisodeBadgeConfig(enabled = true, burnIntoIntroFrame = false),
            segmentIndex = 1,
            totalSegments = 2
        )
        store.save(
            listOf(
                ExportJob(
                    id = "meta_only",
                    fileName = "meta_only.mp4",
                    mediaType = ExportMediaType.VIDEO_PART,
                    status = ExportJobStatus.QUEUED,
                    progressPercent = 0,
                    episodeBadge = spec
                )
            )
        )
        val restored = store.restore().single()
        assertFalse(restored.episodeBadge!!.config.burnIntoIntroFrame)
    }

    private class FakeBadgeRepo : MediaPipelineRepository {
        override suspend fun inspectMedia(uriString: String) = Result.success(
            MediaSourceInfo(uriString, "series.mp4", durationMs = 180_000L, sizeBytes = 10_000_000L, width = 1080, height = 1920)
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
        ): List<ExportJob> = segments.map { seg ->
            val file = "${baseFileName}_part0${seg.index}.mp4"
            val spec = episodeBadge?.takeIf { it.enabled }?.let { EpisodeBadgeJobSpec(it, seg.index, totalSegments) }
            val looseName = if (spec?.config?.saveSeparateJpg == true) "${file.substringBeforeLast('.')}_cover.jpg" else null
            ExportJob(
                id = "job_${seg.index}",
                fileName = file,
                pairedCoverName = looseName,
                mediaType = ExportMediaType.VIDEO_PART,
                status = ExportJobStatus.QUEUED,
                progressPercent = 0,
                cover = seg.cover,
                sourceUriString = sourceUriString,
                exportStartMs = seg.exportStartMs,
                exportEndMs = seg.exportEndMs,
                frameAccurate = frameAccurate,
                fadeOutToBlackMs = fadeOutToBlackMs,
                episodeBadge = spec
            )
        }
        override suspend fun buildAudioExportJob(plan: AudioTrimPlan): ExportJob = error("unused")
        override suspend fun buildMergeJob(plan: MergePlan): ExportJob = error("unused")
        override suspend fun buildCompressJob(plan: VideoCompressPlan): ExportJob = error("unused")
        override fun processJobProgress(job: ExportJob): Flow<ExportJob> = emptyFlow()
    }
}
