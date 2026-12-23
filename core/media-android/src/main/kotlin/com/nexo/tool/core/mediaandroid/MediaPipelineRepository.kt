package com.nexo.tool.core.mediaandroid

import android.content.Context
import com.nexo.tool.core.common.DispatcherProvider
import com.nexo.tool.core.model.AudioTrimPlan
import com.nexo.tool.core.model.CoverRef
import com.nexo.tool.core.model.CoverSourceKind
import com.nexo.tool.core.model.EpisodeBadgeConfig
import com.nexo.tool.core.model.EpisodeBadgeJobSpec
import com.nexo.tool.core.model.ExportJob
import com.nexo.tool.core.model.ExportJobStatus
import com.nexo.tool.core.model.ExportMediaType
import com.nexo.tool.core.model.MediaSourceInfo
import com.nexo.tool.core.model.MergeMediaKind
import com.nexo.tool.core.model.MergePlan
import com.nexo.tool.core.model.VideoCompressPlan
import com.nexo.tool.core.model.VideoCoverEmbedMode
import com.nexo.tool.core.model.VideoSegment
import com.nexo.tool.core.nativeengine.NexoCoreEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

/**
 * Android media processing boundary using ContentResolver, MediaMetadataRetriever,
 * MediaExtractor, MediaMuxer, and MediaCodec strictly off the Main thread.
 */
interface MediaPipelineRepository {
    suspend fun inspectMedia(uriString: String): Result<MediaSourceInfo>
    suspend fun extractEmbeddedCover(uriString: String, cacheKey: String): String?
    suspend fun extractVideoFrame(uriString: String, timeUs: Long, fileName: String): String?
    suspend fun extractVideoFramesBatch(
        uriString: String,
        requests: List<Triple<Int, Long, String>>,
        onFrameReady: (Int, String) -> Unit
    ) {
        for ((key, timeUs, fileName) in requests) {
            coroutineContext.ensureActive()
            val uri = extractVideoFrame(uriString, timeUs, fileName)
            if (uri != null) onFrameReady(key, uri)
        }
    }
    suspend fun cachePickedCoverImage(uriString: String, cacheKey: String): String? = null
    suspend fun cleanupCaches(): Int = 0
    suspend fun loadWaveformPeaks(
        sourceFileName: String,
        buckets: Int = 58,
        sourceUriString: String? = null
    ): List<Float>
    suspend fun buildVideoBatchJobs(
        baseFileName: String,
        segments: List<VideoSegment>,
        sourceUriString: String? = null,
        frameAccurate: Boolean = false,
        fadeOutToBlackMs: Long = 0L,
        episodeBadge: EpisodeBadgeConfig? = null,
        totalSegments: Int = segments.size
    ): List<ExportJob>
    suspend fun buildAudioExportJob(plan: AudioTrimPlan): ExportJob
    suspend fun buildMergeJob(plan: MergePlan): ExportJob
    suspend fun buildCompressJob(plan: VideoCompressPlan): ExportJob
    fun processJobProgress(job: ExportJob): Flow<ExportJob>
}

