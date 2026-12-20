package com.nexo.tool.feature.merge.impl

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.CallMerge
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nexo.tool.core.common.TimeFormatter
import com.nexo.tool.core.model.MergeMediaKind
import com.nexo.tool.core.ui.R
import com.nexo.tool.core.ui.components.NexoEmptyStateCard
import com.nexo.tool.core.ui.theme.NexoTeal
import com.nexo.tool.core.ui.theme.NexoTealDeep
import com.nexo.tool.core.ui.theme.NexoViolet
import com.nexo.tool.core.ui.theme.NexoVioletBright
import com.nexo.tool.feature.merge.api.MergeUiEvent
import com.nexo.tool.feature.merge.api.MergeUiState
import com.nexo.tool.feature.merge.impl.components.MergeItemRow
import com.nexo.tool.feature.merge.impl.components.MergeModeChip

@Composable
fun MergeScreen(
    state: MergeUiState,
    onEvent: (MergeUiEvent) -> Unit,
    onBack: () -> Unit,
    onShowHelp: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)

    val pickMultipleVideos = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 20)
    ) { uris ->
        if (uris.isNotEmpty()) onEvent(MergeUiEvent.AddMediaUris(uris.map { it.toString() }))
    }

    val pickMultipleAudio = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) onEvent(MergeUiEvent.AddMediaUris(uris.map { it.toString() }))
    }

    val isVideo = state.mediaKind == MergeMediaKind.VIDEO
    val launchPicker = {
        if (isVideo) {
            pickMultipleVideos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
        } else {
            pickMultipleAudio.launch(arrayOf("audio/*"))
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag("merge_screen")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(onClick = onBack, modifier = Modifier.testTag("merge_back_button")) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.action_back))
            }
            Text(
                text = stringResource(R.string.merge_title),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground
            )
            IconButton(onClick = onShowHelp) {
                Icon(Icons.AutoMirrored.Rounded.HelpOutline, contentDescription = stringResource(R.string.action_help))
            }
        }

        if (state.isInspecting) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MergeModeChip(
                        label = stringResource(R.string.merge_mode_video),
                        selected = isVideo,
                        accent = NexoViolet,
                        onClick = { onEvent(MergeUiEvent.SwitchMediaKind(MergeMediaKind.VIDEO)) },
                        modifier = Modifier.weight(1f).testTag("merge_mode_video")
                    )
                    MergeModeChip(
                        label = stringResource(R.string.merge_mode_audio),
                        selected = !isVideo,
                        accent = NexoTealDeep,
                        onClick = { onEvent(MergeUiEvent.SwitchMediaKind(MergeMediaKind.AUDIO)) },
                        modifier = Modifier.weight(1f).testTag("merge_mode_audio")
                    )
                }
            }

            state.errorMessage?.let { err ->
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = err,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(onClick = { onEvent(MergeUiEvent.DismissError) }) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = stringResource(R.string.action_close),
                                    tint = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }
                        }
                    }
                }
            }

            if (state.items.isEmpty()) {
                item {
                    NexoEmptyStateCard(
                        icon = if (isVideo) Icons.Rounded.VideoLibrary else Icons.Rounded.LibraryMusic,
                        title = stringResource(
                            if (isVideo) R.string.merge_empty_video_title else R.string.merge_empty_audio_title
                        ),
                        description = stringResource(
                            if (isVideo) R.string.merge_empty_video_body else R.string.merge_empty_audio_body
                        ),
                        actionLabel = stringResource(
                            if (isVideo) R.string.merge_pick_videos else R.string.merge_pick_audio
                        ),
                        actionIcon = Icons.Rounded.Add,
                        actionTestTag = "merge_pick_files_button",
                        accentStart = if (isVideo) NexoViolet else NexoTealDeep,
                        accentEnd = if (isVideo) NexoVioletBright else NexoTeal,
                        onAction = launchPicker,
                        modifier = Modifier.testTag("merge_empty_card")
                    )
                }
            } else {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = stringResource(
                                R.string.merge_total_summary,
                                state.items.size,
                                TimeFormatter.formatMmSs(state.totalDurationMs)
                            ),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedButton(
                            onClick = launchPicker,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.heightIn(min = 48.dp).testTag("merge_add_more_button")
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.merge_add_more))
                        }
                    }
                }

                itemsIndexed(state.items, key = { _, item -> item.id }) { index, item ->
                    MergeItemRow(
                        index = index,
                        total = state.items.size,
                        item = item,
                        isAudio = !isVideo,
                        onMoveUp = { onEvent(MergeUiEvent.MoveItemUp(item.id)) },
                        onMoveDown = { onEvent(MergeUiEvent.MoveItemDown(item.id)) },
                        onRemove = { onEvent(MergeUiEvent.RemoveItem(item.id)) }
                    )
                }

                item {
                    OutlinedTextField(
                        value = state.outputBaseName,
                        onValueChange = { onEvent(MergeUiEvent.UpdateOutputName(it)) },
                        label = { Text(stringResource(R.string.merge_output_name_label)) },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth().testTag("merge_output_name_input")
                    )
                }
            }

            item {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Info,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (state.items.size == 1) {
                                stringResource(R.string.merge_min_two_hint) + " " + stringResource(R.string.merge_lossless_note)
                            } else {
                                stringResource(R.string.merge_lossless_note)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Button(
                onClick = { if (state.canExport) onEvent(MergeUiEvent.QueueMerge) else launchPicker() },
                shape = RoundedCornerShape(18.dp),
                contentPadding = PaddingValues(0.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .testTag("merge_export_button")
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.horizontalGradient(
                                if (isVideo) listOf(NexoVioletBright, NexoViolet)
                                else listOf(NexoTealDeep, NexoTeal)
                            ),
                            RoundedCornerShape(18.dp)
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = if (state.canExport) Icons.AutoMirrored.Rounded.CallMerge else Icons.Rounded.Add,
                            contentDescription = null,
                            tint = Color.White
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(
                                if (state.canExport) R.string.merge_export_cta
                                else if (isVideo) R.string.merge_pick_videos
                                else R.string.merge_pick_audio
                            ),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = Color.White
                        )
                    }
                }
            }
        }
    }
}
