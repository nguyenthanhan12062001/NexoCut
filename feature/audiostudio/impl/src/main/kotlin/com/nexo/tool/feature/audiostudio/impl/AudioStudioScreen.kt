package com.nexo.tool.feature.audiostudio.impl

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nexo.tool.core.common.TimeFormatter
import com.nexo.tool.core.model.AudioOutputFormat
import com.nexo.tool.core.model.CoverRef
import com.nexo.tool.core.model.CoverSourceKind
import com.nexo.tool.core.ui.R
import com.nexo.tool.core.ui.components.CoverThumbnail
import com.nexo.tool.core.ui.theme.NexoTeal
import com.nexo.tool.core.ui.theme.NexoViolet
import com.nexo.tool.core.ui.theme.NexoVioletBright
import com.nexo.tool.feature.audiostudio.api.AudioStudioUiEvent
import com.nexo.tool.feature.audiostudio.api.AudioStudioUiState
import com.nexo.tool.feature.audiostudio.impl.components.AudioPlaybackController
import com.nexo.tool.feature.audiostudio.impl.components.AudioWaveformCanvas
import com.nexo.tool.feature.audiostudio.impl.components.FadeCard
import com.nexo.tool.feature.audiostudio.impl.components.Id3EditDialog

@Composable
fun AudioStudioScreen(
    state: AudioStudioUiState,
    onEvent: (AudioStudioUiEvent) -> Unit,
    onBack: () -> Unit,
    onShowHelp: () -> Unit,
    computeFadeGain: (Long) -> Float = { 1f },
    modifier: Modifier = Modifier
) {
    BackHandler { onBack() }

    val mediaPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onEvent(AudioStudioUiEvent.PickSourceMedia(uri.toString()))
        }
    }

    val coverPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            onEvent(AudioStudioUiEvent.UpdateCover(CoverRef(CoverSourceKind.URI, uri.toString())))
        }
    }

    AudioPlaybackController(
        state = state,
        onEvent = onEvent,
        computeFadeGain = computeFadeGain
    )

    val startFraction = (state.trimStartMs.toFloat() / state.totalDurationMs.coerceAtLeast(1L)).coerceIn(0f, 1f)
    val endFraction = (state.trimEndMs.toFloat() / state.totalDurationMs.coerceAtLeast(1L)).coerceIn(0f, 1f)
    val playheadFraction = if (state.hasRealSource) {
        (state.playheadMs.toFloat() / state.totalDurationMs.coerceAtLeast(1L)).coerceIn(0f, 1f)
    } else -1f

    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag("audio_studio_screen")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack, modifier = Modifier.testTag("audio_back_button")) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(R.string.action_back),
                    tint = MaterialTheme.colorScheme.onBackground
                )
            }
            Text(
                text = stringResource(R.string.audio_title),
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            IconButton(
                onClick = { mediaPickerLauncher.launch(arrayOf("audio/*", "video/mp4")) },
                modifier = Modifier.testTag("audio_pick_file_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.AudioFile,
                    contentDescription = stringResource(R.string.audio_pick_file),
                    tint = MaterialTheme.colorScheme.secondary
                )
            }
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
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Surface(
                    onClick = { mediaPickerLauncher.launch(arrayOf("audio/*", "video/mp4")) },
                    color = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CoverThumbnail(
                            cover = if (state.hasRealSource) state.cover else CoverRef(),
                            contentDescription = state.sourceFileName,
                            isAudioFallback = true,
                            modifier = Modifier.size(50.dp).clip(RoundedCornerShape(12.dp))
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (state.hasRealSource) state.sourceFileName else stringResource(R.string.audio_pick_file_prompt),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onBackground,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (state.sourceSpecLabel.isNotBlank()) state.sourceSpecLabel
                                else stringResource(R.string.audio_pick_file_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (state.isLoadingSource) {
                            CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                        } else {
                            Surface(color = NexoViolet, shape = RoundedCornerShape(8.dp)) {
                                Text(
                                    text = if (state.hasRealSource) state.sourceFileName.substringAfterLast('.', "AUDIO").uppercase() else "OPEN",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = Color.White,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }
                }
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AudioWaveformCanvas(
                        peaks = state.waveformPeaks,
                        startFraction = startFraction,
                        endFraction = endFraction,
                        playheadFraction = playheadFraction,
                        modifier = Modifier.fillMaxWidth().height(110.dp)
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(TimeFormatter.formatMmSsTenths(state.trimStartMs), style = MaterialTheme.typography.labelSmall, color = NexoTeal)
                        IconButton(
                            onClick = { onEvent(AudioStudioUiEvent.TogglePlayPause) },
                            modifier = Modifier.testTag("audio_play_pause_button")
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(if (state.hasRealSource) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.surfaceVariant),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                    contentDescription = stringResource(R.string.cd_play_pause),
                                    tint = if (state.hasRealSource) MaterialTheme.colorScheme.onSecondary else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Text(TimeFormatter.formatMmSsTenths(state.trimEndMs), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                    }
                    Text(
                        text = stringResource(R.string.audio_selected_range, TimeFormatter.formatMmSsTenths(state.trimEndMs - state.trimStartMs)),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(stringResource(R.string.audio_trim_start), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Slider(
                                value = startFraction,
                                onValueChange = { onEvent(AudioStudioUiEvent.UpdateTrimStartFraction(it)) },
                                colors = SliderDefaults.colors(thumbColor = MaterialTheme.colorScheme.secondary, activeTrackColor = MaterialTheme.colorScheme.secondary)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(stringResource(R.string.audio_trim_end), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Slider(
                                value = endFraction,
                                onValueChange = { onEvent(AudioStudioUiEvent.UpdateTrimEndFraction(it)) },
                                colors = SliderDefaults.colors(thumbColor = NexoVioletBright, activeTrackColor = NexoViolet)
                            )
                        }
                    }
                }
            }

            item {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    FadeCard(
                        title = stringResource(R.string.audio_fade_in),
                        durationSec = (state.fadeInMs / 1000L).toInt(),
                        isFadeOut = false,
                        onClick = { onEvent(AudioStudioUiEvent.CycleFadeIn) },
                        modifier = Modifier.weight(1f).testTag("audio_fade_in_button")
                    )
                    FadeCard(
                        title = stringResource(R.string.audio_fade_out),
                        durationSec = (state.fadeOutMs / 1000L).toInt(),
                        isFadeOut = true,
                        onClick = { onEvent(AudioStudioUiEvent.CycleFadeOut) },
                        modifier = Modifier.weight(1f).testTag("audio_fade_out_button")
                    )
                }
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(stringResource(R.string.audio_output_format), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onBackground)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AudioOutputFormat.entries.forEach { format ->
                            val selected = format == state.outputFormat
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface)
                                    .clickable { onEvent(AudioStudioUiEvent.SelectFormat(format)) }
                                    .padding(vertical = 12.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(format.label, style = MaterialTheme.typography.labelMedium, color = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.audio_cover_id3), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onBackground)
                    Surface(
                        onClick = { onEvent(AudioStudioUiEvent.SetId3DialogVisible(true)) },
                        color = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier.fillMaxWidth().testTag("audio_id3_card")
                    ) {
                        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier.size(54.dp).clip(RoundedCornerShape(12.dp)).clickable {
                                    coverPickerLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                }
                            ) {
                                CoverThumbnail(cover = state.cover, contentDescription = stringResource(R.string.cd_cover_thumbnail), modifier = Modifier.fillMaxSize())
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(state.trackTitle, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onBackground)
                                Text("${state.trackArtist} • ${state.trackAlbum}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = stringResource(R.string.action_edit), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }

        Box(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
            Button(
                onClick = { onEvent(AudioStudioUiEvent.RequestExportMp3) },
                enabled = state.hasRealSource,
                shape = RoundedCornerShape(18.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary, contentColor = MaterialTheme.colorScheme.onSecondary),
                modifier = Modifier.fillMaxWidth().height(56.dp).testTag("audio_export_button")
            ) {
                Icon(Icons.Rounded.MusicNote, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (state.hasRealSource) "${stringResource(R.string.audio_export_cta)} (${state.outputFormat.label})"
                    else stringResource(R.string.audio_pick_file_first),
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
                )
            }
        }
    }

    if (state.showId3Dialog) {
        Id3EditDialog(
            initialTitle = state.trackTitle,
            initialArtist = state.trackArtist,
            initialAlbum = state.trackAlbum,
            onDismiss = { onEvent(AudioStudioUiEvent.SetId3DialogVisible(false)) },
            onSave = { t, a, alb -> onEvent(AudioStudioUiEvent.SaveId3Metadata(t, a, alb)) }
        )
    }
}
