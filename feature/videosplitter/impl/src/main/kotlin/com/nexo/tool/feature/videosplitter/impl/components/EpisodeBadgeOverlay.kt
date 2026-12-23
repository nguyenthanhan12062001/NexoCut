package com.nexo.tool.feature.videosplitter.impl.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexo.tool.core.model.EpisodeBadgeConfig
import com.nexo.tool.core.model.EpisodeBadgePosition
import com.nexo.tool.core.model.EpisodeBadgeTemplate
import com.nexo.tool.core.ui.theme.JetBrainsMonoFamily
import com.nexo.tool.core.ui.theme.NexoTeal
import com.nexo.tool.core.ui.theme.NexoViolet
import com.nexo.tool.core.ui.theme.PlusJakartaSansFamily

internal val BadgeColorSwatches: List<Int> = listOf(
    0xFFFFFFFF.toInt(),
    0xFF0F172A.toInt(),
    0xFF7C5CFF.toInt(),
    0xFF2DD4BF.toInt(),
    0xFFFACC15.toInt(),
    0xFFEF4444.toInt(),
    0xFF3B82F6.toInt(),
    0xFFF97316.toInt(),
    0xFFEC4899.toInt(),
    0xFF22C55E.toInt()
)

@Composable
internal fun EpisodeBadgeOverlay(
    config: EpisodeBadgeConfig,
    segmentIndex: Int,
    totalSegments: Int,
    modifier: Modifier = Modifier,
    compactPreview: Boolean = false
) {
    val alignment = when (config.position) {
        EpisodeBadgePosition.TOP_LEFT -> Alignment.TopStart
        EpisodeBadgePosition.TOP_RIGHT -> Alignment.TopEnd
        EpisodeBadgePosition.CENTER -> Alignment.Center
        EpisodeBadgePosition.BOTTOM_LEFT -> Alignment.BottomStart
        EpisodeBadgePosition.BOTTOM_RIGHT -> Alignment.BottomEnd
    }
    val pad: Dp = if (compactPreview) 3.dp else 6.dp
    Box(
        modifier = modifier.padding(
            start = pad,
            end = pad,
            top = pad,
            bottom = if (config.position == EpisodeBadgePosition.BOTTOM_LEFT || config.position == EpisodeBadgePosition.BOTTOM_RIGHT) {
                pad + (if (compactPreview) 1.dp else 4.dp)
            } else pad
        ),
        contentAlignment = alignment
    ) {
        EpisodeBadgePill(
            config = config,
            segmentIndex = segmentIndex,
            totalSegments = totalSegments,
            compact = compactPreview
        )
    }
}

@Composable
internal fun EpisodeBadgePill(
    config: EpisodeBadgeConfig,
    segmentIndex: Int,
    totalSegments: Int,
    compact: Boolean = false,
    modifier: Modifier = Modifier
) {
    val label = config.resolveLabel(segmentIndex, totalSegments)
    val scale = config.size.scaleFactor
    val baseSp = (if (compact) 7.2f else 10.5f) * scale.coerceIn(0.78f, if (compact) 1.05f else 1.28f)
    val fontFamily = if (
        config.template == EpisodeBadgeTemplate.PROGRESS_FRACTION ||
        config.template == EpisodeBadgeTemplate.DOUBLE_BORDER_STAMP
    ) JetBrainsMonoFamily else PlusJakartaSansFamily

    val bgColor = Color(config.resolvedBgArgb)
    val textColor = Color(config.resolvedTextArgb)
    val accentColor = Color(config.template.defaultAccentArgb)
    val useCustomBg = config.bgColorArgb != null

    val shape = when (config.template) {
        EpisodeBadgeTemplate.MINIMAL_PILL,
        EpisodeBadgeTemplate.STUDIO_GRADIENT,
        EpisodeBadgeTemplate.GLASS_BADGE -> RoundedCornerShape(50)
        EpisodeBadgeTemplate.CRIMSON_TAG,
        EpisodeBadgeTemplate.DOUBLE_BORDER_STAMP -> RoundedCornerShape(3.dp)
        else -> RoundedCornerShape(6.dp)
    }

    val bgModifier = when {
        config.template == EpisodeBadgeTemplate.CORNER_TEXT && !useCustomBg -> Modifier
        config.template == EpisodeBadgeTemplate.STUDIO_GRADIENT && !useCustomBg ->
            Modifier
                .clip(shape)
                .background(Brush.linearGradient(listOf(NexoViolet, NexoTeal)))
        else -> Modifier
            .clip(shape)
            .background(bgColor)
    }

    val borderModifier = when (config.template) {
        EpisodeBadgeTemplate.GLASS_BADGE -> Modifier.border(BorderStroke(1.dp, Color.White.copy(alpha = 0.65f)), shape)
        EpisodeBadgeTemplate.NEON_FRAME -> Modifier.border(BorderStroke(1.2.dp, accentColor), shape)
        EpisodeBadgeTemplate.DOUBLE_BORDER_STAMP -> Modifier
            .border(BorderStroke(1.dp, accentColor), shape)
            .padding(2.dp)
            .border(BorderStroke(0.6.dp, accentColor.copy(alpha = 0.7f)), shape)
        else -> Modifier
    }

    val textShadow = if (config.template == EpisodeBadgeTemplate.CORNER_TEXT) {
        Shadow(color = Color.Black.copy(alpha = 0.85f), offset = Offset(0f, 1.5f), blurRadius = 4f)
    } else null

    val padH = if (compact) 4.dp else 7.dp
    val padV = if (compact) 2.dp else 3.dp

    Column(
        modifier = modifier
            .then(bgModifier)
            .then(borderModifier)
            .padding(horizontal = padH, vertical = padV),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(1.dp)
    ) {
        if (config.template == EpisodeBadgeTemplate.BIG_POSTER && label.secondaryText.isNotEmpty()) {
            Text(
                text = label.secondaryText,
                style = TextStyle(
                    fontFamily = PlusJakartaSansFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = (baseSp * 0.62f).sp,
                    color = if (config.textColorArgb != null) textColor else accentColor,
                    letterSpacing = 0.8.sp
                ),
                maxLines = 1
            )
            Text(
                text = label.primaryText,
                style = TextStyle(
                    fontFamily = PlusJakartaSansFamily,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = (baseSp * 1.45f).sp,
                    color = textColor,
                    lineHeight = (baseSp * 1.45f).sp
                ),
                maxLines = 1
            )
        } else {
            Text(
                text = label.primaryText,
                style = TextStyle(
                    fontFamily = fontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = baseSp.sp,
                    color = textColor,
                    shadow = textShadow
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (config.template == EpisodeBadgeTemplate.PROGRESS_FRACTION) {
            Box(
                modifier = Modifier
                    .width(if (compact) 28.dp else 44.dp)
                    .height(2.dp)
                    .clip(RoundedCornerShape(1.dp))
                    .background(Color.White.copy(alpha = 0.3f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(label.progressRatio.coerceIn(0.15f, 1f))
                        .height(2.dp)
                        .background(Brush.horizontalGradient(listOf(NexoViolet, NexoTeal)))
                )
            }
        }
    }
}
