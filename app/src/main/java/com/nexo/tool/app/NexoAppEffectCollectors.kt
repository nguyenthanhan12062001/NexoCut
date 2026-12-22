package com.nexo.tool.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Resources
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nexo.tool.core.model.ExportJobStatus
import com.nexo.tool.core.model.VideoCoverEmbedMode
import com.nexo.tool.core.ui.R
import com.nexo.tool.feature.audiostudio.api.AudioStudioEffect
import com.nexo.tool.feature.audiostudio.impl.AudioStudioViewModel
import com.nexo.tool.feature.compress.api.CompressEffect
import com.nexo.tool.feature.compress.impl.CompressViewModel
import com.nexo.tool.feature.exportqueue.impl.ExportQueueViewModel
import com.nexo.tool.feature.merge.api.MergeEffect
import com.nexo.tool.feature.merge.impl.MergeViewModel
import com.nexo.tool.feature.settings.api.AppLanguage
import com.nexo.tool.feature.settings.api.SettingsEffect
import com.nexo.tool.feature.settings.api.StorageCleanAction
import com.nexo.tool.feature.settings.impl.SettingsViewModel
import com.nexo.tool.feature.studio.api.NexoDestination
import com.nexo.tool.feature.videosplitter.api.SplitterMessageKey
import com.nexo.tool.feature.videosplitter.api.VideoSplitterEffect
import com.nexo.tool.feature.videosplitter.impl.VideoSplitterViewModel

@Composable
internal fun NexoAppEffectCollectors(
    resources: Resources,
    systemLanguageCode: String,
    snackbarHostState: SnackbarHostState,
    splitterVm: VideoSplitterViewModel,
    audioVm: AudioStudioViewModel,
    mergeVm: MergeViewModel,
    compressVm: CompressViewModel,
    settingsVm: SettingsViewModel,
    onNavigate: (NexoDestination) -> Unit
) {
    LaunchedEffect(splitterVm) {
        splitterVm.effects.collect { eff ->
            when (eff) {
                is VideoSplitterEffect.ExportQueued -> {
                    onNavigate(NexoDestination.ExportQueue)
                    snackbarHostState.showSnackbar(resources.getString(R.string.snackbar_video_queued, eff.segmentCount))
                }
                is VideoSplitterEffect.ShowLocalizedMessage -> {
                    val resId = when (eff.key) {
                        SplitterMessageKey.PICK_VIDEO_TO_PLAY -> R.string.splitter_msg_pick_to_play
                        SplitterMessageKey.SCRUB_TO_CUT -> R.string.splitter_msg_scrub_to_cut
                        SplitterMessageKey.PRESET_APPLIED -> R.string.splitter_msg_preset_applied
                        SplitterMessageKey.PICK_VIDEO_BEFORE_EXPORT -> R.string.splitter_msg_pick_before_export
                        SplitterMessageKey.NO_SEGMENTS_SELECTED -> R.string.splitter_msg_no_segments_selected
                        SplitterMessageKey.LAST_SEGMENT_MERGED -> R.string.splitter_msg_last_merged
                        SplitterMessageKey.CUSTOM_COVER_CLEARED -> R.string.splitter_msg_custom_cover_cleared
                    }
                    snackbarHostState.showSnackbar(resources.getString(resId))
                }
                is VideoSplitterEffect.ShowMessage -> snackbarHostState.showSnackbar(eff.text)
            }
        }
    }
    LaunchedEffect(audioVm) {
        audioVm.effects.collect { eff ->
            when (eff) {
                is AudioStudioEffect.ExportQueued -> {
                    onNavigate(NexoDestination.ExportQueue)
                    snackbarHostState.showSnackbar(resources.getString(R.string.snackbar_audio_queued, eff.outputFileName))
                }
                is AudioStudioEffect.ShowMessage -> snackbarHostState.showSnackbar(eff.text)
            }
        }
    }
    LaunchedEffect(mergeVm) {
        mergeVm.effects.collect { eff ->
            when (eff) {
                is MergeEffect.ExportQueued -> {
                    onNavigate(NexoDestination.ExportQueue)
                    snackbarHostState.showSnackbar(resources.getString(R.string.snackbar_merge_queued, eff.outputFileName))
                }
                is MergeEffect.ShowMessage -> snackbarHostState.showSnackbar(eff.text)
            }
        }
    }
    LaunchedEffect(compressVm) {
        compressVm.effects.collect { eff ->
            when (eff) {
                is CompressEffect.ExportQueued -> {
                    onNavigate(NexoDestination.ExportQueue)
                    snackbarHostState.showSnackbar(resources.getString(R.string.snackbar_compress_queued, eff.outputFileName))
                }
                is CompressEffect.ShowMessage -> snackbarHostState.showSnackbar(eff.text)
            }
        }
    }
    LaunchedEffect(settingsVm) {
        settingsVm.effects.collect { eff ->
            when (eff) {
                is SettingsEffect.LanguageUpdated -> {
                    val targetTag = eff.language.resolveEffectiveLanguageTag(systemLanguageCode)
                    val label = if (targetTag == "vi") AppLanguage.VI.nativeName else AppLanguage.EN.nativeName
                    snackbarHostState.showSnackbar(resources.getString(R.string.language_changed_snackbar, label))
                }
                is SettingsEffect.OutputFolderUpdated -> {
                    val message = if (eff.isCustom && !eff.displayLabel.isNullOrBlank()) {
                        resources.getString(R.string.settings_output_folder_saved_snackbar, eff.displayLabel)
                    } else {
                        resources.getString(R.string.settings_output_folder_reset_snackbar)
                    }
                    snackbarHostState.showSnackbar(message)
                }
                is SettingsEffect.ThemeUpdated -> Unit
                is SettingsEffect.VideoCoverEmbedModeUpdated -> {
                    val modeLabel = if (eff.mode == VideoCoverEmbedMode.MP4_METADATA_ATOM) {
                        resources.getString(R.string.settings_video_cover_option_atom_title)
                    } else {
                        resources.getString(R.string.settings_video_cover_option_frame_title)
                    }
                    snackbarHostState.showSnackbar(
                        resources.getString(R.string.settings_video_cover_saved_snackbar, modeLabel)
                    )
                }
                is SettingsEffect.StorageCleaned -> {
                    val resId = when (eff.action) {
                        StorageCleanAction.MOVED_LEGACY_EXPORTS -> R.string.settings_storage_moved_snackbar
                        StorageCleanAction.DELETED_LEGACY_EXPORTS -> R.string.settings_storage_deleted_snackbar
                        StorageCleanAction.CLEARED_CACHE -> R.string.settings_storage_cache_cleared_snackbar
                    }
                    snackbarHostState.showSnackbar(resources.getString(resId, eff.count))
                }
            }
        }
    }
}

