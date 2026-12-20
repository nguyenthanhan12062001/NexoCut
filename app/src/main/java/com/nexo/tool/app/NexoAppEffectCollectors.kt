package com.nexo.tool.app

import android.content.res.Resources
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import com.nexo.tool.core.ui.R
import com.nexo.tool.feature.audiostudio.api.AudioStudioEffect
import com.nexo.tool.feature.audiostudio.impl.AudioStudioViewModel
import com.nexo.tool.feature.compress.api.CompressEffect
import com.nexo.tool.feature.compress.impl.CompressViewModel
import com.nexo.tool.feature.merge.api.MergeEffect
import com.nexo.tool.feature.merge.impl.MergeViewModel
import com.nexo.tool.feature.settings.api.AppLanguage
import com.nexo.tool.feature.settings.api.SettingsEffect
import com.nexo.tool.feature.settings.impl.SettingsViewModel
import com.nexo.tool.feature.studio.api.NexoDestination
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
            }
        }
    }
}
