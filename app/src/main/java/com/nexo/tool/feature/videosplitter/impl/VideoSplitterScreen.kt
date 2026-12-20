package com.nexo.tool.feature.videosplitter.impl

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Output
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.nexo.tool.core.common.TimeFormatter
import com.nexo.tool.core.model.CoverRef
import com.nexo.tool.core.model.CoverSourceKind
import com.nexo.tool.core.model.SplitMode
import com.nexo.tool.core.model.VideoSegment
import com.nexo.tool.core.ui.components.CoverThumbnail
import com.nexo.tool.core.ui.theme.NexoViolet
import com.nexo.tool.core.ui.theme.NexoVioletBright
import com.nexo.tool.core.ui.theme.NexoVioletDeep
import com.nexo.tool.core.ui.theme.StudioBorder
import com.nexo.tool.core.ui.theme.StudioSurface
import com.nexo.tool.core.ui.theme.StudioSurfaceElevated
import com.nexo.tool.feature.videosplitter.api.VideoSplitterUiEvent
import com.nexo.tool.feature.videosplitter.api.VideoSplitterUiState

@Composable
fun VideoSplitterScreen(
    state: VideoSplitterUiState,
    onEvent: (VideoSplitterUiEvent) -> Unit,
    onBack: () -> Unit,
    onShowHelp: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler { onBack() }

    var pendingCoverSegmentIndex by remember { mutableIntStateOf(-1) }
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null && pendingCoverSegmentIndex > 0) {
            onEvent(
                VideoSplitterUiEvent.UpdateSegmentCover(
                    segmentIndex = pendingCoverSegmentIndex,
                    cover = CoverRef(kind = CoverSourceKind.URI, uriString = uri.toString())
                )
            )
        }
        pendingCoverSegmentIndex = -1
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag("video_splitter_screen")
    ) {
        // Top App Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack, modifier = Modifier.testTag("splitter_back_button")) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(R.string.action_back),
                    tint = MaterialTheme.colorScheme.onBackground
                )
            }
            Text(
                text = stringResource(R.string.splitter_title),
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onShowHelp) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.HelpOutline,
                    contentDescription = stringResource(R.string.action_help),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                VideoPreviewCard(
                    playheadMs = state.playheadMs,
                    totalDurationMs = state.totalDurationMs,
                    isPlaying = state.isPlaying,
                    onTogglePlay = { onEvent(VideoSplitterUiEvent.TogglePlayPause) }
                )
            }

            item {
                OverlapTimelineStrip(
                    totalDurationMs = state.totalDurationMs,
                    overlapMs = state.overlapMs,
                    segments = state.segments
                )
            }

            item {
                SplitControlsRow(
                    state = state,
                    onEvent = onEvent
                )
            }

            if (state.splitMode == SplitMode.UNIFORM) {
                item {
                    UniformDurationStepperRow(
                        segmentDurationMs = state.segmentDurationMs,
                        overlapMs = state.overlapMs,
                        onDecrease = { onEvent(VideoSplitterUiEvent.AdjustSegmentDuration(-15_000L)) },
                        onIncrease = { onEvent(VideoSplitterUiEvent.AdjustSegmentDuration(15_000L)) }
                    )
                }
            }

            state.errorMessage?.let { err ->
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.error.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = err,
                            color = MaterialTheme.colorScheme.onBackground,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            }

            items(state.segments, key = { it.index }) { segment ->
                SegmentCard(
                    segment = segment,
                    onPickCover = {
                        pendingCoverSegmentIndex = segment.index
                        photoPickerLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    onEdit = {
                        onEvent(VideoSplitterUiEvent.AddCustomCutAt((segment.coreStartMs + segment.coreEndMs) / 2L))
                    }
                )
            }
        }

        // Sticky Batch Export CTA
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Button(
                onClick = { onEvent(VideoSplitterUiEvent.RequestBatchExport) },
                shape = RoundedCornerShape(18.dp),
                colors = ButtonDefaults.buttonColors(containerColor = NexoViolet),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .testTag("splitter_batch_export_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Output,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = "${stringResource(R.string.splitter_export_cta)} (${state.segments.size} Video + Ảnh bìa)",
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }
    }
}

