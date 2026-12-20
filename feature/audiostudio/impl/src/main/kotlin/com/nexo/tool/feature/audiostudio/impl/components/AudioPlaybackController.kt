package com.nexo.tool.feature.audiostudio.impl.components

import android.media.MediaPlayer
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.nexo.tool.feature.audiostudio.api.AudioStudioUiEvent
import com.nexo.tool.feature.audiostudio.api.AudioStudioUiState
import kotlin.math.abs
import kotlinx.coroutines.delay

@Composable
internal fun AudioPlaybackController(
    state: AudioStudioUiState,
    onEvent: (AudioStudioUiEvent) -> Unit,
    computeFadeGain: (Long) -> Float
) {
    val context = LocalContext.current
    val latestState by rememberUpdatedState(state)
    val latestOnEvent by rememberUpdatedState(onEvent)
    val latestComputeFadeGain by rememberUpdatedState(computeFadeGain)

    var mediaPlayer by remember { mutableStateOf<MediaPlayer?>(null) }
    var isPrepared by remember(state.sourceUriString) { mutableStateOf(false) }

    DisposableEffect(state.sourceUriString) {
        val uriStr = state.sourceUriString
        var mp: MediaPlayer? = null
        if (!uriStr.isNullOrBlank()) {
            mp = runCatching {
                MediaPlayer().apply {
                    setDataSource(context, Uri.parse(uriStr))
                    setOnPreparedListener {
                        isPrepared = true
                        val current = latestState
                        runCatching { seekTo(current.playheadMs.toInt().coerceAtLeast(0)) }
                        if (current.isPlaying) runCatching { start() }
                    }
                    setOnCompletionListener {
                        latestOnEvent(AudioStudioUiEvent.UpdatePlayhead(latestState.trimStartMs, false))
                    }
                    setOnErrorListener { _, _, _ ->
                        latestOnEvent(AudioStudioUiEvent.UpdatePlayhead(latestState.trimStartMs, false))
                        true
                    }
                    prepareAsync()
                }
            }.getOrNull()
            mediaPlayer = mp
        }
        onDispose {
            runCatching { mp?.stop() }
            runCatching { mp?.release() }
            if (mediaPlayer === mp) mediaPlayer = null
            isPrepared = false
        }
    }

    LaunchedEffect(state.isPlaying, isPrepared) {
        val mp = mediaPlayer ?: return@LaunchedEffect
        if (!isPrepared) return@LaunchedEffect
        if (state.isPlaying) {
            val targetStart = latestState.playheadMs.toInt().coerceAtLeast(0)
            val currentPos = runCatching { mp.currentPosition }.getOrDefault(targetStart)
            if (abs(currentPos - targetStart) > 500) {
                runCatching { mp.seekTo(targetStart) }
            }
            if (runCatching { !mp.isPlaying }.getOrDefault(true)) {
                runCatching { mp.start() }
            }
            while (latestState.isPlaying) {
                val snap = latestState
                val pos = runCatching { mp.currentPosition.toLong() }.getOrDefault(snap.playheadMs)
                val gain = latestComputeFadeGain(pos).coerceIn(0f, 1f)
                runCatching { mp.setVolume(gain, gain) }
                if (pos >= snap.trimEndMs) {
                    runCatching { mp.pause() }
                    latestOnEvent(AudioStudioUiEvent.UpdatePlayhead(snap.trimStartMs, false))
                    break
                } else {
                    latestOnEvent(AudioStudioUiEvent.UpdatePlayhead(pos, true))
                }
                delay(120L)
            }
        } else {
            if (runCatching { mp.isPlaying }.getOrDefault(false)) {
                runCatching { mp.pause() }
            }
        }
    }
}
