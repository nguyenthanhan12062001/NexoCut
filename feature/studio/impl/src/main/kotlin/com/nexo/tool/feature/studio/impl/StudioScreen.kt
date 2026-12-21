package com.nexo.tool.feature.studio.impl

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CallMerge
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.FolderSpecial
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.MovieCreation
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.Image
import com.nexo.tool.core.ui.R
import com.nexo.tool.core.ui.components.NexoEmptyStateCard
import com.nexo.tool.core.ui.theme.NexoBlueAccent
import com.nexo.tool.core.ui.theme.NexoTeal
import com.nexo.tool.core.ui.theme.NexoTealDeep
import com.nexo.tool.core.ui.theme.NexoVioletBright
import com.nexo.tool.core.ui.theme.StatusWarning
import com.nexo.tool.feature.studio.api.StudioUiEvent
import com.nexo.tool.feature.studio.api.StudioUiState
import com.nexo.tool.feature.studio.impl.components.CompactToolTile
import com.nexo.tool.feature.studio.impl.components.FeaturedSplitHeroCard
import com.nexo.tool.feature.studio.impl.components.GradientToolCard
import com.nexo.tool.feature.studio.impl.components.RecentProjectRow

@Composable
fun StudioScreen(
    state: StudioUiState,
    onEvent: (StudioUiEvent) -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val query = state.searchQuery.trim().lowercase()
    val showSplit = query.isEmpty() || "chia video split video ảnh bìa cover gối đầu overlap cut".contains(query)
    val showMp4ToMp3 = query.isEmpty() || "mp4 to mp3 tách nhạc extract audio video to audio".contains(query)
    val showAudioEdit = query.isEmpty() || "cắt sửa mp3 trim edit audio waveform fade id3".contains(query)
    val showMerge = query.isEmpty() || "ghép nối merge join combine concat video audio".contains(query)
    val showCompress = query.isEmpty() || "nén dung lượng compress shrink reduce size bitrate".contains(query)
    val filteredRecent = if (query.isEmpty()) {
        state.recentProjects
    } else {
        state.recentProjects.filter { it.fileName.lowercase().contains(query) }
    }
    val hasAnyToolMatch = showSplit || showMp4ToMp3 || showAudioEdit || showMerge || showCompress

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("studio_screen"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Image(
                        painter = painterResource(id = R.drawable.nexocut_icon_fg),
                        contentDescription = stringResource(R.string.cd_brand_logo),
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(10.dp))
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = buildAnnotatedString {
                            withStyle(SpanStyle(color = NexoVioletBright, fontWeight = FontWeight.Bold)) {
                                append("Nexo")
                            }
                            withStyle(SpanStyle(color = NexoTeal, fontWeight = FontWeight.Bold)) {
                                append("Cut")
                            }
                        },
                        style = MaterialTheme.typography.headlineSmall
                    )
                }
                IconButton(
                    onClick = onOpenSettings,
                    modifier = Modifier.testTag("studio_settings_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Settings,
                        contentDescription = stringResource(R.string.action_settings),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        item {
            OutlinedTextField(
                value = state.searchQuery,
                onValueChange = { onEvent(StudioUiEvent.SearchChanged(it)) },
                placeholder = {
                    Text(
                        text = stringResource(R.string.studio_search_placeholder),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                },
                trailingIcon = if (state.searchQuery.isNotEmpty()) {
                    {
                        IconButton(onClick = { onEvent(StudioUiEvent.SearchChanged("")) }) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.action_clear_search),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else null,
                singleLine = true,
                shape = RoundedCornerShape(24.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = MaterialTheme.colorScheme.outline
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("studio_search_input")
            )
        }

        if (showSplit) {
            item {
                FeaturedSplitHeroCard(
                    onClick = { onEvent(StudioUiEvent.OpenVideoSplitter) },
                    modifier = Modifier.testTag("tool_card_video_splitter")
                )
            }
        }

        if (showMp4ToMp3 || showAudioEdit) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (showMp4ToMp3) {
                        GradientToolCard(
                            title = stringResource(R.string.tool_mp4_to_mp3_title),
                            subtitle = stringResource(R.string.tool_mp4_to_mp3_subtitle),
                            icon = Icons.Rounded.MusicNote,
                            brush = Brush.linearGradient(listOf(Color(0xFF0A84C1), Color(0xFF0D4C6E))),
                            onClick = { onEvent(StudioUiEvent.OpenAudioExtractor) },
                            modifier = Modifier.weight(1f).testTag("tool_card_mp4_to_mp3")
                        )
                    }
                    if (showAudioEdit) {
                        GradientToolCard(
                            title = stringResource(R.string.tool_audio_edit_title),
                            subtitle = stringResource(R.string.tool_audio_edit_subtitle),
                            icon = Icons.Rounded.GraphicEq,
                            brush = Brush.linearGradient(listOf(NexoTealDeep, Color(0xFF084B47))),
                            onClick = { onEvent(StudioUiEvent.OpenAudioEditor) },
                            modifier = Modifier.weight(1f).testTag("tool_card_audio_editor")
                        )
                    }
                }
            }
        }

        if (showMerge || showCompress) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (showMerge) {
                        CompactToolTile(
                            title = stringResource(R.string.tool_merge_title),
                            subtitle = stringResource(R.string.tool_merge_subtitle),
                            icon = Icons.AutoMirrored.Rounded.CallMerge,
                            accent = NexoBlueAccent,
                            brush = Brush.linearGradient(
                                listOf(
                                    NexoBlueAccent.copy(alpha = 0.14f),
                                    MaterialTheme.colorScheme.surface
                                )
                            ),
                            onClick = { onEvent(StudioUiEvent.OpenMerge) },
                            modifier = Modifier.weight(1f).testTag("tool_card_merge")
                        )
                    }
                    if (showCompress) {
                        CompactToolTile(
                            title = stringResource(R.string.tool_compress_title),
                            subtitle = stringResource(R.string.tool_compress_subtitle),
                            icon = Icons.Rounded.Compress,
                            accent = StatusWarning,
                            brush = Brush.linearGradient(
                                listOf(
                                    StatusWarning.copy(alpha = 0.14f),
                                    MaterialTheme.colorScheme.surface
                                )
                            ),
                            onClick = { onEvent(StudioUiEvent.OpenCompress) },
                            modifier = Modifier.weight(1f).testTag("tool_card_compress")
                        )
                    }
                }
            }
        }

        if (!hasAnyToolMatch && filteredRecent.isEmpty()) {
            item {
                NexoEmptyStateCard(
                    icon = Icons.Rounded.SearchOff,
                    title = stringResource(R.string.studio_empty_search_title),
                    description = stringResource(R.string.studio_empty_search_body),
                    actionLabel = stringResource(R.string.action_clear_search),
                    actionIcon = Icons.Rounded.Close,
                    actionTestTag = "studio_clear_search_button",
                    onAction = { onEvent(StudioUiEvent.SearchChanged("")) }
                )
            }
        } else {
            item {
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.History,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.studio_recent_projects),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                    }
                    if (state.recentProjects.isNotEmpty()) {
                        Text(
                            text = stringResource(R.string.studio_clear_history),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { onEvent(StudioUiEvent.ClearRecentProjects) }
                                .padding(horizontal = 10.dp, vertical = 14.dp)
                                .testTag("studio_clear_history_button")
                        )
                    }
                }
            }

            if (filteredRecent.isEmpty() && query.isEmpty()) {
                item {
                    NexoEmptyStateCard(
                        icon = Icons.Rounded.FolderSpecial,
                        title = stringResource(R.string.studio_empty_recent_title),
                        description = stringResource(R.string.studio_empty_recent_body),
                        actionLabel = stringResource(R.string.studio_empty_recent_cta),
                        actionIcon = Icons.Rounded.MovieCreation,
                        actionTestTag = "studio_empty_open_splitter_button",
                        onAction = { onEvent(StudioUiEvent.OpenVideoSplitter) },
                        modifier = Modifier.testTag("studio_empty_recent_card")
                    )
                }
            } else {
                items(filteredRecent, key = { it.id }) { project ->
                    RecentProjectRow(
                        project = project,
                        onClick = { onEvent(StudioUiEvent.OpenRecentProject(project)) },
                        onDelete = { onEvent(StudioUiEvent.DeleteRecentProject(project.id)) }
                    )
                }
            }
        }
    }
}
