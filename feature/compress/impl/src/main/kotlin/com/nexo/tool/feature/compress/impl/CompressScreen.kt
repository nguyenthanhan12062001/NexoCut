package com.nexo.tool.feature.compress.impl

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nexo.tool.core.model.CompressPreset
import com.nexo.tool.core.ui.R
import com.nexo.tool.core.ui.components.NexoEmptyStateCard
import com.nexo.tool.core.ui.theme.NexoViolet
import com.nexo.tool.core.ui.theme.StatusWarning
import com.nexo.tool.feature.compress.api.CompressUiEvent
import com.nexo.tool.feature.compress.api.CompressUiState
import com.nexo.tool.feature.compress.impl.components.CompressEstimateCard
import com.nexo.tool.feature.compress.impl.components.CompressFpsSelectorRow
import com.nexo.tool.feature.compress.impl.components.CompressPresetChip
import com.nexo.tool.feature.compress.impl.components.CompressSourceCard
import kotlin.math.roundToInt

@Composable
fun CompressScreen(
    state: CompressUiState,
    onEvent: (CompressUiEvent) -> Unit,
    onBack: () -> Unit,
    onShowHelp: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)

    val pickVideo = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) onEvent(CompressUiEvent.PickSourceVideo(uri.toString()))
    }
    val launchPicker = {
        pickVideo.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag("compress_screen")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(onClick = onBack, modifier = Modifier.testTag("compress_back_button")) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.action_back))
            }
            Text(
                text = stringResource(R.string.compress_title),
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
            modifier = Modifier.weight(1f).fillMaxWidth().testTag("compress_list"),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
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
                            IconButton(onClick = { onEvent(CompressUiEvent.DismissError) }) {
                                Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.action_close))
                            }
                        }
                    }
                }
            }

            if (!state.hasSource) {
                item {
                    NexoEmptyStateCard(
                        icon = Icons.Rounded.Compress,
                        title = stringResource(R.string.compress_empty_title),
                        description = stringResource(R.string.compress_empty_body),
                        actionLabel = stringResource(R.string.compress_pick_video),
                        actionIcon = Icons.Rounded.VideoLibrary,
                        actionTestTag = "compress_pick_video_button",
                        accentStart = StatusWarning,
                        accentEnd = NexoViolet,
                        onAction = launchPicker,
                        modifier = Modifier.testTag("compress_empty_card")
                    )
                }
            } else {
                item { CompressSourceCard(state = state, onChangeVideo = launchPicker) }
                item { CompressEstimateCard(state = state) }
            }

            item {
                Text(
                    text = stringResource(R.string.compress_preset_section),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        CompressPresetChip(
                            label = stringResource(R.string.compress_preset_high),
                            selected = state.selectedPreset == CompressPreset.HIGH_1080P,
                            onClick = { onEvent(CompressUiEvent.SelectPreset(CompressPreset.HIGH_1080P)) },
                            modifier = Modifier.weight(1f).testTag("compress_preset_high")
                        )
                        CompressPresetChip(
                            label = stringResource(R.string.compress_preset_balanced),
                            selected = state.selectedPreset == CompressPreset.BALANCED_720P,
                            onClick = { onEvent(CompressUiEvent.SelectPreset(CompressPreset.BALANCED_720P)) },
                            modifier = Modifier.weight(1f).testTag("compress_preset_balanced")
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        CompressPresetChip(
                            label = stringResource(R.string.compress_preset_small),
                            selected = state.selectedPreset == CompressPreset.SMALL_480P,
                            onClick = { onEvent(CompressUiEvent.SelectPreset(CompressPreset.SMALL_480P)) },
                            modifier = Modifier.weight(1f).testTag("compress_preset_small")
                        )
                        CompressPresetChip(
                            label = stringResource(R.string.compress_preset_custom),
                            selected = state.selectedPreset == CompressPreset.CUSTOM,
                            onClick = { onEvent(CompressUiEvent.SelectPreset(CompressPreset.CUSTOM)) },
                            modifier = Modifier.weight(1f).testTag("compress_preset_custom")
                        )
                    }
                }
            }

            if (state.selectedPreset == CompressPreset.CUSTOM) {
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Text(
                                text = stringResource(
                                    R.string.compress_bitrate_label,
                                    "%.1f".format(state.customBitrateKbps / 1000f)
                                ),
                                style = MaterialTheme.typography.titleSmall
                            )
                            Slider(
                                value = state.customBitrateKbps.toFloat(),
                                onValueChange = { onEvent(CompressUiEvent.ChangeCustomBitrate(it.roundToInt())) },
                                valueRange = 500f..8_000f,
                                modifier = Modifier.fillMaxWidth().testTag("compress_bitrate_slider")
                            )
                        }
                    }
                }
            }

            item {
                CompressFpsSelectorRow(
                    selectedFps = state.targetFps,
                    onSelectFps = { onEvent(CompressUiEvent.SelectTargetFps(it)) }
                )
            }

            if (state.isHevcSupported) {
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.compress_hevc_title),
                                    style = MaterialTheme.typography.titleSmall
                                )
                                Text(
                                    text = stringResource(R.string.compress_hevc_subtitle),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = state.useHevc,
                                onCheckedChange = { onEvent(CompressUiEvent.ToggleHevc(it)) },
                                modifier = Modifier.testTag("compress_hevc_switch")
                            )
                        }
                    }
                }
            }

            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.compress_keep_audio_title),
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = stringResource(R.string.compress_keep_audio_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = state.keepAudio,
                            onCheckedChange = { onEvent(CompressUiEvent.ToggleKeepAudio(it)) },
                            modifier = Modifier.testTag("compress_keep_audio_switch")
                        )
                    }
                }
            }

            if (state.hasSource) {
                item {
                    OutlinedTextField(
                        value = state.outputBaseName,
                        onValueChange = { onEvent(CompressUiEvent.UpdateOutputName(it)) },
                        label = { Text(stringResource(R.string.compress_output_name_label)) },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth().testTag("compress_output_name_input")
                    )
                }
            }

            item {
                Row(
                    modifier = Modifier.padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Info,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.compress_estimate_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        Box(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
            Button(
                onClick = { if (state.canExport) onEvent(CompressUiEvent.QueueCompress) else launchPicker() },
                shape = RoundedCornerShape(18.dp),
                contentPadding = PaddingValues(0.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent),
                modifier = Modifier.fillMaxWidth().height(54.dp).testTag("compress_export_button")
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Brush.horizontalGradient(listOf(StatusWarning, NexoViolet)), RoundedCornerShape(18.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = if (state.canExport) Icons.Rounded.Compress else Icons.Rounded.VideoLibrary,
                            contentDescription = null,
                            tint = Color.White
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(
                                if (state.canExport) R.string.compress_export_cta else R.string.compress_pick_video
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
