package com.nexo.tool.core.mediaandroid

import com.nexo.tool.core.common.DispatcherProvider
import com.nexo.tool.core.model.AudioTrimPlan
import com.nexo.tool.core.model.CoverRef
import com.nexo.tool.core.model.CoverSourceKind
import com.nexo.tool.core.model.ExportJob
import com.nexo.tool.core.model.ExportJobStatus
import com.nexo.tool.core.model.ExportMediaType
import com.nexo.tool.core.model.VideoSegment
import com.nexo.tool.core.nativeengine.NexoCoreEngine
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext

/**
 * Android media processing boundary (where MediaExtractor/MediaMuxer/MediaCodec
 * integrate on-device off the Main thread). Uses background Dispatchers strictly.
 */
interface MediaPipelineRepository {
    suspend fun loadWaveformPeaks(sourceFileName: String, buckets: Int = 64): List<Float>
    suspend fun buildVideoBatchJobs(baseFileName: String, segments: List<VideoSegment>): List<ExportJob>
    suspend fun buildAudioExportJob(plan: AudioTrimPlan): ExportJob
    fun processJobProgress(job: ExportJob): Flow<ExportJob>
}

class DefaultMediaPipelineRepository(
    private val coreEngine: NexoCoreEngine,
    private val dispatchers: DispatcherProvider
) : MediaPipelineRepository {

    override suspend fun loadWaveformPeaks(sourceFileName: String, buckets: Int): List<Float> =
        withContext(dispatchers.default) {
            val seed = sourceFileName.hashCode().toLong()
            List(buckets.coerceAtLeast(16)) { index ->
                val phase = (index * 0.43) + ((seed and 0xFF) * 0.01)
                val envelope = 0.25f + 0.72f * kotlin.math.abs(kotlin.math.sin(phase)).toFloat()
                val harmonic = 0.15f * kotlin.math.cos(index * 1.17).toFloat()
                (envelope + harmonic).coerceIn(0.14f, 1.0f)
            }
        }

    override suspend fun buildVideoBatchJobs(
        baseFileName: String,
        segments: List<VideoSegment>
    ): List<ExportJob> = withContext(dispatchers.default) {
        segments.map { seg ->
            val pair = coreEngine.buildSegmentArtifactNames(baseFileName, seg.index, "mp4", "jpg")
            ExportJob(
                id = "vid_${baseFileName}_${seg.index}_${System.nanoTime()}",
                fileName = pair.mediaFileName,
                pairedCoverName = pair.coverFileName,
                mediaType = ExportMediaType.VIDEO_PART,
                status = ExportJobStatus.QUEUED,
                progressPercent = 0,
                cover = seg.cover
            )
        }
    }

    override suspend fun buildAudioExportJob(plan: AudioTrimPlan): ExportJob =
        withContext(dispatchers.default) {
            val ext = plan.outputFormat.extension
            val stem = plan.sourceFileName.substringBeforeLast('.').ifBlank { "audio_edit" }
            val safeId3 = plan.id3.copy(
                cover = if (plan.id3.cover.hasImage) plan.id3.cover else CoverRef(CoverSourceKind.SAMPLE_CAT)
            )
            ExportJob(
                id = "aud_${stem}_${System.nanoTime()}",
                fileName = "${stem}_export.$ext",
                pairedCoverName = if (ext == "mp3") null else "${stem}_cover.jpg",
                mediaType = ExportMediaType.AUDIO_TRACK,
                status = ExportJobStatus.QUEUED,
                progressPercent = 0,
                cover = safeId3.cover
            )
        }

    override fun processJobProgress(job: ExportJob): Flow<ExportJob> = flow {
        emit(job.copy(status = ExportJobStatus.RUNNING, progressPercent = 10))
        val steps = listOf(28, 48, 68, 86, 100)
        for (pct in steps) {
            delay(450L)
            val status = if (pct >= 100) ExportJobStatus.COMPLETED else ExportJobStatus.RUNNING
            emit(job.copy(status = status, progressPercent = pct))
        }
    }.flowOn(dispatchers.io)
}
