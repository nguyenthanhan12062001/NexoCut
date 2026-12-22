package com.nexo.tool.feature.settings.impl

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.BrightnessAuto
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nexo.tool.core.ui.R
import com.nexo.tool.feature.settings.api.AppLanguage
import com.nexo.tool.feature.settings.api.SettingsUiEvent
import com.nexo.tool.feature.settings.api.SettingsUiState
import com.nexo.tool.feature.settings.api.ThemeMode
import com.nexo.tool.feature.settings.impl.components.SectionHeader
import com.nexo.tool.feature.settings.impl.components.SettingsAboutCard
import com.nexo.tool.feature.settings.impl.components.SettingsBentoCard
import com.nexo.tool.feature.settings.impl.components.SettingsOutputFolderCard
import com.nexo.tool.feature.settings.impl.components.SettingsStorageCard
import com.nexo.tool.feature.settings.impl.components.SettingsTopBar
import com.nexo.tool.feature.settings.impl.components.SettingsVideoCoverCard

@Composable
fun SettingsScreen(
    state: SettingsUiState,
    systemLanguageCode: String,
    onEvent: (SettingsUiEvent) -> Unit,
    onOpenLanguagePicker: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler { onBack() }
    LaunchedEffect(Unit) { onEvent(SettingsUiEvent.RefreshStorageSummary) }

    val effectiveSystemName = if (systemLanguageCode.lowercase().startsWith("vi")) {
        AppLanguage.VI.nativeName
    } else {
        AppLanguage.EN.nativeName
    }
    val currentLanguageLabel = when (state.selectedLanguage) {
        AppLanguage.SYSTEM -> "${stringResource(R.string.settings_theme_system)} • $effectiveSystemName"
        AppLanguage.VI -> AppLanguage.VI.nativeName
        AppLanguage.EN -> AppLanguage.EN.nativeName
    }
    val languageSubtitle = when (state.selectedLanguage) {
        AppLanguage.SYSTEM -> stringResource(R.string.settings_language_subtitle_system, effectiveSystemName)
        else -> stringResource(R.string.settings_language_subtitle_custom)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag("settings_screen")
    ) {
        SettingsTopBar(
            title = stringResource(R.string.settings_title),
            backButtonTestTag = "settings_back_button",
            onBack = onBack
        )

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .testTag("settings_list"),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item { SectionHeader(stringResource(R.string.settings_section_preferences)) }

            item {
                SettingsBentoCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.primaryContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Palette,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.settings_appearance_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = stringResource(R.string.settings_appearance_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        ThemeModeSegment(
                            label = stringResource(R.string.settings_theme_system),
                            icon = Icons.Rounded.BrightnessAuto,
                            selected = state.themeMode == ThemeMode.SYSTEM,
                            onClick = { onEvent(SettingsUiEvent.SelectThemeMode(ThemeMode.SYSTEM)) },
                            modifier = Modifier.weight(1f).testTag("theme_mode_system")
                        )
                        ThemeModeSegment(
                            label = stringResource(R.string.settings_theme_light),
                            icon = Icons.Rounded.LightMode,
                            selected = state.themeMode == ThemeMode.LIGHT,
                            onClick = { onEvent(SettingsUiEvent.SelectThemeMode(ThemeMode.LIGHT)) },
                            modifier = Modifier.weight(1f).testTag("theme_mode_light")
                        )
                        ThemeModeSegment(
                            label = stringResource(R.string.settings_theme_dark),
                            icon = Icons.Rounded.DarkMode,
                            selected = state.themeMode == ThemeMode.DARK,
                            onClick = { onEvent(SettingsUiEvent.SelectThemeMode(ThemeMode.DARK)) },
                            modifier = Modifier.weight(1f).testTag("theme_mode_dark")
                        )
                    }
                }
            }

            item {
                Surface(
                    onClick = onOpenLanguagePicker,
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_language_row")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(
                                    Brush.linearGradient(
                                        listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.secondary)
                                    )
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Translate,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.settings_language_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = languageSubtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text(
                                text = currentLanguageLabel,
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier
                                    .padding(horizontal = 8.dp, vertical = 5.dp)
                                    .testTag("settings_language_current_label")
                            )
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 4.dp)
                        )
                    }
                }
            }

            item {
                SettingsOutputFolderCard(
                    state = state,
                    onEvent = onEvent
                )
            }

            item {
                SettingsStorageCard(
                    state = state,
                    onEvent = onEvent
                )
            }

            item {
                SettingsVideoCoverCard(
                    state = state,
                    onEvent = onEvent
                )
            }

            item {
                Spacer(modifier = Modifier.height(2.dp))
                SectionHeader(stringResource(R.string.settings_section_about))
            }

            item { SettingsAboutCard(state = state) }
        }
    }
}

@Composable
private fun ThemeModeSegment(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val containerColor by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
        label = "theme_segment_bg"
    )
    val contentColor by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
        label = "theme_segment_fg"
    )

    Row(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(containerColor)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = contentColor,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium),
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
