package com.nexo.tool.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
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
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.BuildConfig
import com.example.R
import com.nexo.tool.core.common.DefaultDispatcherProvider
import com.nexo.tool.core.mediaandroid.DefaultMediaPipelineRepository
import com.nexo.tool.core.model.CoverRef
import com.nexo.tool.core.model.CoverSourceKind
import com.nexo.tool.core.model.PresetCategory
import com.nexo.tool.core.model.RecentProject
import com.nexo.tool.core.nativeengine.JniNativeBridge
import com.nexo.tool.core.ui.theme.NexoToolTheme
import com.nexo.tool.core.ui.theme.NexoViolet
import com.nexo.tool.core.ui.theme.StudioBg
import com.nexo.tool.core.ui.theme.StudioSurface
import com.nexo.tool.core.ui.theme.TextSecondary
import com.nexo.tool.feature.audiostudio.api.AudioStudioEffect
import com.nexo.tool.feature.audiostudio.api.AudioStudioUiEvent
import com.nexo.tool.feature.audiostudio.impl.AudioStudioScreen
import com.nexo.tool.feature.audiostudio.impl.AudioStudioViewModel
import com.nexo.tool.feature.exportqueue.api.ExportQueueUiEvent
import com.nexo.tool.feature.exportqueue.impl.ExportQueueScreen
import com.nexo.tool.feature.exportqueue.impl.ExportQueueViewModel
import com.nexo.tool.feature.presets.impl.PresetsScreen
import com.nexo.tool.feature.presets.impl.PresetsViewModel
import com.nexo.tool.feature.studio.api.NexoDestination
import com.nexo.tool.feature.studio.api.StudioUiEvent
import com.nexo.tool.feature.studio.api.StudioUiState
import com.nexo.tool.feature.studio.impl.StudioScreen
import com.nexo.tool.feature.videosplitter.api.VideoSplitterEffect
import com.nexo.tool.feature.videosplitter.api.VideoSplitterUiEvent
import com.nexo.tool.feature.videosplitter.impl.VideoSplitterScreen
import com.nexo.tool.feature.videosplitter.impl.VideoSplitterViewModel
import kotlinx.coroutines.launch

