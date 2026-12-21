package com.nexo.tool.feature.exportqueue.impl.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nexo.tool.core.model.ExportJob
import com.nexo.tool.core.model.ExportJobStatus
import com.nexo.tool.core.model.ExportMediaType
import com.nexo.tool.core.ui.R
import com.nexo.tool.core.ui.components.CoverThumbnail
import com.nexo.tool.core.ui.theme.NexoTeal
import com.nexo.tool.core.ui.theme.NexoViolet
import com.nexo.tool.core.ui.theme.StatusSuccess

@Composable
internal fun QueueJobCard(
    job: ExportJob,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onPlayOutput: () -> Unit
) {
    val isVideo = job.mediaType == ExportMediaType.VIDEO_PART ||
        job.mediaType == ExportMediaType.COMPRESS_VIDEO ||
        (job.mediaType == ExportMediaType.MERGE_MEDIA && job.fileName.lowercase().endsWith(".mp4"))
    val accent = when {
        job.status == ExportJobStatus.FAILED -> MaterialTheme.colorScheme.error
        isVideo -> NexoViolet
        else -> NexoTeal
    }
    val statusLabel = when (job.status) {
        ExportJobStatus.QUEUED -> stringResource(R.string.queue_status_queued)
        ExportJobStatus.RUNNING -> stringResource(R.string.queue_status_running, job.progressPercent)
        ExportJobStatus.PAUSED -> stringResource(R.string.queue_status_paused, job.progressPercent)
        ExportJobStatus.COMPLETED -> stringResource(R.string.queue_status_completed)
        ExportJobStatus.FAILED -> stringResource(R.string.queue_status_failed)
        ExportJobStatus.CANCELLED -> stringResource(R.string.queue_status_cancelled)
    }
    val outputPath = job.outputPath
    val errorText = job.errorMessage
    val detailLine = when {
        job.status == ExportJobStatus.FAILED && !errorText.isNullOrBlank() -> "$statusLabel • $errorText"
        job.status == ExportJobStatus.COMPLETED && !outputPath.isNullOrBlank() -> {
            val savedName = if (outputPath.startsWith("content://")) job.fileName else outputPath.substringAfterLast('/')
            stringResource(R.string.queue_saved_to, savedName)
        }
        job.pairedCoverName != null -> "$statusLabel • + ${job.pairedCoverName}"
        else -> statusLabel
    }
    val detailColor = when (job.status) {
        ExportJobStatus.COMPLETED -> StatusSuccess
        ExportJobStatus.FAILED -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CoverThumbnail(
                cover = job.cover,
                contentDescription = job.fileName,
                isAudioFallback = !isVideo,
                fallbackMediaUriString = if (isVideo) (job.outputPath ?: job.sourceUriString) else null,
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(12.dp))
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = job.fileName,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = detailLine,
                    style = MaterialTheme.typography.bodySmall,
                    color = detailColor,
                    maxLines = if (job.status == ExportJobStatus.FAILED) 2 else 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { (job.progressPercent / 100f).coerceIn(0f, 1f) },
                    color = accent,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(4.dp))
                )
            }
            Spacer(modifier = Modifier.width(4.dp))
            when {
                job.status == ExportJobStatus.COMPLETED && !outputPath.isNullOrBlank() -> {
                    IconButton(
                        onClick = onPlayOutput,
                        modifier = Modifier.testTag("queue_play_output_button")
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.secondaryContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = stringResource(R.string.queue_play_output),
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
                job.status == ExportJobStatus.RUNNING || job.status == ExportJobStatus.QUEUED -> {
                    IconButton(
                        onClick = onCancel,
                        modifier = Modifier.testTag("queue_cancel_button")
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceVariant),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.queue_cancel_job),
                                tint = MaterialTheme.colorScheme.onBackground,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
                job.status == ExportJobStatus.FAILED || job.status == ExportJobStatus.CANCELLED -> {
                    IconButton(
                        onClick = onRetry,
                        modifier = Modifier.testTag("queue_retry_button")
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.errorContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = stringResource(R.string.queue_retry_job),
                                tint = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