@Composable
internal fun ExportQueueBackgroundObserver(
    context: Context,
    queueVm: ExportQueueViewModel
) {
    val queueState by queueVm.uiState.collectAsStateWithLifecycle()
    var askedNotificationPermission by remember { mutableStateOf(false) }
    val notificationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ -> }

    val runningJob = queueState.jobs.firstOrNull { it.status == ExportJobStatus.RUNNING }
    val pendingCount = queueState.jobs.count {
        it.status == ExportJobStatus.RUNNING || it.status == ExportJobStatus.QUEUED
    }

    LaunchedEffect(pendingCount, runningJob?.id, runningJob?.progressPercent) {
        if (pendingCount > 0) {
            if (!askedNotificationPermission && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val granted = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
                askedNotificationPermission = true
                if (!granted) {
                    runCatching { notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }
                }
            }
            val active = runningJob ?: queueState.jobs.firstOrNull { it.status == ExportJobStatus.QUEUED }
            if (active != null) {
                val wasAlreadyActive = ExportJobProgressHub.snapshot.value != null
                if (wasAlreadyActive) {
                    ExportJobProgressHub.publish(active.fileName, active.progressPercent, pendingCount)
                } else {
                    MediaExportForegroundService.updateProgress(
                        context = context,
                        fileName = active.fileName,
                        progressPercent = active.progressPercent,
                        activeCount = pendingCount
                    )
                }
            }
        } else {
            MediaExportForegroundService.stop(context)
        }
    }
}
