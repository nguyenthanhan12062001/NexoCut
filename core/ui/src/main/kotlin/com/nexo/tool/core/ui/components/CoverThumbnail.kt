package com.nexo.tool.core.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.nexo.tool.core.model.CoverRef
import com.nexo.tool.core.model.CoverSourceKind
import com.nexo.tool.core.ui.theme.NexoBlueAccent
import com.nexo.tool.core.ui.theme.NexoTeal
import com.nexo.tool.core.ui.theme.NexoViolet
import java.io.File
import java.io.InputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Renders either a user-selected Photo Picker URI / cached thumbnail (downsampled off the Main thread),
 * an extracted fallback video frame when [fallbackMediaUriString] is provided, or a clean placeholder badge.
 */
@Composable
fun CoverThumbnail(
    cover: CoverRef,
    contentDescription: String,
    modifier: Modifier = Modifier,
    isAudioFallback: Boolean = false,
    fallbackMediaUriString: String? = null
) {
    val context = LocalContext.current
    val decodedBitmap by produceState<Bitmap?>(
        initialValue = null,
        cover.uriString,
        cover.kind,
        fallbackMediaUriString
    ) {
        value = withContext(Dispatchers.IO) {
            val coverBmp = if (cover.kind == CoverSourceKind.URI && !cover.uriString.isNullOrBlank()) {
                decodeSampledImage(context, cover.uriString!!, maxSidePx = 512)
            } else {
                null
            }
            coverBmp ?: fallbackMediaUriString
                ?.takeIf { !isAudioFallback && it.isNotBlank() }
                ?.let { extractFallbackVideoThumb(context, it, maxSidePx = 360) }
        }
    }

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        when {
            decodedBitmap != null -> {
                Image(
                    bitmap = decodedBitmap!!.asImageBitmap(),
                    contentDescription = contentDescription,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            isAudioFallback -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.linearGradient(
                                colors = listOf(NexoBlueAccent, NexoTeal)
                            )
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MusicNote,
                        contentDescription = contentDescription,
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(26.dp)
                    )
                }
            }
            else -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.linearGradient(
                                colors = listOf(NexoViolet.copy(alpha = 0.25f), MaterialTheme.colorScheme.surfaceVariant)
                            )
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AddPhotoAlternate,
                        contentDescription = contentDescription,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }
    }
}

private fun decodeSampledImage(context: Context, uriString: String, maxSidePx: Int): Bitmap? =
    runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        openUriStream(context, uriString)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        var longest = maxOf(bounds.outWidth, bounds.outHeight)
        while (longest / 2 >= maxSidePx && sample < 32) {
            sample *= 2
            longest /= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        openUriStream(context, uriString)?.use { BitmapFactory.decodeStream(it, null, opts) }
    }.getOrNull()

private fun openUriStream(context: Context, uriString: String): InputStream? {
    val uri = Uri.parse(uriString)
    if (uri.scheme == "file" && !uri.path.isNullOrBlank()) {
        val f = File(uri.path!!)
        if (f.exists()) return f.inputStream()
    } else if (uri.scheme == null && uriString.startsWith("/")) {
        val f = File(uriString)
        if (f.exists()) return f.inputStream()
    }
    return context.contentResolver.openInputStream(uri)
}

private fun extractFallbackVideoThumb(context: Context, mediaUriString: String, maxSidePx: Int): Bitmap? =
    runCatching {
        val retriever = MediaMetadataRetriever()
        try {
            val uri = Uri.parse(mediaUriString)
            if (uri.scheme == "file" && !uri.path.isNullOrBlank()) {
                retriever.setDataSource(uri.path)
            } else if (uri.scheme == null && mediaUriString.startsWith("/")) {
                retriever.setDataSource(mediaUriString)
            } else {
                retriever.setDataSource(context, uri)
            }
            val raw = retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: retriever.getFrameAtTime(-1L)
                ?: return@runCatching null
            val maxSide = maxOf(raw.width, raw.height)
            if (maxSide > maxSidePx) {
                val ratio = maxSidePx.toFloat() / maxSide.toFloat()
                val scaled = Bitmap.createScaledBitmap(
                    raw,
                    (raw.width * ratio).toInt().coerceAtLeast(1),
                    (raw.height * ratio).toInt().coerceAtLeast(1),
                    true
                )
                if (scaled !== raw) raw.recycle()
                scaled
            } else {
                raw
            }
        } finally {
            runCatching { retriever.release() }
        }
    }.getOrNull()