class DefaultMediaPipelineRepository(
    private val coreEngine: NexoCoreEngine,
    private val dispatchers: DispatcherProvider,
    private val appContext: Context? = null,
    private val outputTreeUriProvider: () -> String? = { null },
    private val videoCoverEmbedModeProvider: () -> VideoCoverEmbedMode = { VideoCoverEmbedMode.MP4_METADATA_ATOM }
) : MediaPipelineRepository {

    override suspend fun inspectMedia(uriString: String): Result<MediaSourceInfo> =
        withContext(dispatchers.io) {
            val ctx = appContext ?: return@withContext Result.failure(
                IllegalStateException("Android Context is required to inspect media files")
            )
            RealMediaInspector.inspectMedia(ctx, uriString)
        }

    override suspend fun extractEmbeddedCover(uriString: String, cacheKey: String): String? =
        withContext(dispatchers.io) {
            val ctx = appContext ?: return@withContext null
            RealMediaInspector.extractEmbeddedCoverToCache(ctx, uriString, cacheKey)
        }

    override suspend fun extractVideoFrame(uriString: String, timeUs: Long, fileName: String): String? =
        withContext(dispatchers.io) {
            val ctx = appContext ?: return@withContext null
            RealMediaInspector.extractVideoFrameToCache(ctx, uriString, timeUs, fileName)
        }

    override suspend fun extractVideoFramesBatch(
        uriString: String,
        requests: List<Triple<Int, Long, String>>,
        onFrameReady: (Int, String) -> Unit
    ) = withContext(dispatchers.io) {
        val ctx = appContext ?: return@withContext
        val mapped = requests.map { (k, t, name) -> RealMediaInspector.FrameRequest(k, t, name) }
        RealMediaInspector.extractVideoFramesBatch(
            context = ctx,
            uriString = uriString,
            requests = mapped,
            checkCancelled = { coroutineContext.ensureActive() },
            onFrameReady = onFrameReady
        )
    }

    override suspend fun cachePickedCoverImage(uriString: String, cacheKey: String): String? =
        withContext(dispatchers.io) {
            val ctx = appContext ?: return@withContext null
            RealMediaInspector.cachePickedCoverImage(ctx, uriString, cacheKey)
        }

    override suspend fun cleanupCaches(): Int =
        withContext(dispatchers.io) {
            val ctx = appContext ?: return@withContext 0
            MediaIoHelpers.cleanupStaleCacheDirs(ctx.cacheDir)
        }

    override suspend fun loadWaveformPeaks(
        sourceFileName: String,
        buckets: Int,
        sourceUriString: String?
    ): List<Float> = withContext(dispatchers.io) {
        val ctx = appContext
        if (ctx != null && !sourceUriString.isNullOrBlank()) {
            RealMediaInspector.extractWaveformPeaks(ctx, sourceUriString, buckets)
                .getOrNull()
                ?.takeIf { it.isNotEmpty() }
                ?.let { return@withContext it }
        }
        emptyList()
    }

    override suspend fun buildVideoBatchJobs(
        baseFileName: String,
        segments: List<VideoSegment>,
        sourceUriString: String?,
        frameAccurate: Boolean,
        fadeOutToBlackMs: Long,
        episodeBadge: EpisodeBadgeConfig?,
        totalSegments: Int
    ): List<ExportJob> = withContext(dispatchers.default) {
        val embedMode = videoCoverEmbedModeProvider()
        val safeTotal = totalSegments.coerceAtLeast(segments.size).coerceAtLeast(1)
        segments.map { seg ->
            val pair = coreEngine.buildSegmentArtifactNames(baseFileName, seg.index, "mp4", "jpg")
            val badgeSpec = episodeBadge?.takeIf { it.enabled }?.let {
                EpisodeBadgeJobSpec(config = it, segmentIndex = seg.index, totalSegments = safeTotal)
            }
            ExportJob(
                id = "vid_${baseFileName}_${seg.index}_${System.nanoTime()}",
                fileName = pair.mediaFileName,
                pairedCoverName = if (badgeSpec?.config?.saveSeparateJpg == true) pair.coverFileName else null,
                mediaType = ExportMediaType.VIDEO_PART,
                status = ExportJobStatus.QUEUED,
                progressPercent = 0,
                cover = seg.cover,
                sourceUriString = sourceUriString,
                exportStartMs = seg.exportStartMs,
                exportEndMs = seg.exportEndMs,
                frameAccurate = frameAccurate,
                fadeOutToBlackMs = fadeOutToBlackMs.coerceAtLeast(0L),
                videoCoverEmbedMode = embedMode,
                episodeBadge = badgeSpec
            )
        }
    }

    override suspend fun buildAudioExportJob(plan: AudioTrimPlan): ExportJob =
        withContext(dispatchers.default) {
            val usesDsp = plan.fadeInMs > 0L || plan.fadeOutMs > 0L || plan.normalizeAudio
            val isMp3 = plan.sourceFileName.lowercase().endsWith(".mp3")
            val ext = if (!usesDsp && isMp3) "mp3" else "m4a"
            val stem = plan.sourceFileName.substringBeforeLast('.').ifBlank { "audio_edit" }
            val safeId3 = plan.id3
            ExportJob(
                id = "aud_${stem}_${System.nanoTime()}",
                fileName = "${stem}_export.$ext",
                pairedCoverName = if (ext == "mp3") null else "${stem}_cover.jpg",
                mediaType = ExportMediaType.AUDIO_TRACK,
                status = ExportJobStatus.QUEUED,
                progressPercent = 0,
                cover = safeId3.cover,
                sourceUriString = plan.sourceUriString,
                exportStartMs = plan.trimStartMs,
                exportEndMs = plan.trimEndMs,
                audioTrimPlan = plan.copy(id3 = safeId3)
            )
        }

    override suspend fun buildMergeJob(plan: MergePlan): ExportJob =
        withContext(dispatchers.default) {
            val isAudio = plan.mediaKind == MergeMediaKind.AUDIO
            val allMp3 = isAudio && plan.items.all {
                it.mimeType.lowercase().contains("mpeg") || it.displayName.lowercase().endsWith(".mp3")
            }
            val ext = when {
                allMp3 -> "mp3"
                isAudio -> "m4a"
                else -> "mp4"
            }
            val stem = plan.outputBaseName.trim().ifBlank { if (isAudio) "merged_audio" else "merged_video" }
            ExportJob(
                id = "mrg_${stem}_${System.nanoTime()}",
                fileName = "$stem.$ext",
                mediaType = ExportMediaType.MERGE_MEDIA,
                status = ExportJobStatus.QUEUED,
                progressPercent = 0,
                cover = plan.items.firstOrNull()?.cover ?: CoverRef(),
                sourceUriString = plan.items.firstOrNull()?.uriString,
                mergePlan = plan
            )
        }

    override suspend fun buildCompressJob(plan: VideoCompressPlan): ExportJob =
        withContext(dispatchers.default) {
            val stem = plan.outputBaseName.trim().ifBlank { "compressed_video" }
            ExportJob(
                id = "cmp_${stem}_${System.nanoTime()}",
                fileName = "$stem.mp4",
                mediaType = ExportMediaType.COMPRESS_VIDEO,
                status = ExportJobStatus.QUEUED,
                progressPercent = 0,
                cover = plan.cover,
                sourceUriString = plan.sourceUriString,
                compressPlan = plan
            )
        }

    override fun processJobProgress(job: ExportJob): Flow<ExportJob> {
        val ctx = appContext
        if (ctx == null || job.sourceUriString.isNullOrBlank()) {
            return flow {
                emit(
                    job.copy(
                        status = ExportJobStatus.FAILED,
                        progressPercent = 0,
                        errorMessage = "No media file selected. Pick a real video or audio file first."
                    )
                )
            }
        }

        return callbackFlow {
            trySend(job.copy(status = ExportJobStatus.RUNNING, progressPercent = 5, errorMessage = null))
            val workJob = launch(MediaIoHelpers.exportDispatcher) {
                val checkCancelled = { coroutineContext.ensureActive() }
                val customTreeUri = outputTreeUriProvider()
                try {
                    val result = when (job.mediaType) {
                        ExportMediaType.VIDEO_PART -> RealMediaExporter.exportVideoSegment(
                            context = ctx,
                            coreEngine = coreEngine,
                            job = job,
                            customOutputTreeUri = customTreeUri,
                            checkCancelled = checkCancelled
                        ) { pct ->
                            trySend(job.copy(status = ExportJobStatus.RUNNING, progressPercent = pct))
                        }
                        ExportMediaType.AUDIO_TRACK -> {
                            val plan = job.audioTrimPlan
                            if (plan == null) {
                                Result.failure(IllegalStateException("Missing audio trim plan"))
                            } else {
                                RealMediaExporter.exportAudioTrack(
                                    context = ctx,
                                    coreEngine = coreEngine,
                                    job = job,
                                    plan = plan,
                                    customOutputTreeUri = customTreeUri,
                                    checkCancelled = checkCancelled
                                ) { pct ->
                                    trySend(job.copy(status = ExportJobStatus.RUNNING, progressPercent = pct))
                                }
                            }
                        }
                        ExportMediaType.MERGE_MEDIA -> {
                            val plan = job.mergePlan
                            if (plan == null) {
                                Result.failure(IllegalStateException("Missing merge plan"))
                            } else {
                                RealMediaMerger.mergeMedia(
                                    context = ctx,
                                    job = job,
                                    plan = plan,
                                    customOutputTreeUri = customTreeUri,
                                    checkCancelled = checkCancelled
                                ) { pct ->
                                    trySend(job.copy(status = ExportJobStatus.RUNNING, progressPercent = pct))
                                }
                            }
                        }
                        ExportMediaType.COMPRESS_VIDEO -> {
                            val plan = job.compressPlan
                            if (plan == null) {
                                Result.failure(IllegalStateException("Missing video compress plan"))
                            } else {
                                RealVideoCompressor.compressVideo(
                                    context = ctx,
                                    job = job,
                                    plan = plan,
                                    customOutputTreeUri = customTreeUri,
                                    checkCancelled = checkCancelled
                                ) { pct ->
                                    trySend(job.copy(status = ExportJobStatus.RUNNING, progressPercent = pct))
                                }
                            }
                        }
                    }
                    result.fold(
                        onSuccess = { exported ->
                            trySend(
                                job.copy(
                                    status = ExportJobStatus.COMPLETED,
                                    progressPercent = 100,
                                    fileName = exported.displayName,
                                    outputPath = exported.location,
                                    errorMessage = null
                                )
                            )
                        },
                        onFailure = { err ->
                            if (err is CancellationException) throw err
                            trySend(
                                job.copy(
                                    status = ExportJobStatus.FAILED,
                                    errorMessage = err.message ?: "Export failed"
                                )
                            )
                        }
                    )
                    close()
                } catch (ce: CancellationException) {
                    close()
                    throw ce
                }
            }
            awaitClose { workJob.cancel() }
        }.flowOn(dispatchers.io)
    }
}
