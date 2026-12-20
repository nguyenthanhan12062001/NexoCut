package com.nexo.tool.feature.audiostudio.impl

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.nexo.tool.core.common.TimeFormatter
import com.nexo.tool.core.model.AudioOutputFormat
import com.nexo.tool.core.model.CoverRef
import com.nexo.tool.core.model.CoverSourceKind
import com.nexo.tool.core.ui.components.CoverThumbnail
import com.nexo.tool.core.ui.theme.NexoTeal
import com.nexo.tool.core.ui.theme.NexoViolet
import com.nexo.tool.core.ui.theme.NexoVioletBright
import com.nexo.tool.core.ui.theme.StudioBg
import com.nexo.tool.core.ui.theme.StudioBorder
import com.nexo.tool.core.ui.theme.StudioSurface
import com.nexo.tool.feature.audiostudio.api.AudioStudioUiEvent
import com.nexo.tool.feature.audiostudio.api.AudioStudioUiState

@Composable
fun AudioStudioScreen(
    state: AudioStudioUiState,
    onEvent: (AudioStudioUiEvent) -> Unit,
    onBack: () -> Unit,
    onShowHelp: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler { onBack() }

    val coverPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            onEvent(AudioStudioUiEvent.UpdateCover(CoverRef(CoverSourceKind.URI, uri.toString())))
        }
    }

    val startFraction = (state.trimStartMs.toFloat() / state.totalDurationMs.coerceAtLeast(1L)).coerceIn(0f, 1f)
    val endFraction = (state.trimEndMs.toFloat() / state.totalDurationMs.coerceAtLeast(1L)).coerceIn(0f, 1f)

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
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Surface(
                    color = StudioSurface,
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(1.dp, StudioBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CoverThumbnail(
                            cover = CoverRef(),
                            contentDescription = state.sourceFileName,
                            isAudioFallback = true,
                            modifier = Modifier
                                .size(50.dp)
                                .clip(RoundedCornerShape(12.dp))
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = state.sourceFileName,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            Text(
                                text = state.sourceSpecLabel,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Surface(
                            color = NexoViolet,
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text(
                                text = "MP4",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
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
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(110.dp)
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = TimeFormatter.formatMmSsTenths(state.trimStartMs),
                            style = MaterialTheme.typography.labelSmall,
                            color = NexoTeal
                        )
                        Text(
                            text = "Đoạn chọn: ${TimeFormatter.formatMmSsTenths(state.trimEndMs - state.trimStartMs)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = TimeFormatter.formatMmSsTenths(state.trimEndMs),
                            style = MaterialTheme.typography.labelSmall,
                            color = NexoTeal
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Bắt đầu", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Slider(
                                value = startFraction,
                                onValueChange = { onEvent(AudioStudioUiEvent.UpdateTrimStartFraction(it)) },
                                colors = SliderDefaults.colors(thumbColor = NexoTeal, activeTrackColor = NexoTeal)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Kết thúc", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    FadeCard(
                        title = stringResource(R.string.audio_fade_in),
                        durationSec = (state.fadeInMs / 1000L).toInt(),
                        isFadeOut = false,
                        onClick = { onEvent(AudioStudioUiEvent.CycleFadeIn) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("audio_fade_in_button")
                    )
                    FadeCard(
                        title = stringResource(R.string.audio_fade_out),
                        durationSec = (state.fadeOutMs / 1000L).toInt(),
                        isFadeOut = true,
                        onClick = { onEvent(AudioStudioUiEvent.CycleFadeOut) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("audio_fade_out_button")
                    )
                }
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = stringResource(R.string.audio_output_format),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AudioOutputFormat.entries.forEach { format ->
                            val selected = format == state.outputFormat
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(if (selected) NexoViolet else StudioSurface)
                                    .clickable { onEvent(AudioStudioUiEvent.SelectFormat(format)) }
                                    .padding(vertical = 12.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = format.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(R.string.audio_cover_id3),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Surface(
                        onClick = { onEvent(AudioStudioUiEvent.SetId3DialogVisible(true)) },
                        color = StudioSurface,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, StudioBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("audio_id3_card")
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(54.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable {
                                        coverPickerLauncher.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                        )
                                    }
                            ) {
                                CoverThumbnail(
                                    cover = state.cover,
                                    contentDescription = stringResource(R.string.cd_cover_thumbnail),
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = state.trackTitle,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                                Text(
                                    text = "${state.trackArtist} • ${state.trackAlbum}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                contentDescription = stringResource(R.string.action_edit),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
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
                onClick = { onEvent(AudioStudioUiEvent.RequestExportMp3) },
                shape = RoundedCornerShape(18.dp),
                colors = ButtonDefaults.buttonColors(containerColor = NexoTeal, contentColor = StudioBg),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .testTag("audio_export_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.MusicNote,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "${stringResource(R.string.audio_export_cta)} (${state.outputFormat.label})",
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

@Composable
private fun AudioWaveformCanvas(
    peaks: List<Float>,
    startFraction: Float,
    endFraction: Float,
    modifier: Modifier = Modifier
) {
    val activeColor = NexoTeal
    val inactiveColor = StudioBorder
    val highlightFill = NexoTeal.copy(alpha = 0.14f)

    Canvas(modifier = modifier.clip(RoundedCornerShape(14.dp))) {
        val barCount = if (peaks.isEmpty()) 48 else peaks.size
        val stepX = size.width / barCount
        val barW = (stepX * 0.6f).coerceAtLeast(2f)
        val startX = size.width * startFraction
        val endX = size.width * endFraction

        drawRect(
            color = highlightFill,
            topLeft = Offset(startX, 0f),
            size = Size((endX - startX).coerceAtLeast(0f), size.height)
        )

        for (i in 0 until barCount) {
            val amp = peaks.getOrElse(i) { 0.45f }.coerceIn(0.12f, 1f)
            val x = i * stepX + (stepX - barW) / 2f
            val h = amp * size.height * 0.8f
            val y = (size.height - h) / 2f
            val inside = (x + barW / 2f) in startX..endX
            drawRoundRect(
                color = if (inside) activeColor else inactiveColor,
                topLeft = Offset(x, y),
                size = Size(barW, h),
                cornerRadius = CornerRadius(barW / 2f, barW / 2f)
            )
        }

        // Trim handles
        drawLine(color = NexoTeal, start = Offset(startX, 0f), end = Offset(startX, size.height), strokeWidth = 4f)
        drawLine(color = NexoVioletBright, start = Offset(endX, 0f), end = Offset(endX, size.height), strokeWidth = 4f)
    }
}

@Composable
private fun FadeCard(
    title: String,
    durationSec: Int,
    isFadeOut: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        color = StudioSurface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, StudioBorder),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Canvas(modifier = Modifier.size(width = 44.dp, height = 30.dp)) {
                val path = Path().apply {
                    if (!isFadeOut) {
                        moveTo(0f, size.height)
                        cubicTo(size.width * 0.45f, size.height, size.width * 0.4f, 0f, size.width, 0f)
                    } else {
                        moveTo(0f, 0f)
                        cubicTo(size.width * 0.55f, 0f, size.width * 0.6f, size.height, size.width, size.height)
                    }
                }
                drawPath(path, color = NexoVioletBright, style = Stroke(width = 5f, cap = StrokeCap.Round))
            }
            Spacer(modifier = Modifier.width(10.dp))
            Column {
                Text(text = title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onBackground)
                Text(text = "${durationSec}s", style = MaterialTheme.typography.labelSmall, color = NexoTeal)
            }
        }
    }
}

@Composable
private fun Id3EditDialog(
    initialTitle: String,
    initialArtist: String,
    initialAlbum: String,
    onDismiss: () -> Unit,
    onSave: (String, String, String) -> Unit
) {
    var title by remember { mutableStateOf(initialTitle) }
    var artist by remember { mutableStateOf(initialArtist) }
    var album by remember { mutableStateOf(initialAlbum) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Sửa thẻ ID3v2") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Tiêu đề (TIT2)") }, singleLine = true)
                OutlinedTextField(value = artist, onValueChange = { artist = it }, label = { Text("Nghệ sĩ (TPE1)") }, singleLine = true)
                OutlinedTextField(value = album, onValueChange = { album = it }, label = { Text("Album (TALB)") }, singleLine = true)
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(title, artist, album) }) { Text("Lưu") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Hủy") }
        }
    )
}
