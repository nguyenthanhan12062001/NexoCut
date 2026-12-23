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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nexo.tool.core.model.EpisodeBadgeConfig
import com.nexo.tool.core.model.EpisodeBadgeFormat
import com.nexo.tool.core.model.EpisodeBadgePosition
import com.nexo.tool.core.model.EpisodeBadgeSize
import com.nexo.tool.core.model.EpisodeBadgeTemplate
import com.nexo.tool.core.ui.R
import com.nexo.tool.core.ui.theme.JetBrainsMonoFamily
import com.nexo.tool.core.ui.theme.NexoTeal
import com.nexo.tool.core.ui.theme.NexoViolet

@Composable
internal fun EpisodeBadgeCard(
    config: EpisodeBadgeConfig,
    totalSegments: Int,
    onToggleEnabled: (Boolean) -> Unit,
    onUpdateConfig: (EpisodeBadgeConfig) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, if (config.enabled) NexoViolet.copy(alpha = 0.7f) else MaterialTheme.colorScheme.outline),
        modifier = modifier.fillMaxWidth().testTag("episode_badge_card")
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier.size(38.dp).clip(RoundedCornerShape(11.dp))
                        .background(Brush.linearGradient(listOf(NexoViolet, NexoTeal))),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.badge_card_title),
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = stringResource(R.string.badge_card_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2
                    )
                }
                Switch(checked = config.enabled, onCheckedChange = onToggleEnabled, modifier = Modifier.testTag("episode_badge_enabled_switch"))
            }

            if (config.enabled) {
                SectionLabel(stringResource(R.string.badge_section_templates))
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    EpisodeBadgeTemplate.entries.forEach { template ->
                        val selected = config.template == template
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .width(78.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .border(
                                    width = if (selected) 2.dp else 1.dp,
                                    color = if (selected) NexoTeal else MaterialTheme.colorScheme.outline,
                                    shape = RoundedCornerShape(12.dp)
                                )
                                .clickable { onUpdateConfig(config.copy(template = template, bgColorArgb = null, textColorArgb = null)) }
                                .padding(4.dp)
                                .testTag("badge_template_${template.storageKey}")
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Brush.linearGradient(listOf(Color(0xFF1E293B), Color(0xFF334155)))),
                                contentAlignment = Alignment.Center
                            ) {
                                EpisodeBadgePill(
                                    config = config.copy(template = template, bgColorArgb = null, textColorArgb = null, size = EpisodeBadgeSize.SMALL),
                                    segmentIndex = 1,
                                    totalSegments = totalSegments.coerceAtLeast(8),
                                    compact = true
                                )
                            }
                            Text(
                                text = templateLabel(template),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (selected) NexoTeal else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 3.dp)
                            )
                        }
                    }
                }

                SectionLabel(stringResource(R.string.badge_section_format))
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    EpisodeBadgeFormat.entries.forEach { fmt ->
                        val selected = config.format == fmt
                        OptionChip(
                            label = if (fmt == EpisodeBadgeFormat.CUSTOM) stringResource(R.string.badge_fmt_custom) else fmt.sampleLabel,
                            selected = selected,
                            onClick = { onUpdateConfig(config.copy(format = fmt)) },
                            tag = "badge_format_${fmt.storageKey}"
                        )
                    }
                }
                if (config.format == EpisodeBadgeFormat.CUSTOM) {
                    OutlinedTextField(
                        value = config.customPrefix,
                        onValueChange = { onUpdateConfig(config.copy(customPrefix = it.take(16))) },
                        label = { Text(stringResource(R.string.badge_custom_prefix_hint)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("badge_custom_prefix_input")
                    )
                }

                SectionLabel(stringResource(R.string.badge_section_position))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    EpisodeBadgePosition.entries.forEach { pos ->
                        val label = when (pos) {
                            EpisodeBadgePosition.TOP_LEFT -> stringResource(R.string.badge_pos_tl)
                            EpisodeBadgePosition.TOP_RIGHT -> stringResource(R.string.badge_pos_tr)
                            EpisodeBadgePosition.CENTER -> stringResource(R.string.badge_pos_c)
                            EpisodeBadgePosition.BOTTOM_LEFT -> stringResource(R.string.badge_pos_bl)
                            EpisodeBadgePosition.BOTTOM_RIGHT -> stringResource(R.string.badge_pos_br)
                        }
                        OptionChip(
                            label = label,
                            selected = config.position == pos,
                            onClick = { onUpdateConfig(config.copy(position = pos)) },
                            tag = "badge_pos_${pos.storageKey}",
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(stringResource(R.string.badge_start_number_label), style = MaterialTheme.typography.labelSmall)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    onClick = { onUpdateConfig(config.copy(startNumber = (config.startNumber - 1).coerceAtLeast(0))) },
                                    modifier = Modifier.testTag("badge_start_dec")
                                ) {
                                    Icon(Icons.Rounded.Remove, contentDescription = stringResource(R.string.cd_badge_dec_start), modifier = Modifier.size(16.dp))
                                }
                                Text(
                                    text = config.startNumber.toString(),
                                    style = MaterialTheme.typography.labelLarge.copy(fontFamily = JetBrainsMonoFamily, fontWeight = FontWeight.Bold),
                                    modifier = Modifier.testTag("badge_start_value")
                                )
                                IconButton(
                                    onClick = { onUpdateConfig(config.copy(startNumber = (config.startNumber + 1).coerceAtMost(999))) },
                                    modifier = Modifier.testTag("badge_start_inc")
                                ) {
                                    Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.cd_badge_inc_start), modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                }

                SectionLabel(stringResource(R.string.badge_section_size))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    EpisodeBadgeSize.entries.forEach { sz ->
                        val label = when (sz) {
                            EpisodeBadgeSize.SMALL -> stringResource(R.string.badge_size_small)
                            EpisodeBadgeSize.MEDIUM -> stringResource(R.string.badge_size_medium)
                            EpisodeBadgeSize.LARGE -> stringResource(R.string.badge_size_large)
                        }
                        OptionChip(
                            label = label,
                            selected = config.size == sz,
                            onClick = { onUpdateConfig(config.copy(size = sz)) },
                            tag = "badge_size_${sz.storageKey}",
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                ColorSwatchRow(
                    title = stringResource(R.string.badge_section_bg_color),
                    selectedArgb = config.bgColorArgb,
                    onSelect = { onUpdateConfig(config.copy(bgColorArgb = it)) },
                    tagPrefix = "badge_bg_color"
                )
                ColorSwatchRow(
                    title = stringResource(R.string.badge_section_text_color),
                    selectedArgb = config.textColorArgb,
                    onSelect = { onUpdateConfig(config.copy(textColorArgb = it)) },
                    tagPrefix = "badge_text_color"
                )

                Surface(
                    onClick = { onUpdateConfig(config.copy(saveSeparateJpg = !config.saveSeparateJpg)) },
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
                                text = stringResource(R.string.badge_save_jpg_title),
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            Text(
                                text = stringResource(R.string.badge_save_jpg_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = config.saveSeparateJpg,
                            onCheckedChange = { onUpdateConfig(config.copy(saveSeparateJpg = it)) },
                            modifier = Modifier.testTag("badge_save_jpg_switch")
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
private fun OptionChip(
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
private fun ColorSwatchRow(
    title: String,
    selectedArgb: Int?,
    onSelect: (Int?) -> Unit,
    tagPrefix: String
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        SectionLabel(title)
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OptionChip(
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
private fun templateLabel(template: EpisodeBadgeTemplate): String = when (template) {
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
