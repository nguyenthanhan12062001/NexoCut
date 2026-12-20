package com.nexo.tool.feature.presets.impl

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nexo.tool.core.model.AudioOutputFormat
import com.nexo.tool.core.model.PresetCategory
import com.nexo.tool.core.model.PresetIconKind
import com.nexo.tool.core.model.ToolPreset
import com.nexo.tool.core.ui.R
import com.nexo.tool.core.ui.components.NexoEmptyStateCard
import com.nexo.tool.core.ui.theme.NexoBlueAccent
import com.nexo.tool.core.ui.theme.NexoTeal
import com.nexo.tool.core.ui.theme.NexoTealDeep
import com.nexo.tool.core.ui.theme.NexoViolet
import com.nexo.tool.core.ui.theme.NexoVioletBright
import com.nexo.tool.feature.presets.api.PresetsUiEvent
import com.nexo.tool.feature.presets.api.PresetsUiState

@Composable
fun PresetsScreen(
    state: PresetsUiState,
    onEvent: (PresetsUiEvent) -> Unit,
    onApplyPreset: (ToolPreset) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag("presets_screen")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = stringResource(R.string.presets_title),
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground
            )
            IconButton(
                onClick = { onEvent(PresetsUiEvent.SetCreateDialogVisible(true)) },
                modifier = Modifier.testTag("presets_add_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = stringResource(R.string.action_add_preset),
                    tint = MaterialTheme.colorScheme.onBackground
                )
            }
        }

        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            Row(modifier = Modifier.padding(4.dp)) {
                CategoryTab(
                    label = stringResource(R.string.presets_video),
                    icon = Icons.Rounded.Videocam,
                    selected = state.selectedCategory == PresetCategory.VIDEO,
                    selectedColor = NexoViolet,
                    onClick = { onEvent(PresetsUiEvent.SelectCategory(PresetCategory.VIDEO)) },
                    modifier = Modifier.weight(1f).testTag("presets_tab_video")
                )
                CategoryTab(
                    label = stringResource(R.string.presets_audio),
                    icon = Icons.Rounded.GraphicEq,
                    selected = state.selectedCategory == PresetCategory.AUDIO,
                    selectedColor = NexoTealDeep,
                    onClick = { onEvent(PresetsUiEvent.SelectCategory(PresetCategory.AUDIO)) },
                    modifier = Modifier.weight(1f).testTag("presets_tab_audio")
                )
            }
        }

        if (state.filteredPresets.isEmpty()) {
            val isVideo = state.selectedCategory == PresetCategory.VIDEO
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                contentAlignment = Alignment.Center
            ) {
                NexoEmptyStateCard(
                    icon = if (isVideo) Icons.Rounded.Videocam else Icons.Rounded.GraphicEq,
                    title = stringResource(
                        if (isVideo) R.string.presets_empty_video_title else R.string.presets_empty_audio_title
                    ),
                    description = stringResource(
                        if (isVideo) R.string.presets_empty_video_body else R.string.presets_empty_audio_body
                    ),
                    actionLabel = stringResource(R.string.presets_empty_cta),
                    actionIcon = Icons.Rounded.Add,
                    actionTestTag = "presets_empty_create_button",
                    accentStart = if (isVideo) NexoViolet else NexoTealDeep,
                    accentEnd = if (isVideo) NexoVioletBright else NexoTeal,
                    onAction = { onEvent(PresetsUiEvent.SetCreateDialogVisible(true)) },
                    modifier = Modifier.testTag("presets_empty_card")
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(state.filteredPresets, key = { it.id }) { preset ->
                    PresetCard(
                        preset = preset,
                        onApply = { onApplyPreset(preset) },
                        onDelete = { onEvent(PresetsUiEvent.DeletePreset(preset.id)) }
                    )
                }
            }

            OutlinedButton(
                onClick = { onEvent(PresetsUiEvent.SetCreateDialogVisible(true)) },
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp)
                    .height(52.dp)
            ) {
                Icon(imageVector = Icons.Rounded.Add, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text(text = stringResource(R.string.action_add_preset))
            }
        }
    }

    if (state.showCreateDialog) {
        CreatePresetDialog(
            initialCategory = state.selectedCategory,
            onDismiss = { onEvent(PresetsUiEvent.SetCreateDialogVisible(false)) },
            onSave = { title, durationSec, overlapSec, audioFormat, cat ->
                onEvent(
                    PresetsUiEvent.CreatePreset(
                        title = title,
                        subtitle = "",
                        category = cat,
                        segmentDurationSeconds = durationSec,
                        overlapSeconds = overlapSec,
                        audioFormat = audioFormat
                    )
                )
            }
        )
    }
}

