package com.nexo.tool.feature.videosplitter.impl.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.MergeType
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nexo.tool.core.common.TimeFormatter
import com.nexo.tool.core.model.EpisodeBadgeConfig
import com.nexo.tool.core.model.VideoSegment
import com.nexo.tool.core.ui.R
import com.nexo.tool.core.ui.components.CoverThumbnail

@Composable
internal fun SegmentCard(
    segment: VideoSegment,
    onPickCover: () -> Unit,
    onEdit: () -> Unit,
    selected: Boolean = true,
    onToggleSelected: (() -> Unit)? = null,
    onMergeWithPrevious: (() -> Unit)? = null,
    episodeBadgeConfig: EpisodeBadgeConfig? = null,
    totalSegments: Int = 0
) {
    val overlapSec = segment.appliedOverlapMs / 1000L
    val timeRangeText = "${TimeFormatter.formatMmSs(segment.exportStartMs)} – ${TimeFormatter.formatMmSs(segment.exportEndMs)}"
    val durationText = TimeFormatter.formatMmSs(segment.exportDurationMs)
    val baseDetail = if (overlapSec > 0L) {
        stringResource(R.string.splitter_segment_detail_overlap, overlapSec, durationText)
    } else {
        stringResource(R.string.splitter_segment_detail_none, durationText)
    }
    val detailText = if (segment.cover.isCustomCover) {
        "$baseDetail • ${stringResource(R.string.splitter_segment_custom_cover_badge)}"
    } else {
        baseDetail
    }
    val borderColor = if (segment.cover.isCustomCover) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
    } else {
        MaterialTheme.colorScheme.outline
    }

    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, borderColor),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("segment_card_${segment.index}")
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = if (onToggleSelected != null) 2.dp else 10.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (onToggleSelected != null) {
                Checkbox(
                    checked = selected,
                    onCheckedChange = { onToggleSelected() },
                    modifier = Modifier.testTag("segment_select_checkbox_${segment.index}")
                )
            }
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
                if (episodeBadgeConfig?.enabled == true) {
                    EpisodeBadgeOverlay(
                        config = episodeBadgeConfig,
                        segmentIndex = segment.index,
                        totalSegments = totalSegments,
                        modifier = Modifier.fillMaxSize(),
                        compactPreview = true
                    )
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.splitter_segment_title, segment.index, timeRangeText),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = detailText,
                    style = MaterialTheme.typography.bodySmall,
                    color = when {
                        segment.cover.isCustomCover -> MaterialTheme.colorScheme.primary
                        overlapSec > 0L -> MaterialTheme.colorScheme.primary
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(
                onClick = onEdit,
                modifier = Modifier.testTag("segment_edit_button_${segment.index}")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Edit,
                    contentDescription = stringResource(R.string.action_edit),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }
            IconButton(
                onClick = onPickCover,
                modifier = Modifier.testTag("segment_cover_button_${segment.index}")
            ) {
                Icon(
                    imageVector = Icons.Rounded.AddPhotoAlternate,
                    contentDescription = stringResource(R.string.cd_pick_cover),
                    tint = if (segment.cover.isCustomCover) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
        if (onMergeWithPrevious != null) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
            TextButton(
                onClick = onMergeWithPrevious,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("segment_merge_previous_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.MergeType,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.splitter_merge_with_previous),
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }
        }
    }
}
