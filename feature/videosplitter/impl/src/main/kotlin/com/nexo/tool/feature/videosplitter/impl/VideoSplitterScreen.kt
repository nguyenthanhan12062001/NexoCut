package com.nexo.tool.feature.videosplitter.impl

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Output
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nexo.tool.core.model.CoverRef
import com.nexo.tool.core.model.CoverSourceKind
import com.nexo.tool.core.model.SplitMode
import com.nexo.tool.core.model.VideoCoverEmbedMode
import com.nexo.tool.core.ui.R
import com.nexo.tool.core.ui.theme.NexoViolet
import com.nexo.tool.feature.videosplitter.api.VideoSplitterUiEvent
import com.nexo.tool.feature.videosplitter.api.VideoSplitterUiState
import com.nexo.tool.feature.videosplitter.impl.components.BatchCoverBannerCard
import com.nexo.tool.feature.videosplitter.impl.components.CustomCutEditorDialog
import com.nexo.tool.feature.videosplitter.impl.components.EpisodeBadgeCard
import com.nexo.tool.feature.videosplitter.impl.components.OverlapTimelineStrip
import com.nexo.tool.feature.videosplitter.impl.components.QuickSplitPartsRow
import com.nexo.tool.feature.videosplitter.impl.components.SegmentCard
import com.nexo.tool.feature.videosplitter.impl.components.SegmentSelectionHeaderRow
import com.nexo.tool.feature.videosplitter.impl.components.SplitControlsSection
import com.nexo.tool.feature.videosplitter.impl.components.SplitterCutActionRow
import com.nexo.tool.feature.videosplitter.impl.components.UniformDurationStepperRow
import com.nexo.tool.feature.videosplitter.impl.components.VideoPreviewCard

