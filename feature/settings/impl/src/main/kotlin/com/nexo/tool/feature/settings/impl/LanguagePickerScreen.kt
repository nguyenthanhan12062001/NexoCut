package com.nexo.tool.feature.settings.impl

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nexo.tool.core.ui.R
import com.nexo.tool.core.ui.theme.NexoBlueDeep
import com.nexo.tool.core.ui.theme.NexoTeal
import com.nexo.tool.core.ui.theme.NexoViolet
import com.nexo.tool.core.ui.theme.NexoVioletBright
import com.nexo.tool.feature.settings.api.AppLanguage
import com.nexo.tool.feature.settings.impl.components.SectionHeader
import com.nexo.tool.feature.settings.impl.components.SettingsTopBar

@Composable
fun LanguagePickerScreen(
    selectedLanguage: AppLanguage,
    systemLanguageCode: String,
    onSelectLanguage: (AppLanguage) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler { onBack() }

    val effectiveSystemName = if (systemLanguageCode.lowercase().startsWith("vi")) {
        AppLanguage.VI.nativeName
    } else {
        AppLanguage.EN.nativeName
    }
    val activeDisplayName = when (selectedLanguage) {
        AppLanguage.SYSTEM -> effectiveSystemName
        AppLanguage.VI -> AppLanguage.VI.nativeName
        AppLanguage.EN -> AppLanguage.EN.nativeName
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag("language_picker_screen")
    ) {
        SettingsTopBar(
            title = stringResource(R.string.language_picker_title),
            backButtonTestTag = "language_picker_back_button",
            onBack = onBack
        )

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .testTag("language_picker_list"),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = Color.Transparent,
                    border = BorderStroke(1.dp, NexoVioletBright.copy(alpha = 0.4f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Box(
                        modifier = Modifier
                            .background(
                                Brush.linearGradient(
                                    listOf(NexoVioletBright, NexoViolet, NexoBlueDeep)
                                )
                            )
                            .padding(20.dp)
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(46.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(Color.White.copy(alpha = 0.18f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Translate,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(26.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = stringResource(R.string.language_picker_hero_title),
                                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                        color = Color.White
                                    )
                                    Text(
                                        text = stringResource(R.string.language_picker_hero_subtitle),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color.White.copy(alpha = 0.88f)
                                    )
                                }
                            }

                            Surface(
                                color = Color.Black.copy(alpha = 0.25f),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.AutoAwesome,
                                        contentDescription = null,
                                        tint = NexoTeal,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = stringResource(R.string.language_picker_active_pill, activeDisplayName),
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        color = Color.White
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item {
                SectionHeader(stringResource(R.string.language_picker_section_system))
            }

            item {
                LanguageOptionCard(
                    badgeText = AppLanguage.SYSTEM.badgeCode,
                    title = stringResource(R.string.language_system_title),
                    subtitle = stringResource(R.string.language_system_subtitle, effectiveSystemName),
                    selected = selectedLanguage == AppLanguage.SYSTEM,
                    badgeBrush = Brush.linearGradient(listOf(NexoViolet, NexoTeal)),
                    onClick = { onSelectLanguage(AppLanguage.SYSTEM) },
                    modifier = Modifier.testTag("language_option_system")
                )
            }

            item {
                Spacer(modifier = Modifier.height(2.dp))
                SectionHeader(stringResource(R.string.language_picker_section_available))
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    LanguageOptionCard(
                        badgeText = AppLanguage.VI.badgeCode,
                        title = AppLanguage.VI.nativeName,
                        subtitle = stringResource(R.string.language_vi_subtitle),
                        selected = selectedLanguage == AppLanguage.VI,
                        badgeBrush = Brush.linearGradient(listOf(Color(0xFFDC2626), Color(0xFFF59E0B))),
                        onClick = { onSelectLanguage(AppLanguage.VI) },
                        modifier = Modifier.testTag("language_option_vi")
                    )

                    LanguageOptionCard(
                        badgeText = AppLanguage.EN.badgeCode,
                        title = AppLanguage.EN.nativeName,
                        subtitle = stringResource(R.string.language_en_subtitle),
                        selected = selectedLanguage == AppLanguage.EN,
                        badgeBrush = Brush.linearGradient(listOf(Color(0xFF2563EB), NexoTeal)),
                        onClick = { onSelectLanguage(AppLanguage.EN) },
                        modifier = Modifier.testTag("language_option_en")
                    )
                }
            }

            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Info,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = stringResource(R.string.language_picker_footer),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LanguageOptionCard(
    badgeText: String,
    title: String,
    subtitle: String,
    selected: Boolean,
    badgeBrush: Brush,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val borderColor by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
        label = "lang_card_border"
    )
    val bgColor by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
        else MaterialTheme.colorScheme.surface,
        label = "lang_card_bg"
    )
    val checkScale by animateFloatAsState(
        targetValue = if (selected) 1.08f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "lang_check_scale"
    )

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(20.dp),
        color = bgColor,
        border = BorderStroke(if (selected) 2.dp else 1.dp, borderColor),
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(badgeBrush),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = badgeText,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    color = Color.White
                )
            }
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Icon(
                imageVector = if (selected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                contentDescription = if (selected) stringResource(R.string.cd_selected) else null,
                tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .size(26.dp)
                    .scale(checkScale)
            )
        }
    }
}