@Composable
private fun VideoPreviewCard(
    playheadMs: Long,
    totalDurationMs: Long,
    isPlaying: Boolean,
    onTogglePlay: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onTogglePlay)
    ) {
        Image(
            painter = painterResource(id = R.drawable.sample_video_sunset),
            contentDescription = stringResource(R.string.cd_video_preview),
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f))
                    )
                )
        )
        Box(
            modifier = Modifier
                .size(58.dp)
                .align(Alignment.Center)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.55f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = stringResource(R.string.cd_play_pause),
                tint = Color.White,
                modifier = Modifier.size(34.dp)
            )
        }
        Text(
            text = "${TimeFormatter.formatMmSs(playheadMs)} / ${TimeFormatter.formatMmSs(totalDurationMs)}",
            style = MaterialTheme.typography.labelSmall,
            color = Color.White,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(horizontal = 12.dp, vertical = 10.dp)
                .background(Color.Black.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                .padding(horizontal = 8.dp, vertical = 4.dp)
        )
        Icon(
            imageVector = Icons.Rounded.Fullscreen,
            contentDescription = stringResource(R.string.cd_fullscreen),
            tint = Color.White,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(12.dp)
                .size(22.dp)
        )
    }
}

@Composable
private fun OverlapTimelineStrip(
    totalDurationMs: Long,
    overlapMs: Long,
    segments: List<VideoSegment>
) {
    val overlapSeconds = (overlapMs / 1000L).toInt()
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Surface(
                color = NexoViolet,
                shape = RoundedCornerShape(12.dp)
            ) {
                Text(
                    text = "Gối đầu ${overlapSeconds}s (Kiểu B)",
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                )
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(StudioSurface),
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            segments.forEachIndexed { idx, seg ->
                val weight = (seg.coreDurationMs.toFloat() / totalDurationMs.coerceAtLeast(1L)).coerceAtLeast(0.08f)
                Box(
                    modifier = Modifier
                        .weight(weight)
                        .fillMaxHeight()
                        .background(
                            if (idx % 2 == 0) NexoVioletDeep.copy(alpha = 0.55f)
                            else NexoViolet.copy(alpha = 0.45f)
                        )
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.sample_video_sunset),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        alpha = 0.55f,
                        modifier = Modifier.fillMaxSize()
                    )
                    if (seg.appliedOverlapMs > 0L) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .width(14.dp)
                                .align(Alignment.CenterStart)
                                .background(NexoVioletBright.copy(alpha = 0.72f))
                        )
                    }
                    Text(
                        text = "${seg.index}",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .background(Color.Black.copy(alpha = 0.45f), CircleShape)
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(text = "00:00", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (segments.size > 1) {
                Text(
                    text = TimeFormatter.formatMmSs(segments[1].coreStartMs),
                    style = MaterialTheme.typography.labelSmall,
                    color = NexoVioletBright
                )
            }
            Text(
                text = TimeFormatter.formatMmSs(totalDurationMs),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun SplitControlsRow(
    state: VideoSplitterUiState,
    onEvent: (VideoSplitterUiEvent) -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Surface(
                color = StudioSurface,
                shape = RoundedCornerShape(24.dp),
                border = BorderStroke(1.dp, StudioBorder)
            ) {
                Row(modifier = Modifier.padding(3.dp)) {
                    ModePill(
                        label = stringResource(R.string.splitter_mode_uniform),
                        selected = state.splitMode == SplitMode.UNIFORM,
                        onClick = { onEvent(VideoSplitterUiEvent.SelectMode(SplitMode.UNIFORM)) },
                        modifier = Modifier.testTag("mode_uniform_button")
                    )
                    ModePill(
                        label = stringResource(R.string.splitter_mode_custom),
                        selected = state.splitMode == SplitMode.CUSTOM,
                        onClick = { onEvent(VideoSplitterUiEvent.SelectMode(SplitMode.CUSTOM)) },
                        modifier = Modifier.testTag("mode_custom_button")
                    )
                }
            }
        }

        Surface(
            color = StudioSurface,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, StudioBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(R.string.splitter_overlap_label),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CompactStepperButton(
                        icon = Icons.Rounded.Remove,
                        contentDescription = stringResource(R.string.cd_decrease_overlap),
                        onClick = { onEvent(VideoSplitterUiEvent.AdjustOverlap(-1_000L)) },
                        modifier = Modifier.testTag("overlap_decrease_button")
                    )
                    Text(
                        text = "${state.overlapMs / 1000L}s",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.testTag("overlap_value_text")
                    )
                    CompactStepperButton(
                        icon = Icons.Rounded.Add,
                        contentDescription = stringResource(R.string.cd_increase_overlap),
                        onClick = { onEvent(VideoSplitterUiEvent.AdjustOverlap(1_000L)) },
                        modifier = Modifier.testTag("overlap_increase_button")
                    )
                }
            }
        }
    }
}

