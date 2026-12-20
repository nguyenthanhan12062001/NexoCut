package com.nexo.tool.core.ui.components

import android.media.MediaPlayer
import android.net.Uri
import android.widget.VideoView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.nexo.tool.core.ui.R
import java.io.File
import kotlinx.coroutines.delay

@Composable
fun MediaOutputPreviewDialog(
    fileName: String,
    filePath: String,
    isVideo: Boolean,
    onDismiss: () -> Unit,
    onShare: (() -> Unit)? = null
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("queue_output_preview_dialog"),
        title = {
            Column {
                Text(
                    text = stringResource(R.string.queue_preview_title),
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    text = fileName,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        text = {
            if (isVideo) {
                VideoOutputPlayer(filePath = filePath)
            } else {
                AudioOutputPlayer(filePath = filePath)
            }
        },
        dismissButton = if (onShare != null) {
            {
                TextButton(
                    onClick = onShare,
                    modifier = Modifier.testTag("queue_preview_share_button")
                ) {
                    Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.action_share))
                }
            }
        } else null,
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("queue_preview_close_button")
            ) {
                Text(stringResource(R.string.action_close))
            }
        }
    )
}

@Composable
private fun VideoOutputPlayer(filePath: String) {
    var videoView by remember { mutableStateOf<VideoView?>(null) }
    var isPlaying by remember { mutableStateOf(false) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var positionMs by remember { mutableLongStateOf(0L) }

    DisposableEffect(filePath) {
        onDispose {
            runCatching { videoView?.stopPlayback() }
            videoView = null
        }
    }

    LaunchedEffect(videoView, isPlaying) {
        while (isPlaying) {
            val view = videoView
            if (view != null) {
                positionMs = runCatching { view.currentPosition.toLong() }.getOrDefault(positionMs)
                if (!view.isPlaying && durationMs > 0L && positionMs >= durationMs - 200L) {
                    isPlaying = false
                }
            }
            delay(200L)
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(14.dp))
                .background(Color.Black),
            contentAlignment = Alignment.Center
        ) {
            AndroidView(
                factory = { ctx ->
                    VideoView(ctx).apply {
                        setVideoURI(resolvePlaybackUri(filePath))
                        setOnPreparedListener { mp ->
                            durationMs = mp.duration.toLong().coerceAtLeast(0L)
                            start()
                            isPlaying = true
                        }
                        setOnCompletionListener {
                            isPlaying = false
                            positionMs = 0L
                        }
                        setOnErrorListener { _, _, _ ->
                            isPlaying = false
                            true
                        }
                        videoView = this
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
        }
        PlaybackScrubberRow(
            isPlaying = isPlaying,
            positionMs = positionMs,
            durationMs = durationMs,
            onTogglePlay = {
                val view = videoView ?: return@PlaybackScrubberRow
                if (view.isPlaying) {
                    runCatching { view.pause() }
                    isPlaying = false
                } else {
                    runCatching { view.start() }
                    isPlaying = true
                }
            },
            onSeek = { targetMs ->
                positionMs = targetMs
                runCatching { videoView?.seekTo(targetMs.toInt()) }
            }
        )
    }
}

@Composable
private fun AudioOutputPlayer(filePath: String) {
    val context = LocalContext.current
    var mediaPlayer by remember { mutableStateOf<MediaPlayer?>(null) }
    var isPrepared by remember(filePath) { mutableStateOf(false) }
    var isPlaying by remember { mutableStateOf(false) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var positionMs by remember { mutableLongStateOf(0L) }

    DisposableEffect(filePath) {
        val mp = runCatching {
            MediaPlayer().apply {
                setDataSource(context, resolvePlaybackUri(filePath))
                setOnPreparedListener {
                    isPrepared = true
                    durationMs = it.duration.toLong().coerceAtLeast(0L)
                    runCatching { it.start() }
                    isPlaying = true
                }
                setOnCompletionListener {
                    isPlaying = false
                    positionMs = 0L
                }
                setOnErrorListener { _, _, _ ->
                    isPlaying = false
                    true
                }
                prepareAsync()
            }
        }.getOrNull()
        mediaPlayer = mp
        onDispose {
            runCatching { mp?.stop() }
            runCatching { mp?.release() }
            if (mediaPlayer === mp) mediaPlayer = null
            isPrepared = false
        }
    }

    LaunchedEffect(mediaPlayer, isPrepared, isPlaying) {
        val mp = mediaPlayer ?: return@LaunchedEffect
        if (!isPrepared) return@LaunchedEffect
        while (isPlaying) {
            positionMs = runCatching { mp.currentPosition.toLong() }.getOrDefault(positionMs)
            delay(150L)
        }
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(64.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.secondaryContainer),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.MusicNote,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.size(32.dp)
            )
        }
        Spacer(modifier = Modifier.height(12.dp))
        PlaybackScrubberRow(
            isPlaying = isPlaying,
            positionMs = positionMs,
            durationMs = durationMs,
            onTogglePlay = {
                val mp = mediaPlayer ?: return@PlaybackScrubberRow
                if (!isPrepared) return@PlaybackScrubberRow
                if (isPlaying) {
                    runCatching { mp.pause() }
                    isPlaying = false
                } else {
                    runCatching { mp.start() }
                    isPlaying = true
                }
            },
            onSeek = { targetMs ->
                positionMs = targetMs
                if (isPrepared) {
                    runCatching { mediaPlayer?.seekTo(targetMs.toInt()) }
                }
            }
        )
    }
}

@Composable
private fun PlaybackScrubberRow(
    isPlaying: Boolean,
    positionMs: Long,
    durationMs: Long,
    onTogglePlay: () -> Unit,
    onSeek: (Long) -> Unit
) {
    val safeDuration = durationMs.coerceAtLeast(1L)
    val fraction = (positionMs.toFloat() / safeDuration).coerceIn(0f, 1f)
    Column(modifier = Modifier.fillMaxWidth()) {
        Slider(
            value = fraction,
            onValueChange = { onSeek((it * safeDuration).toLong()) },
            colors = SliderDefaults.colors(
                thumbColor = MaterialTheme.colorScheme.secondary,
                activeTrackColor = MaterialTheme.colorScheme.secondary
            )
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = formatMmSs(positionMs),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            IconButton(
                onClick = onTogglePlay,
                modifier = Modifier.testTag("queue_preview_play_pause_button")
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.secondary),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = stringResource(R.string.cd_play_pause),
                        tint = MaterialTheme.colorScheme.onSecondary
                    )
                }
            }
            Text(
                text = formatMmSs(durationMs),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

private fun formatMmSs(ms: Long): String {
    val sec = ms.coerceAtLeast(0L) / 1_000L
    return "%02d:%02d".format(sec / 60L, sec % 60L)
}

private fun resolvePlaybackUri(location: String): Uri =
    if (location.startsWith("content://") || location.startsWith("file://")) {
        Uri.parse(location)
    } else {
        Uri.fromFile(File(location))
    }
