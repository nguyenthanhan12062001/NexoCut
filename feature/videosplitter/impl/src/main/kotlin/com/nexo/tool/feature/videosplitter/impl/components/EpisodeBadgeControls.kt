package com.nexo.tool.feature.videosplitter.impl.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import com.nexo.tool.core.model.EpisodeBadgeTemplate
import com.nexo.tool.core.ui.R
import com.nexo.tool.core.ui.theme.NexoTeal
import com.nexo.tool.core.ui.theme.NexoViolet

@Composable
internal fun BadgeSectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
internal fun BadgeOptionChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    tag: String,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        color = if (selected) NexoViolet.copy(alpha = 0.22f) else MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, if (selected) NexoViolet else MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier.heightIn(min = 48.dp).testTag(tag)
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium),
                color = if (selected) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
internal fun BadgeToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onToggle: (Boolean) -> Unit,
    tag: String
) {
    Surface(
        onClick = { onToggle(!checked) },
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(checked = checked, onCheckedChange = onToggle, modifier = Modifier.testTag(tag))
        }
    }
}

@Composable
internal fun BadgeColorSwatchRow(
    title: String,
    selectedArgb: Int?,
    onSelect: (Int?) -> Unit,
    tagPrefix: String
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        BadgeSectionLabel(title)
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BadgeOptionChip(
                label = stringResource(R.string.badge_color_auto),
                selected = selectedArgb == null,
                onClick = { onSelect(null) },
                tag = "${tagPrefix}_auto"
            )
            BadgeColorSwatches.forEach { argb ->
                val isSelected = selectedArgb == argb
                val isLight = argb == 0xFFFFFFFF.toInt() || argb == 0xFFFACC15.toInt()
                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(Color(argb))
                        .border(if (isSelected) 2.5.dp else 1.dp, if (isSelected) NexoTeal else MaterialTheme.colorScheme.outline, CircleShape)
                        .clickable { onSelect(argb) }
                        .testTag("${tagPrefix}_${argb.toUInt().toString(16)}"),
                    contentAlignment = Alignment.Center
                ) {
                    if (isSelected) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = null,
                            tint = if (isLight) Color.Black else Color.White,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun episodeBadgeTemplateLabel(template: EpisodeBadgeTemplate): String = when (template) {
    EpisodeBadgeTemplate.MINIMAL_PILL -> stringResource(R.string.badge_tpl_minimal_pill)
    EpisodeBadgeTemplate.GLASS_BADGE -> stringResource(R.string.badge_tpl_glass_badge)
    EpisodeBadgeTemplate.CORNER_TEXT -> stringResource(R.string.badge_tpl_corner_text)
    EpisodeBadgeTemplate.STUDIO_GRADIENT -> stringResource(R.string.badge_tpl_studio_gradient)
    EpisodeBadgeTemplate.YELLOW_PUNCH -> stringResource(R.string.badge_tpl_yellow_punch)
    EpisodeBadgeTemplate.CRIMSON_TAG -> stringResource(R.string.badge_tpl_crimson_tag)
    EpisodeBadgeTemplate.NEON_FRAME -> stringResource(R.string.badge_tpl_neon_frame)
    EpisodeBadgeTemplate.BIG_POSTER -> stringResource(R.string.badge_tpl_big_poster)
    EpisodeBadgeTemplate.DOUBLE_BORDER_STAMP -> stringResource(R.string.badge_tpl_double_stamp)
    EpisodeBadgeTemplate.PROGRESS_FRACTION -> stringResource(R.string.badge_tpl_progress_fraction)
}
