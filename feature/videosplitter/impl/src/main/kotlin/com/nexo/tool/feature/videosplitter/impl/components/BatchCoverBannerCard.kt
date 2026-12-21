package com.nexo.tool.feature.videosplitter.impl.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.HideImage
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nexo.tool.core.model.CoverRef
import com.nexo.tool.core.model.VideoCoverEmbedMode
import com.nexo.tool.core.ui.R
import com.nexo.tool.core.ui.components.CoverThumbnail
import com.nexo.tool.core.ui.theme.NexoTeal
import com.nexo.tool.core.ui.theme.NexoViolet

@Composable
internal fun BatchCoverBannerCard(
    batchCover: CoverRef,
    segmentCount: Int,
    hasAnyCustomCover: Boolean,
    embedMode: VideoCoverEmbedMode,
    onPickBatchCover: () -> Unit,
    onSelectEmbedMode: (VideoCoverEmbedMode) -> Unit,
    onClearCustomCovers: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val hasCustom = batchCover.hasImage
    val borderColor = if (hasCustom || hasAnyCustomCover) NexoViolet.copy(alpha = 0.7f) else MaterialTheme.colorScheme.outline

    Surface(
        onClick = onPickBatchCover,
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, borderColor),
        modifier = modifier
            .fillMaxWidth()
            .testTag("splitter_batch_cover_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                CoverThumbnail(
                    cover = batchCover,
                    contentDescription = stringResource(R.string.cd_pick_cover),
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(12.dp))
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = stringResource(R.string.splitter_batch_cover_title),
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (hasCustom) {
                            stringResource(R.string.splitter_batch_cover_subtitle_active, segmentCount)
                        } else {
                            stringResource(R.string.splitter_batch_cover_subtitle_empty, segmentCount)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (hasCustom) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                OutlinedButton(
                    onClick = onPickBatchCover,
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("splitter_batch_cover_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AddPhotoAlternate,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.splitter_batch_cover_pick),
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }

            if (hasCustom || hasAnyCustomCover) {
                val isIntroMode = embedMode == VideoCoverEmbedMode.VIDEO_INTRO_FRAME
                val pillBg = if (isIntroMode) {
                    NexoTeal.copy(alpha = 0.14f)
                } else {
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                }
                val pillBorder = if (isIntroMode) NexoTeal.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outline
                Surface(
                    color = pillBg,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, pillBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (isIntroMode) {
                                stringResource(R.string.splitter_cover_mode_frame_hint)
                            } else {
                                stringResource(R.string.splitter_cover_mode_atom_hint)
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        TextButton(
                            onClick = {
                                val next = if (isIntroMode) {
                                    VideoCoverEmbedMode.MP4_METADATA_ATOM
                                } else {
                                    VideoCoverEmbedMode.VIDEO_INTRO_FRAME
                                }
                                onSelectEmbedMode(next)
                            },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag(
                                    if (isIntroMode) "splitter_switch_metadata_mode"
                                    else "splitter_switch_intro_frame_mode"
                                )
                        ) {
                            Text(
                                text = if (isIntroMode) {
                                    stringResource(R.string.splitter_cover_mode_switch_atom)
                                } else {
                                    stringResource(R.string.splitter_cover_mode_switch_frame)
                                },
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold)
                            )
                        }
                    }
                }
                TextButton(
                    onClick = onClearCustomCovers,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("splitter_disable_custom_cover_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.HideImage,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.splitter_cover_disable),
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold)
                    )
                }
            }
        }
    }
}
