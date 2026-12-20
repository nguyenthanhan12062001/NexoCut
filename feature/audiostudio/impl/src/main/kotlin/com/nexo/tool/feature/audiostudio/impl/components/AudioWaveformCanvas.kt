package com.nexo.tool.feature.audiostudio.impl.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.nexo.tool.core.ui.theme.NexoVioletBright

@Composable
internal fun AudioWaveformCanvas(
    peaks: List<Float>,
    startFraction: Float,
    endFraction: Float,
    playheadFraction: Float = -1f,
    modifier: Modifier = Modifier
) {
    val activeColor = MaterialTheme.colorScheme.secondary
    val inactiveColor = MaterialTheme.colorScheme.outline
    val highlightFill = activeColor.copy(alpha = 0.14f)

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
        drawLine(color = activeColor, start = Offset(startX, 0f), end = Offset(startX, size.height), strokeWidth = 4f)
        drawLine(color = NexoVioletBright, start = Offset(endX, 0f), end = Offset(endX, size.height), strokeWidth = 4f)

        // Live playhead cursor
        if (playheadFraction in 0f..1f) {
            val px = size.width * playheadFraction
            drawLine(color = Color.White, start = Offset(px, 0f), end = Offset(px, size.height), strokeWidth = 3f)
            drawCircle(color = Color.White, radius = 6f, center = Offset(px, 8f))
        }
    }
}
