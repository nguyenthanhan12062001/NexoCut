package com.nexo.tool.feature.videosplitter.impl.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nexo.tool.core.common.TimeFormatter
import com.nexo.tool.core.model.SplitMode
import com.nexo.tool.core.ui.R
import com.nexo.tool.core.ui.theme.NexoViolet
import com.nexo.tool.feature.videosplitter.api.VideoSplitterUiEvent
import com.nexo.tool.feature.videosplitter.api.VideoSplitterUiState

@Composable
internal fun SplitControlsSection(
    state: VideoSplitterUiState,
    onEvent: (VideoSplitterUiEvent) -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(24.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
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

        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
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

        Surface(
            onClick = { onEvent(VideoSplitterUiEvent.ToggleFrameAccurate(!state.frameAccurate)) },
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.splitter_frame_accurate_title),
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = stringResource(R.string.splitter_frame_accurate_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = state.frameAccurate,
                    onCheckedChange = { onEvent(VideoSplitterUiEvent.ToggleFrameAccurate(it)) },
                    modifier = Modifier.testTag("splitter_frame_accurate_switch")
                )
            }
        }

        Surface(
            onClick = { onEvent(VideoSplitterUiEvent.ToggleFadeOutToBlack(!state.fadeOutToBlack)) },
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.splitter_fade_out_black_title),
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = stringResource(R.string.splitter_fade_out_black_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = state.fadeOutToBlack,
                    onCheckedChange = { onEvent(VideoSplitterUiEvent.ToggleFadeOutToBlack(it)) },
                    modifier = Modifier.testTag("splitter_fade_out_black_switch")
                )
            }
        }
    }
}

@Composable
internal fun UniformDurationStepperRow(
    segmentDurationMs: Long,
    overlapMs: Long,
    onDecrease: () -> Unit,
    onIncrease: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.splitter_segment_duration_label),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = stringResource(R.string.splitter_overlap_hint, overlapMs / 1000L),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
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
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    IconButton(onClick = onClick, modifier = modifier) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant),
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
