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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
                Switch(
                    checked = config.enabled,
                    onCheckedChange = onToggleEnabled,
                    modifier = Modifier.testTag("episode_badge_enabled_switch")
                )
            }

            if (config.enabled) {
                BadgeSectionLabel(stringResource(R.string.badge_section_templates))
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
                                text = episodeBadgeTemplateLabel(template),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (selected) NexoTeal else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 3.dp)
                            )
                        }
                    }
                }

                BadgeSectionLabel(stringResource(R.string.badge_section_format))
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    EpisodeBadgeFormat.entries.forEach { fmt ->
                        BadgeOptionChip(
                            label = if (fmt == EpisodeBadgeFormat.CUSTOM) stringResource(R.string.badge_fmt_custom) else fmt.sampleLabel,
                            selected = config.format == fmt,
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

                BadgeSectionLabel(stringResource(R.string.badge_section_position))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    EpisodeBadgePosition.entries.forEach { pos ->
                        val label = when (pos) {
                            EpisodeBadgePosition.TOP_LEFT -> stringResource(R.string.badge_pos_tl)
                            EpisodeBadgePosition.TOP_RIGHT -> stringResource(R.string.badge_pos_tr)
                            EpisodeBadgePosition.CENTER -> stringResource(R.string.badge_pos_c)
                            EpisodeBadgePosition.BOTTOM_LEFT -> stringResource(R.string.badge_pos_bl)
                            EpisodeBadgePosition.BOTTOM_RIGHT -> stringResource(R.string.badge_pos_br)
                        }
                        BadgeOptionChip(
                            label = label,
                            selected = config.position == pos,
                            onClick = { onUpdateConfig(config.copy(position = pos)) },
                            tag = "badge_pos_${pos.storageKey}",
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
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

                BadgeSectionLabel(stringResource(R.string.badge_section_size))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    EpisodeBadgeSize.entries.forEach { sz ->
                        val label = when (sz) {
                            EpisodeBadgeSize.SMALL -> stringResource(R.string.badge_size_small)
                            EpisodeBadgeSize.MEDIUM -> stringResource(R.string.badge_size_medium)
                            EpisodeBadgeSize.LARGE -> stringResource(R.string.badge_size_large)
                        }
                        BadgeOptionChip(
                            label = label,
                            selected = config.size == sz,
                            onClick = { onUpdateConfig(config.copy(size = sz)) },
                            tag = "badge_size_${sz.storageKey}",
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                BadgeColorSwatchRow(
                    title = stringResource(R.string.badge_section_bg_color),
                    selectedArgb = config.bgColorArgb,
                    onSelect = { onUpdateConfig(config.copy(bgColorArgb = it)) },
                    tagPrefix = "badge_bg_color"
                )
                BadgeColorSwatchRow(
                    title = stringResource(R.string.badge_section_text_color),
                    selectedArgb = config.textColorArgb,
                    onSelect = { onUpdateConfig(config.copy(textColorArgb = it)) },
                    tagPrefix = "badge_text_color"
                )

                BadgeToggleRow(
                    title = stringResource(R.string.badge_burn_intro_title),
                    subtitle = stringResource(R.string.badge_burn_intro_subtitle),
                    checked = config.burnIntoIntroFrame,
                    onToggle = { onUpdateConfig(config.copy(burnIntoIntroFrame = it)) },
                    tag = "badge_burn_intro_switch"
                )
                BadgeToggleRow(
                    title = stringResource(R.string.badge_save_jpg_title),
                    subtitle = stringResource(R.string.badge_save_jpg_subtitle),
                    checked = config.saveSeparateJpg,
                    onToggle = { onUpdateConfig(config.copy(saveSeparateJpg = it)) },
                    tag = "badge_save_jpg_switch"
                )
            }
        }
    }
}