@Composable
fun NexoToolApp() {
    NexoToolTheme {
        val dispatchers = remember { DefaultDispatcherProvider() }
        val coreEngine = remember { JniNativeBridge() }
        val mediaRepo = remember { DefaultMediaPipelineRepository(coreEngine, dispatchers) }

        val queueVm = remember { ExportQueueViewModel(coreEngine, mediaRepo) }
        val splitterVm = remember {
            VideoSplitterViewModel(
                coreEngine = coreEngine,
                mediaRepository = mediaRepo,
                dispatchers = dispatchers,
                onJobsQueued = { jobs -> queueVm.onEvent(ExportQueueUiEvent.EnqueueJobs(jobs)) }
            )
        }
        val audioVm = remember {
            AudioStudioViewModel(
                mediaRepository = mediaRepo,
                dispatchers = dispatchers,
                onJobQueued = { job -> queueVm.onEvent(ExportQueueUiEvent.EnqueueJobs(listOf(job))) }
            )
        }
        val presetsVm = remember { PresetsViewModel() }

        var destination by remember { mutableStateOf<NexoDestination>(NexoDestination.Studio) }
        var searchQuery by remember { mutableStateOf("") }
        var showInfoDialog by remember { mutableStateOf(false) }
        var infoTitle by remember { mutableStateOf("") }
        var infoBody by remember { mutableStateOf("") }

        val snackbarHostState = remember { SnackbarHostState() }
        val scope = rememberCoroutineScope()

        LaunchedEffect(splitterVm) {
            splitterVm.effects.collect { eff ->
                when (eff) {
                    is VideoSplitterEffect.ExportQueued -> {
                        destination = NexoDestination.ExportQueue
                        snackbarHostState.showSnackbar("Đã thêm ${eff.segmentCount} đoạn video vào hàng đợi xuất")
                    }
                    is VideoSplitterEffect.ShowMessage -> snackbarHostState.showSnackbar(eff.text)
                }
            }
        }

        LaunchedEffect(audioVm) {
            audioVm.effects.collect { eff ->
                when (eff) {
                    is AudioStudioEffect.ExportQueued -> {
                        destination = NexoDestination.ExportQueue
                        snackbarHostState.showSnackbar("Đã thêm ${eff.outputFileName} vào hàng đợi xuất")
                    }
                }
            }
        }

        val recentProjects = remember {
            listOf(
                RecentProject(
                    id = "r1",
                    fileName = "video_20261220_1452.mp4",
                    subtitle = "2 phút trước • 12.4 MB",
                    isAudio = false,
                    cover = CoverRef(CoverSourceKind.SAMPLE_SUNSET)
                ),
                RecentProject(
                    id = "r2",
                    fileName = "audio_edit.mp3",
                    subtitle = "5 phút trước • 3.1 MB",
                    isAudio = true,
                    cover = CoverRef()
                ),
                RecentProject(
                    id = "r3",
                    fileName = "sunset_vlog.mp4",
                    subtitle = "1 giờ trước • 45.7 MB",
                    isAudio = false,
                    cover = CoverRef(CoverSourceKind.SAMPLE_CAT)
                )
            )
        }

        val showBottomBar = destination is NexoDestination.Studio ||
            destination is NexoDestination.ExportQueue ||
            destination is NexoDestination.Presets

        Scaffold(
            containerColor = StudioBg,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                if (showBottomBar) {
                    NavigationBar(
                        containerColor = StudioSurface,
                        modifier = Modifier.testTag("nexo_bottom_nav")
                    ) {
                        NavigationBarItem(
                            selected = destination is NexoDestination.Studio,
                            onClick = { destination = NexoDestination.Studio },
                            icon = {
                                Icon(
                                    imageVector = if (destination is NexoDestination.Studio) Icons.Rounded.Home else Icons.Outlined.Home,
                                    contentDescription = stringResource(R.string.nav_studio)
                                )
                            },
                            label = { Text(stringResource(R.string.nav_studio)) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = NexoViolet,
                                selectedTextColor = NexoViolet,
                                unselectedIconColor = TextSecondary,
                                unselectedTextColor = TextSecondary,
                                indicatorColor = NexoViolet.copy(alpha = 0.16f)
                            ),
                            modifier = Modifier.testTag("nav_studio_tab")
                        )
                        NavigationBarItem(
                            selected = destination is NexoDestination.ExportQueue,
                            onClick = { destination = NexoDestination.ExportQueue },
                            icon = {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.FormatListBulleted,
                                    contentDescription = stringResource(R.string.nav_queue)
                                )
                            },
                            label = { Text(stringResource(R.string.nav_queue)) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = NexoViolet,
                                selectedTextColor = NexoViolet,
                                unselectedIconColor = TextSecondary,
                                unselectedTextColor = TextSecondary,
                                indicatorColor = NexoViolet.copy(alpha = 0.16f)
                            ),
                            modifier = Modifier.testTag("nav_queue_tab")
                        )
                        NavigationBarItem(
                            selected = destination is NexoDestination.Presets,
                            onClick = { destination = NexoDestination.Presets },
                            icon = {
                                Icon(
                                    imageVector = if (destination is NexoDestination.Presets) Icons.Rounded.Star else Icons.Outlined.StarBorder,
                                    contentDescription = stringResource(R.string.nav_presets)
                                )
                            },
                            label = { Text(stringResource(R.string.nav_presets)) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = NexoViolet,
                                selectedTextColor = NexoViolet,
                                unselectedIconColor = TextSecondary,
                                unselectedTextColor = TextSecondary,
                                indicatorColor = NexoViolet.copy(alpha = 0.16f)
                            ),
                            modifier = Modifier.testTag("nav_presets_tab")
                        )
                    }
                }
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                when (destination) {
                    NexoDestination.Studio -> {
                        StudioScreen(
                            state = StudioUiState(
                                searchQuery = searchQuery,
                                recentProjects = recentProjects,
                                appVersionLabel = "v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"
                            ),
                            onEvent = { event ->
                                when (event) {
                                    is StudioUiEvent.SearchChanged -> searchQuery = event.query
                                    StudioUiEvent.OpenVideoSplitter -> destination = NexoDestination.VideoSplitter
                                    StudioUiEvent.OpenAudioExtractor -> destination = NexoDestination.AudioStudio
                                    StudioUiEvent.OpenAudioEditor -> destination = NexoDestination.AudioStudio
                                    is StudioUiEvent.OpenRecentProject -> {
                                        destination = if (event.projectId == "r2") {
                                            NexoDestination.AudioStudio
                                        } else {
                                            NexoDestination.VideoSplitter
                                        }
                                    }
                                }
                            },
                            onShowComingSoon = { msg ->
                                scope.launch { snackbarHostState.showSnackbar(msg) }
                            },
                            onOpenSettings = {
                                infoTitle = "Thông tin NexoCut"
                                infoBody = "Phiên bản: ${BuildConfig.VERSION_NAME} (code ${BuildConfig.VERSION_CODE})\n" +
                                    "Package: ${BuildConfig.APPLICATION_ID}\n" +
                                    "Core Engine: ${coreEngine.engineBackendName}\n" +
                                    "Chế độ gối đầu: Kiểu B (giữ mốc chính, cộng pre-roll vào đoạn sau)\n" +
                                    "Ảnh bìa: Thumbnail container + file ảnh đi kèm"
                                showInfoDialog = true
                            }
                        )
                    }
                    NexoDestination.VideoSplitter -> {
                        val s by splitterVm.uiState.collectAsStateWithLifecycle()
                        VideoSplitterScreen(
                            state = s,
                            onEvent = splitterVm::onEvent,
                            onBack = { destination = NexoDestination.Studio },
                            onShowHelp = {
                                infoTitle = "Hướng dẫn Chia Video (Kiểu B)"
                                infoBody = "• Đoạn 1 giữ nguyên mốc [00:00 – T].\n" +
                                    "• Từ đoạn 2 trở đi tự động lùi điểm bắt đầu thêm phần Gối đầu (mặc định 3s) để nối mạch nội dung.\n" +
                                    "• Chạm vào ảnh vuông bên trái mỗi phần để chọn ảnh bìa riêng qua Android Photo Picker.\n" +
                                    "• Mọi phép tính timeline chạy trên luồng nền qua hợp đồng C++17."
                                showInfoDialog = true
                            }
                        )
                    }
                    NexoDestination.AudioStudio -> {
                        val s by audioVm.uiState.collectAsStateWithLifecycle()
                        AudioStudioScreen(
                            state = s,
                            onEvent = audioVm::onEvent,
                            onBack = { destination = NexoDestination.Studio },
                            onShowHelp = {
                                infoTitle = "Hướng dẫn Tách & Sửa MP3"
                                infoBody = "• Kéo thanh Bắt đầu / Kết thúc để cắt chính xác đoạn âm thanh.\n" +
                                    "• Chạm thẻ Fade In / Fade Out để đổi thời lượng chuyển âm mượt.\n" +
                                    "• Chạm thẻ Ảnh bìa & Thẻ ID3 để sửa TIT2/TPE1/TALB và gắn ảnh bìa."
                                showInfoDialog = true
                            }
                        )
                    }
                    NexoDestination.ExportQueue -> {
                        val s by queueVm.uiState.collectAsStateWithLifecycle()
                        ExportQueueScreen(
                            state = s,
                            onEvent = queueVm::onEvent
                        )
                    }
                    NexoDestination.Presets -> {
                        val s by presetsVm.uiState.collectAsStateWithLifecycle()
                        PresetsScreen(
                            state = s,
                            onEvent = presetsVm::onEvent,
                            onApplyPreset = { preset ->
                                if (preset.category == PresetCategory.VIDEO &&
                                    preset.segmentDurationMs != null &&
                                    preset.overlapMs != null
                                ) {
                                    splitterVm.onEvent(
                                        VideoSplitterUiEvent.ApplyPreset(
                                            preset.segmentDurationMs,
                                            preset.overlapMs
                                        )
                                    )
                                    destination = NexoDestination.VideoSplitter
                                } else if (preset.audioFormat != null) {
                                    audioVm.onEvent(AudioStudioUiEvent.SelectFormat(preset.audioFormat))
                                    destination = NexoDestination.AudioStudio
                                }
                            }
                        )
                    }
                }
            }
        }

        if (showInfoDialog) {
            AlertDialog(
                onDismissRequest = { showInfoDialog = false },
                title = { Text(infoTitle) },
                text = { Text(infoBody, style = MaterialTheme.typography.bodyMedium) },
                confirmButton = {
                    TextButton(onClick = { showInfoDialog = false }) { Text("Đóng") }
                }
            )
        }
    }
}