@Composable
fun VideoSplitterScreen(
    state: VideoSplitterUiState,
    onEvent: (VideoSplitterUiEvent) -> Unit,
    onBack: () -> Unit,
    onShowHelp: () -> Unit,
    modifier: Modifier = Modifier,
    videoCoverEmbedMode: VideoCoverEmbedMode = VideoCoverEmbedMode.MP4_METADATA_ATOM,
    onSelectVideoCoverEmbedMode: (VideoCoverEmbedMode) -> Unit = {}
) {
    BackHandler { onBack() }

    val videoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            onEvent(VideoSplitterUiEvent.PickSourceVideo(uri.toString()))
        }
    }

    var pendingCoverTarget by rememberSaveable { mutableIntStateOf(-1) }
    var cutDialogInitialSeconds by rememberSaveable { mutableIntStateOf(-1) }
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        val resolvedTarget = pendingCoverTarget.takeIf { it >= 0 } ?: state.activeCoverTargetIndex ?: -1
        if (uri != null && resolvedTarget >= 0) {
            val cover = CoverRef(
                kind = CoverSourceKind.URI,
                uriString = uri.toString(),
                isCustomCover = true
            )
            if (resolvedTarget == 0) {
                onEvent(VideoSplitterUiEvent.ApplyBatchCover(cover))
            } else {
                onEvent(
                    VideoSplitterUiEvent.UpdateSegmentCover(
                        segmentIndex = resolvedTarget,
                        cover = cover
                    )
                )
            }
        }
        pendingCoverTarget = -1
    }

    val openVideoPicker = {
        videoPickerLauncher.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag("video_splitter_screen")
    ) {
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
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.splitter_title),
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (state.hasRealSource) {
                    Text(
                        text = buildString {
                            append(state.sourceFileName)
                            if (state.sourceResolutionLabel.isNotBlank()) {
                                append(" • ${state.sourceResolutionLabel}")
                            }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            IconButton(onClick = openVideoPicker, modifier = Modifier.testTag("splitter_change_video_button")) {
                Icon(Icons.Rounded.VideoLibrary, contentDescription = stringResource(R.string.splitter_pick_video), tint = MaterialTheme.colorScheme.primary)
            }
            IconButton(onClick = onShowHelp) {
                Icon(Icons.AutoMirrored.Rounded.HelpOutline, contentDescription = stringResource(R.string.action_help), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                VideoPreviewCard(
                    sourceUriString = state.sourceUriString,
                    playheadMs = state.playheadMs,
                    totalDurationMs = state.totalDurationMs,
                    isPlaying = state.isPlaying,
                    onTogglePlay = { onEvent(VideoSplitterUiEvent.TogglePlayPause) },
                    onSeekTo = { onEvent(VideoSplitterUiEvent.SeekTo(it)) },
                    onPlayheadTick = { pos, playing -> onEvent(VideoSplitterUiEvent.UpdatePlayhead(pos, playing)) },
                    onPickVideo = openVideoPicker
                )
            }
            if (state.isLoadingSource) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.media_loading_info),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            if (state.hasRealSource && state.segments.isNotEmpty()) {
                item {
                    OverlapTimelineStrip(
                        totalDurationMs = state.totalDurationMs,
                        overlapMs = state.overlapMs,
                        segments = state.segments
                    )
                }
            }
            if (state.hasRealSource) {
                item {
                    SplitterCutActionRow(
                        playheadMs = state.playheadMs,
                        canUndo = state.canUndoCuts,
                        canRedo = state.canRedoCuts,
                        onCutAtPlayhead = { onEvent(VideoSplitterUiEvent.CutAtPlayhead) },
                        onUndo = { onEvent(VideoSplitterUiEvent.UndoCustomCut) },
                        onRedo = { onEvent(VideoSplitterUiEvent.RedoCustomCut) }
                    )
                }
            }
            item { SplitControlsSection(state = state, onEvent = onEvent) }
            if (state.splitMode == SplitMode.UNIFORM) {
                item {
                    UniformDurationStepperRow(
                        segmentDurationMs = state.segmentDurationMs,
                        overlapMs = state.overlapMs,
                        onDecrease = { onEvent(VideoSplitterUiEvent.AdjustSegmentDuration(-15_000L)) },
                        onIncrease = { onEvent(VideoSplitterUiEvent.AdjustSegmentDuration(15_000L)) }
                    )
                }
                if (state.hasRealSource) {
                    item {
                        QuickSplitPartsRow(
                            currentParts = state.segments.size,
                            onSelectParts = { count -> onEvent(VideoSplitterUiEvent.SplitByParts(count)) }
                        )
                    }
                }
            } else if (state.hasRealSource) {
                item {
                    OutlinedButton(
                        onClick = {
                            val maxSec = (state.totalDurationMs / 1_000L).toInt().coerceAtLeast(2) - 1
                            cutDialogInitialSeconds = (state.playheadMs / 1_000L).toInt().coerceIn(1, maxSec.coerceAtLeast(1))
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("splitter_edit_custom_cuts_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Edit,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(text = stringResource(R.string.splitter_custom_cut_dialog_title))
                    }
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
            if (state.hasRealSource && state.segments.isNotEmpty()) {
                item {
                    BatchCoverBannerCard(
                        batchCover = state.batchCover,
                        segmentCount = state.segments.size,
                        hasAnyCustomCover = state.segments.any { it.cover.isCustomCover },
                        embedMode = videoCoverEmbedMode,
                        onPickBatchCover = {
                            pendingCoverTarget = 0
                            onEvent(VideoSplitterUiEvent.PrepareCoverTarget(0))
                            photoPickerLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        },
                        onSelectEmbedMode = onSelectVideoCoverEmbedMode,
                        onClearCustomCovers = { onEvent(VideoSplitterUiEvent.ClearCustomCovers) }
                    )
                }
                item {
                    EpisodeBadgeCard(
                        config = state.episodeBadgeConfig,
                        totalSegments = state.segments.size,
                        onToggleEnabled = { onEvent(VideoSplitterUiEvent.ToggleEpisodeBadge(it)) },
                        onUpdateConfig = { onEvent(VideoSplitterUiEvent.UpdateEpisodeBadgeConfig(it)) }
                    )
                }
                item {
                    SegmentSelectionHeaderRow(
                        selectedCount = state.selectedSegmentCount,
                        totalCount = state.segments.size,
                        onToggleSelectAll = { selectAll -> onEvent(VideoSplitterUiEvent.SelectAllSegments(selectAll)) }
                    )
                }
            }
            itemsIndexed(state.segments, key = { _, seg -> seg.index }) { idx, segment ->
                val isMergeableTail = idx == state.segments.lastIndex && state.segments.size >= 2
                SegmentCard(
                    segment = segment,
                    selected = segment.index !in state.deselectedSegmentIndices,
                    onToggleSelected = { onEvent(VideoSplitterUiEvent.ToggleSegmentSelected(segment.index)) },
                    onMergeWithPrevious = if (isMergeableTail) {
                        { onEvent(VideoSplitterUiEvent.MergeLastTwoSegments) }
                    } else null,
                    onPickCover = {
                        pendingCoverTarget = segment.index
                        onEvent(VideoSplitterUiEvent.PrepareCoverTarget(segment.index))
                        photoPickerLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    onEdit = {
                        cutDialogInitialSeconds = ((segment.coreStartMs + segment.coreEndMs) / 2_000L).toInt().coerceAtLeast(1)
                    },
                    episodeBadgeConfig = state.episodeBadgeConfig,
                    totalSegments = state.segments.size
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Button(
                onClick = { onEvent(VideoSplitterUiEvent.RequestBatchExport) },
                enabled = state.hasRealSource && state.selectedSegmentCount > 0,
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
                    text = if (state.hasRealSource) {
                        "${stringResource(R.string.splitter_export_cta)} (${state.selectedSegmentCount} ${stringResource(R.string.splitter_export_suffix)})"
                    } else {
                        stringResource(R.string.splitter_pick_video_first)
                    },
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }
    }

    if (cutDialogInitialSeconds > 0 && state.hasRealSource) {
        CustomCutEditorDialog(
            initialSeconds = cutDialogInitialSeconds,
            maxDurationMs = state.totalDurationMs,
            customCutPointsMs = state.customCutPointsMs,
            onAddCut = { onEvent(VideoSplitterUiEvent.AddCustomCutAt(it)) },
            onRemoveCut = { onEvent(VideoSplitterUiEvent.RemoveCustomCut(it)) },
            onDismiss = { cutDialogInitialSeconds = -1 }
        )
    }
}
