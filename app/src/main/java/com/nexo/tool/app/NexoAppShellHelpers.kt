package com.nexo.tool.app

import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.content.res.Resources
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.nexo.tool.core.ui.R
import com.nexo.tool.feature.studio.api.NexoDestination

internal fun Context.withLocalizedResources(config: Configuration): Context {
    val configResources = createConfigurationContext(config).resources
    return object : ContextWrapper(this) {
        override fun getResources(): Resources = configResources
    }
}

@Composable
internal fun NexoBottomNavigationBar(
    destination: NexoDestination,
    onSelect: (NexoDestination) -> Unit
) {
    NavigationBar(
        containerColor = MaterialTheme.colorScheme.surface,
        modifier = Modifier.testTag("nexo_bottom_nav")
    ) {
        val navColors = NavigationBarItemDefaults.colors(
            selectedIconColor = MaterialTheme.colorScheme.primary,
            selectedTextColor = MaterialTheme.colorScheme.primary,
            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
            indicatorColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
        )
        NavigationBarItem(
            selected = destination is NexoDestination.Studio,
            onClick = { onSelect(NexoDestination.Studio) },
            icon = {
                Icon(
                    imageVector = if (destination is NexoDestination.Studio) Icons.Rounded.Home else Icons.Outlined.Home,
                    contentDescription = stringResource(R.string.nav_studio)
                )
            },
            label = { Text(stringResource(R.string.nav_studio)) },
            colors = navColors,
            modifier = Modifier.testTag("nav_studio_tab")
        )
        NavigationBarItem(
            selected = destination is NexoDestination.ExportQueue,
            onClick = { onSelect(NexoDestination.ExportQueue) },
            icon = {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.FormatListBulleted,
                    contentDescription = stringResource(R.string.nav_queue)
                )
            },
            label = { Text(stringResource(R.string.nav_queue)) },
            colors = navColors,
            modifier = Modifier.testTag("nav_queue_tab")
        )
        NavigationBarItem(
            selected = destination is NexoDestination.Presets,
            onClick = { onSelect(NexoDestination.Presets) },
            icon = {
                Icon(
                    imageVector = if (destination is NexoDestination.Presets) Icons.Rounded.Star else Icons.Outlined.StarBorder,
                    contentDescription = stringResource(R.string.nav_presets)
                )
            },
            label = { Text(stringResource(R.string.nav_presets)) },
            colors = navColors,
            modifier = Modifier.testTag("nav_presets_tab")
        )
    }
}

@Composable
internal fun NexoHelpInfoDialog(
    title: String,
    body: String,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(body, style = MaterialTheme.typography.bodyMedium) },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_close))
            }
        }
    )
}

internal fun buildRecentProjectFromJob(job: com.nexo.tool.core.model.ExportJob): com.nexo.tool.core.model.RecentProject {
    val isAudio = job.mediaType == com.nexo.tool.core.model.ExportMediaType.AUDIO_TRACK ||
        (job.mediaType == com.nexo.tool.core.model.ExportMediaType.MERGE_MEDIA &&
            (job.fileName.lowercase().endsWith(".mp3") || job.fileName.lowercase().endsWith(".m4a")))
    val label = when (job.mediaType) {
        com.nexo.tool.core.model.ExportMediaType.VIDEO_PART -> "Video"
        com.nexo.tool.core.model.ExportMediaType.AUDIO_TRACK -> "Audio"
        com.nexo.tool.core.model.ExportMediaType.MERGE_MEDIA -> "Merged"
        com.nexo.tool.core.model.ExportMediaType.COMPRESS_VIDEO -> "Compressed"
    }
    return com.nexo.tool.core.model.RecentProject(
        id = job.id,
        fileName = job.fileName,
        subtitle = "Exported • $label",
        isAudio = isAudio,
        cover = job.cover,
        sourceUriString = job.sourceUriString,
        outputPath = job.outputPath,
        timestampMs = System.currentTimeMillis()
    )
}

@Composable
internal fun SyncSystemBarsAppearance(darkTheme: Boolean) {
    val view = androidx.compose.ui.platform.LocalView.current
    if (!view.isInEditMode) {
        androidx.compose.runtime.SideEffect {
            val window = (view.context as? android.app.Activity)?.window ?: return@SideEffect
            val insetsController = androidx.core.view.WindowCompat.getInsetsController(window, view)
            insetsController.isAppearanceLightStatusBars = !darkTheme
            insetsController.isAppearanceLightNavigationBars = !darkTheme
        }
    }
}



