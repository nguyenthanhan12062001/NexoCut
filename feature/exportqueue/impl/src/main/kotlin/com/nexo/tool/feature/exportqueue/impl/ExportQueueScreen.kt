package com.nexo.tool.feature.exportqueue.impl

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import com.nexo.tool.feature.exportqueue.api.ExportQueueUiEvent
import com.nexo.tool.feature.exportqueue.api.ExportQueueUiState
import com.nexo.tool.feature.exportqueue.impl.components.OutputPreviewDialog

@Composable
fun ExportQueueScreen(
    state: ExportQueueUiState,
    onEvent: (ExportQueueUiEvent) -> Unit,
    modifier: Modifier = Modifier
) {
    var previewJob by remember { mutableStateOf<ExportJob?>(null) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag("export_queue_screen")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = stringResource(R.string.queue_title),
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground
            )
            IconButton(
                onClick = { onEvent(ExportQueueUiEvent.ClearCompleted) },
                modifier = Modifier.testTag("queue_clear_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = stringResource(R.string.action_clear_queue),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        if (state.jobs.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = stringResource(R.string.queue_empty_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.queue_empty_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(state.jobs, key = { it.id }) { job ->
                    QueueJobCard(
                        job = job,
                        onToggle = { onEvent(ExportQueueUiEvent.TogglePauseResume(job.id)) },
                        onPlayOutput = { previewJob = job }
                    )
                }
            }
        }

        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant,
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = stringResource(R.string.queue_summary, state.totalCount, state.runningCount, state.completedCount),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onBackground
                )
            }
        }
    }

    previewJob?.let { job ->
        OutputPreviewDialog(
            job = job,
            onDismiss = { previewJob = null }
        )
    }
}

@Composable
private fun QueueJobCard(
    job: ExportJob,
    onToggle: () -> Unit,
    onPlayOutput: () -> Unit
) {
    val isVideo = job.mediaType == ExportMediaType.VIDEO_PART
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
                job.status == ExportJobStatus.COMPLETED -> {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = stringResource(R.string.queue_status_completed),
                        tint = StatusSuccess,
                        modifier = Modifier.padding(12.dp).size(22.dp)
                    )
                }
                job.status == ExportJobStatus.FAILED -> {
                    Icon(
                        imageVector = Icons.Rounded.ErrorOutline,
                        contentDescription = stringResource(R.string.queue_status_failed),
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(12.dp).size(22.dp)
                    )
                }
                job.status != ExportJobStatus.CANCELLED -> {
                    IconButton(onClick = onToggle) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceVariant),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (job.status == ExportJobStatus.RUNNING) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = stringResource(R.string.cd_job_action),
                                tint = MaterialTheme.colorScheme.onBackground,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
