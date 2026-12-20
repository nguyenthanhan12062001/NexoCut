package com.nexo.tool.feature.audiostudio.impl

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.GraphicEq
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
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nexo.tool.core.common.TimeFormatter
import com.nexo.tool.core.model.CoverRef
import com.nexo.tool.core.model.CoverSourceKind
import com.nexo.tool.core.ui.R
import com.nexo.tool.core.ui.components.NexoEmptyStateCard
import com.nexo.tool.core.ui.theme.NexoTeal
import com.nexo.tool.core.ui.theme.NexoTealDeep
import com.nexo.tool.core.ui.theme.NexoViolet
import com.nexo.tool.core.ui.theme.NexoVioletBright
import com.nexo.tool.feature.audiostudio.api.AudioStudioUiEvent
import com.nexo.tool.feature.audiostudio.api.AudioStudioUiState
import com.nexo.tool.feature.audiostudio.impl.components.AudioId3CoverCard
import com.nexo.tool.feature.audiostudio.impl.components.AudioNormalizeToggleCard
import com.nexo.tool.feature.audiostudio.impl.components.AudioOutputFormatBadge
import com.nexo.tool.feature.audiostudio.impl.components.AudioPlaybackController
import com.nexo.tool.feature.audiostudio.impl.components.AudioSourceFileCard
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

    AudioPlaybackController(state = state, onEvent = onEvent, computeFadeGain = computeFadeGain)

    val openMediaPicker = { mediaPickerLauncher.launch(arrayOf("audio/*", "video/mp4")) }
    val isMp3Source = state.sourceFileName.lowercase().endsWith(".mp3")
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
                onClick = openMediaPicker,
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

        state.errorMessage?.let { err ->
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
                    .testTag("audio_error_banner")
            ) {
                Row(
                    modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ErrorOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = { onEvent(AudioStudioUiEvent.DismissError) }) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.action_close),
                            tint = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                }
            }
        }

        if (!state.hasRealSource) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                contentAlignment = Alignment.Center
            ) {
                if (state.isLoadingSource) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = stringResource(R.string.media_loading_info),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    NexoEmptyStateCard(
                        icon = Icons.Rounded.GraphicEq,
                        title = stringResource(R.string.audio_empty_title),
                        description = stringResource(R.string.audio_empty_body),
                        actionLabel = stringResource(R.string.audio_pick_file),
                        actionIcon = Icons.Rounded.AudioFile,
                        actionTestTag = "audio_empty_pick_button",
                        accentStart = NexoTealDeep,
                        accentEnd = NexoTeal,
                        onAction = openMediaPicker,
                        modifier = Modifier.testTag("audio_empty_card")
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item { AudioSourceFileCard(state = state, onChangeMedia = openMediaPicker) }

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
                                    modifier = Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.secondary),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                        contentDescription = stringResource(R.string.cd_play_pause),
                                        tint = MaterialTheme.colorScheme.onSecondary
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
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
                        Text(
                            text = stringResource(R.string.audio_fade_preview_note),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                item {
                    AudioNormalizeToggleCard(
                        checked = state.normalizeAudio,
                        onToggle = { onEvent(AudioStudioUiEvent.ToggleNormalizeAudio) }
                    )
                }

                item {
                    AudioOutputFormatBadge(
                        isMp3Source = isMp3Source,
                        usesDspReencode = state.usesDspReencode
                    )
                }

                item {
                    AudioId3CoverCard(
                        state = state,
                        onOpenId3Dialog = { onEvent(AudioStudioUiEvent.SetId3DialogVisible(true)) },
                        onPickCover = {
                            coverPickerLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        }
                    )
                }
            }
        }

        Box(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
            val exportExt = if (!state.usesDspReencode && isMp3Source) "MP3" else "M4A"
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
                    text = if (state.hasRealSource) {
                        "${stringResource(R.string.audio_export_cta)} ($exportExt)"
                    } else stringResource(R.string.audio_pick_file_first),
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
