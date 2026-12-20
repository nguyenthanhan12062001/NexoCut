package com.nexo.tool.feature.videosplitter.impl.components

import android.net.Uri
import android.widget.VideoView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.nexo.tool.core.common.TimeFormatter
import com.nexo.tool.core.model.VideoSegment
import com.nexo.tool.core.ui.R
import com.nexo.tool.core.ui.theme.NexoViolet
import com.nexo.tool.core.ui.theme.NexoVioletBright
import com.nexo.tool.core.ui.theme.NexoVioletDeep
import kotlinx.coroutines.delay
import kotlin.math.abs

@Composable
internal fun VideoPreviewCard(
    sourceUriString: String?,
    playheadMs: Long,
    totalDurationMs: Long,
    isPlaying: Boolean,
    onTogglePlay: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onPlayheadTick: (Long, Boolean) -> Unit,
    onPickVideo: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(20.dp))
                .background(Color.Black)
                .clickable(enabled = sourceUriString != null, onClick = onTogglePlay)
        ) {
            if (sourceUriString.isNullOrBlank()) {
                Image(
                    painter = painterResource(id = R.drawable.sample_video_sunset),
                    contentDescription = stringResource(R.string.cd_video_preview),
                    contentScale = ContentScale.Crop,
                    alpha = 0.5f,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.4f))
                )
                Button(
                    onClick = onPickVideo,
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = NexoViolet),
                    modifier = Modifier
                        .align(Alignment.Center)
                        .testTag("splitter_pick_video_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.VideoLibrary,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.splitter_pick_video))
                }
            } else {
                var videoViewRef by remember { mutableStateOf<VideoView?>(null) }
                var isPrepared by remember(sourceUriString) { mutableStateOf(false) }

                AndroidView(
                    factory = { ctx ->
                        VideoView(ctx).apply {
                            setOnPreparedListener { mp ->
                                isPrepared = true
                                mp.isLooping = false
                                seekTo(playheadMs.toInt().coerceAtLeast(0))
                                if (isPlaying) start()
                            }
                            setOnCompletionListener {
                                onPlayheadTick(totalDurationMs, false)
                            }
                            setVideoURI(Uri.parse(sourceUriString))
                            videoViewRef = this
                        }
                    },
                    update = { view ->
                        videoViewRef = view
                        if (isPrepared) {
                            if (abs(view.currentPosition - playheadMs.toInt()) > 1_200) {
                                view.seekTo(playheadMs.toInt().coerceAtLeast(0))
                            }
                            if (isPlaying && !view.isPlaying) view.start()
                            else if (!isPlaying && view.isPlaying) view.pause()
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )

                DisposableEffect(sourceUriString) {
                    onDispose {
                        videoViewRef?.stopPlayback()
                    }
                }

                LaunchedEffect(isPlaying, isPrepared, sourceUriString) {
                    while (isPlaying && isPrepared) {
                        val v = videoViewRef
                        if (v != null && v.isPlaying) {
                            onPlayheadTick(v.currentPosition.toLong(), true)
                        }
                        delay(200L)
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.45f))
                            )
                        )
                )
                if (!isPlaying) {
                    Box(
                        modifier = Modifier
                            .size(58.dp)
                            .align(Alignment.Center)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.55f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = stringResource(R.string.cd_play_pause),
                            tint = Color.White,
                            modifier = Modifier.size(34.dp)
                        )
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .align(Alignment.BottomEnd)
                            .padding(10.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.55f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Pause,
                            contentDescription = stringResource(R.string.cd_play_pause),
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                Text(
                    text = "${TimeFormatter.formatMmSs(playheadMs)} / ${TimeFormatter.formatMmSs(totalDurationMs)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                        .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }

        if (!sourceUriString.isNullOrBlank()) {
            Slider(
                value = (playheadMs.toFloat() / totalDurationMs.coerceAtLeast(1L)).coerceIn(0f, 1f),
                onValueChange = { fraction -> onSeekTo((fraction * totalDurationMs).toLong()) },
                colors = SliderDefaults.colors(
                    thumbColor = MaterialTheme.colorScheme.primary,
                    activeTrackColor = MaterialTheme.colorScheme.primary
                ),
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
internal fun OverlapTimelineStrip(
    totalDurationMs: Long,
    overlapMs: Long,
    segments: List<VideoSegment>
) {
    val overlapSeconds = (overlapMs / 1000L).toInt()
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Surface(color = NexoViolet, shape = RoundedCornerShape(12.dp)) {
                Text(
                    text = stringResource(R.string.splitter_overlap_badge, overlapSeconds),
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                )
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            segments.forEachIndexed { idx, seg ->
                val weight = (seg.coreDurationMs.toFloat() / totalDurationMs.coerceAtLeast(1L)).coerceAtLeast(0.08f)
                Box(
                    modifier = Modifier
                        .weight(weight)
                        .fillMaxHeight()
                        .background(
                            if (idx % 2 == 0) NexoVioletDeep.copy(alpha = 0.55f)
                            else NexoViolet.copy(alpha = 0.45f)
                        )
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.sample_video_sunset),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        alpha = 0.55f,
                        modifier = Modifier.fillMaxSize()
                    )
                    if (seg.appliedOverlapMs > 0L) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .width(14.dp)
                                .align(Alignment.CenterStart)
                                .background(NexoVioletBright.copy(alpha = 0.72f))
                        )
                    }
                    Text(
                        text = "${seg.index}",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .background(Color.Black.copy(alpha = 0.45f), CircleShape)
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(text = "00:00", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (segments.size > 1) {
                Text(
                    text = TimeFormatter.formatMmSs(segments[1].coreStartMs),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Text(
                text = TimeFormatter.formatMmSs(totalDurationMs),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
