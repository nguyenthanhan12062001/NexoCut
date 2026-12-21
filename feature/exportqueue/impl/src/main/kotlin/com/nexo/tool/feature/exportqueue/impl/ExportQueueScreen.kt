package com.nexo.tool.feature.exportqueue.impl

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.MovieCreation
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.nexo.tool.core.ui.R
import com.nexo.tool.core.ui.components.NexoEmptyStateCard
import com.nexo.tool.core.ui.theme.NexoViolet
import com.nexo.tool.feature.exportqueue.api.ExportQueueUiEvent
import com.nexo.tool.feature.exportqueue.api.ExportQueueUiState
import com.nexo.tool.feature.exportqueue.impl.components.OutputPreviewDialog
import com.nexo.tool.feature.exportqueue.impl.components.QueueJobCard

@Composable
fun ExportQueueScreen(
    state: ExportQueueUiState,
    onEvent: (ExportQueueUiEvent) -> Unit,
    onOpenVideoSplitter: () -> Unit = {},
    onOpenAudioStudio: () -> Unit = {},
    onShareOutput: ((outputPath: String, fileName: String) -> Unit)? = null,
    onShareAllOutputs: ((outputPaths: List<String>) -> Unit)? = null,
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
            if (state.jobs.isNotEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (state.hasActiveOrQueued) {
                        TextButton(
                            onClick = { onEvent(ExportQueueUiEvent.CancelAll) },
                            modifier = Modifier.heightIn(min = 48.dp).testTag("queue_cancel_all_button")
                        ) {
                            Text(
                                text = stringResource(R.string.queue_cancel_all),
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
                    if (state.completedOutputPaths.size >= 2 && onShareAllOutputs != null) {
                        IconButton(
                            onClick = { onShareAllOutputs(state.completedOutputPaths) },
                            modifier = Modifier.testTag("queue_share_all_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Share,
                                contentDescription = stringResource(R.string.queue_share_all, state.completedOutputPaths.size),
                                tint = MaterialTheme.colorScheme.secondary
                            )
                        }
                    }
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
            }
        }

        if (state.jobs.isEmpty()) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                NexoEmptyStateCard(
                    icon = Icons.Rounded.Layers,
                    title = stringResource(R.string.queue_empty_title),
                    description = stringResource(R.string.queue_empty_body),
                    actionLabel = stringResource(R.string.queue_empty_cta_video),
                    actionIcon = Icons.Rounded.MovieCreation,
                    actionTestTag = "queue_empty_open_video",
                    onAction = onOpenVideoSplitter
                )
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedButton(
                    onClick = onOpenAudioStudio,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("queue_empty_open_audio")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.GraphicEq,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.queue_empty_cta_audio))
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
                        onCancel = { onEvent(ExportQueueUiEvent.CancelJob(job.id)) },
                        onRetry = { onEvent(ExportQueueUiEvent.RetryJob(job.id)) },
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
            Column(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.queue_summary, state.totalCount, state.runningCount, state.completedCount),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    state.estimatedRemainingSec?.let { sec ->
                        val etaText = if (sec >= 60) {
                            stringResource(R.string.queue_eta_minutes, sec / 60, sec % 60)
                        } else {
                            stringResource(R.string.queue_eta_seconds, sec)
                        }
                        Text(
                            text = etaText,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                if (state.jobs.isNotEmpty()) {
                    LinearProgressIndicator(
                        progress = { (state.overallProgressPercent / 100f).coerceIn(0f, 1f) },
                        color = NexoViolet,
                        trackColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(RoundedCornerShape(4.dp))
                    )
                }
            }
        }
    }

    previewJob?.let { job ->
        OutputPreviewDialog(
            job = job,
            onDismiss = { previewJob = null },
            onShare = onShareOutput
        )
    }
}