@Composable
private fun CategoryTab(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    selectedColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) selectedColor else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun PresetCard(
    preset: ToolPreset,
    onApply: () -> Unit,
    onDelete: () -> Unit
) {
    val (icon, colors) = when (preset.iconKind) {
        PresetIconKind.VERTICAL_CLIP -> Icons.Rounded.Smartphone to listOf(NexoViolet, NexoVioletBright)
        PresetIconKind.LANDSCAPE_HD -> Icons.Rounded.HighQuality to listOf(NexoBlueAccent, NexoViolet)
        PresetIconKind.SHORT_REEL -> Icons.Rounded.AspectRatio to listOf(NexoVioletBright, Color(0xFFEC4899))
        PresetIconKind.BALANCED_VIDEO -> Icons.Rounded.Videocam to listOf(NexoBlueAccent, NexoTeal)
        PresetIconKind.AUDIO_STUDIO -> Icons.Rounded.MusicNote to listOf(NexoTealDeep, NexoTeal)
    }

    Surface(
        onClick = onApply,
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(50.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Brush.linearGradient(colors)),
                contentAlignment = Alignment.Center
            ) {
                Icon(imageVector = icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(26.dp))
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = preset.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = preset.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = stringResource(R.string.presets_delete),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun CreatePresetDialog(
    initialCategory: PresetCategory,
    onDismiss: () -> Unit,
    onSave: (String, Int, Int, AudioOutputFormat, PresetCategory) -> Unit
) {
    var title by remember { mutableStateOf("") }
    var durationSec by remember { mutableStateOf("60") }
    var overlapSec by remember { mutableStateOf("3") }
    var selectedFormat by remember { mutableStateOf(AudioOutputFormat.MP3_320) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.action_add_preset)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text(stringResource(R.string.presets_name_label)) },
                    singleLine = true,
                    modifier = Modifier.testTag("preset_title_input")
                )
                if (initialCategory == PresetCategory.VIDEO) {
                    OutlinedTextField(
                        value = durationSec,
                        onValueChange = { durationSec = it.filter(Char::isDigit) },
                        label = { Text(stringResource(R.string.presets_duration_label)) },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = overlapSec,
                        onValueChange = { overlapSec = it.filter(Char::isDigit) },
                        label = { Text(stringResource(R.string.presets_overlap_label)) },
                        singleLine = true
                    )
                } else {
                    Text(
                        text = stringResource(R.string.presets_format_label),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        AudioOutputFormat.entries.forEach { format ->
                            val selected = format == selectedFormat
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(
                                        if (selected) NexoTealDeep
                                        else MaterialTheme.colorScheme.surfaceVariant
                                    )
                                    .clickable { selectedFormat = format }
                                    .padding(vertical = 10.dp, horizontal = 4.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = format.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val d = durationSec.toIntOrNull() ?: 60
                    val o = overlapSec.toIntOrNull() ?: 3
                    onSave(title, d, o, selectedFormat, initialCategory)
                },
                enabled = title.isNotBlank(),
                modifier = Modifier.testTag("preset_save_button")
            ) { Text(stringResource(R.string.action_create)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        }
    )
}