@Composable
private fun UniformDurationStepperRow(
    segmentDurationMs: Long,
    overlapMs: Long,
    onDecrease: () -> Unit,
    onIncrease: () -> Unit
) {
    Surface(
        color = StudioSurface,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, StudioBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text(
                    text = stringResource(R.string.splitter_segment_duration_label),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "Đoạn sau cộng thêm ${overlapMs / 1000L}s từ cuối đoạn trước",
                    style = MaterialTheme.typography.bodySmall,
                    color = NexoVioletBright
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                CompactStepperButton(
                    icon = Icons.Rounded.Remove,
                    contentDescription = stringResource(R.string.cd_decrease_duration),
                    onClick = onDecrease,
                    modifier = Modifier.testTag("duration_decrease_button")
                )
                Text(
                    text = TimeFormatter.formatMmSs(segmentDurationMs),
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onBackground
                )
                CompactStepperButton(
                    icon = Icons.Rounded.Add,
                    contentDescription = stringResource(R.string.cd_increase_duration),
                    onClick = onIncrease,
                    modifier = Modifier.testTag("duration_increase_button")
                )
            }
        }
    }
}

@Composable
private fun ModePill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(20.dp))
            .background(if (selected) NexoViolet else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun CompactStepperButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    IconButton(onClick = onClick, modifier = modifier) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(CircleShape)
                .background(StudioSurfaceElevated),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

@Composable
private fun SegmentCard(
    segment: VideoSegment,
    onPickCover: () -> Unit,
    onEdit: () -> Unit
) {
    val overlapSec = segment.appliedOverlapMs / 1000L
    val timeRangeText = "${TimeFormatter.formatMmSs(segment.exportStartMs)} – ${TimeFormatter.formatMmSs(segment.exportEndMs)}"
    val detailText = if (overlapSec > 0L) {
        "Gối đầu ${overlapSec}s • Dài ${TimeFormatter.formatMmSs(segment.exportDurationMs)}"
    } else {
        "Không gối đầu • Dài ${TimeFormatter.formatMmSs(segment.exportDurationMs)}"
    }

    Surface(
        color = StudioSurface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, StudioBorder),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("segment_card_${segment.index}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClick = onPickCover)
                    .testTag("segment_cover_picker_${segment.index}")
            ) {
                CoverThumbnail(
                    cover = segment.cover,
                    contentDescription = stringResource(R.string.cd_pick_cover),
                    modifier = Modifier.fillMaxSize()
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Phần ${segment.index} • $timeRangeText",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = detailText,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (overlapSec > 0L) NexoVioletBright else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = onEdit) {
                Icon(
                    imageVector = Icons.Rounded.Edit,
                    contentDescription = stringResource(R.string.action_edit),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }
            IconButton(onClick = onPickCover) {
                Icon(
                    imageVector = Icons.Rounded.MoreVert,
                    contentDescription = stringResource(R.string.action_more),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}
