# NexoCut — Codebase Map

## Tech Stack & Build
- **App Name:** `NexoCut` (`app/src/main/res/values/strings.xml`, `settings.gradle.kts`, `metadata.json`)
- **Application ID:** `com.nexo.tool` (`namespace = "com.example"` retained in `:app` for `BuildConfig`, adaptive launcher icon, and template manifest compatibility)
- **Toolchain:** Gradle `9.3.1`, AGP `9.1.1` (built-in Kotlin for `android.application` / `android.library`), Kotlin `2.4.21` (`kotlin.jvm` for pure-Kotlin modules), Java `11` (`compileOptions`), `compileSdk = 37`, `targetSdk = 37`, `minSdk = 24`, Configuration Cache enabled (`org.gradle.configuration-cache=true`), `android.nonTransitiveRClass=true`.
- **UI:** Jetpack Compose + Material 3 Studio theme supporting **System / Light / Dark** modes (`NexoLightColorScheme` + `NexoDarkColorScheme`), bundled static fonts (`Plus Jakarta Sans`, `JetBrains Mono` in `core/ui/src/main/res/font/`), bilingual resources (`values/strings.xml` Vietnamese + `values-en/strings.xml` English), and reusable Studio Bento empty-state cards (`NexoEmptyStateCard`).
- **Native Core:** C++17 static library (`nexotool_core`) + JNI shared library (`nexotool_engine`) defined in `app/src/main/cpp/CMakeLists.txt` and wired via `externalNativeBuild.cmake` in `app/build.gradle.kts` (`version = "3.22.1"`, `-std=c++17`). All 8 `NexoCoreEngine` methods (including `nativeBuildMp4UdtaCoverBox` for MP4 `covr` cover art and `nativeApplyFadeEnvelopePcm16` with peak normalization) are exported in `nexotool_jni.cpp`. Host unit tests (`tests/nexotool_core_test.cpp`) build via `-DNEXOTOOL_BUILD_TESTS=ON` and run in `.github/workflows/ci.yml` (`cpp-tests` job).
- **Verification Policy:** No APK build in this environment; verified via `./gradlew :core:native-engine:test :app:testDebugUnitTest :app:verifyAppVersion :app:verifyWorkflowLifecycle -Pnexotool.requireGitHistory=false`.

## Module & Folder Map (22 Gradle Modules)
True **Gradle Multi-Module** architecture enforcing **Feature-first + API/Impl** boundaries at compile time:
- `:app` — Composition root (`MainActivity.kt`, `NexoToolApp.kt`, `NexoAppEffectCollectors.kt`, `NexoAppShellHelpers.kt`, `NexoAppRecentProjectModal.kt`, `RecentProjectsStore.kt`, `MediaExportForegroundService.kt`, `MediaShareHelper.kt`, `res/xml/file_paths.xml`), `app_name`, adaptive launcher icon, `FileProvider` + `dataSync` foreground service declarations, `signingConfigs`, version reader, and lifecycle Gradle tasks.
- **Core Modules**
  - `:core:model` *(pure Kotlin JVM)* — `DomainModels.kt`: immutable domain models including `VideoCoverEmbedMode`, `CoverRef.isCustomCover`, `AudioTrimPlan.normalizeAudio`, `ExportJob.frameAccurate` / `videoCoverEmbedMode` / `outputPath`, `MergePlan`, `VideoCompressPlan.targetFps`, `RecentProject.outputPath` (zero `android.*` imports).
  - `:core:common` *(pure Kotlin JVM)* — `CommonUtils.kt`: `DispatcherProvider`, `TimeFormatter` (zero `android.*` imports).
  - `:core:native-engine` *(pure Kotlin JVM)* — `NexoCoreEngine.kt` contract + `JniNativeBridge.kt` (loads `libnexotool_engine.so`, falls back cleanly to 1:1 `ReferenceCoreEngine.kt` on JVM/Robolectric) + `src/test/.../NexoCoreEngineTest.kt`.
  - `:core:media-android` *(Android Library)* — `MediaPipelineRepository.kt` (with `cachePickedCoverImage`), `RealMediaInspector.kt`, `RealMediaExporter.kt`, `Mp4CoverAtomEmbedder.kt` (ISO-BMFF `moov/udta/meta/ilst/covr` injector with `stco`/`co64` shifting), `RealAudioDspExporter.kt`, `FrameAccurateVideoTrimmer.kt` (H.264/AVC frame-exact cut + optional 0.5s cover intro frame via `EglVideoSurfaceBlitter.drawBitmapFrame` + lossless audio trim), `RealMediaMerger.kt` + `SmartMediaMergeTranscoder.kt` + `MergeAudioTrackHelper.kt`, `RealVideoCompressor.kt`, `Id3CoverEmbedder.kt`.
  - `:core:ui` *(Android Library, `com.nexo.tool.core.ui.R`)* — Studio Light/Dark theme (`NexoColors.kt`, `NexoTheme.kt`), `CoverThumbnail.kt`, `NexoEmptyStateCard.kt`, shared `MediaOutputPreviewDialog.kt` (video/audio playback + `Share` CTA), bilingual UI strings (`values/strings.xml`, `values-en/strings.xml`), fonts, and brand drawables.
- **Feature Modules** (`:api` = pure Kotlin JVM, `:impl` = Android Library; no `:feature:<A>:impl` → `:feature:<B>:impl` imports)
  - `:feature:studio:api` & `:feature:studio:impl` — Bento Studio hub & `NexoDestination` routes (Split Video, MP4 to MP3, Trim & Edit MP3, Merge, Compress, persistent `RecentProjectsStore` history with Play/Share/Open-in-Editor modal, bilingual search) (`StudioScreen.kt`, `components/StudioCards.kt`).
  - `:feature:videosplitter:api` & `:feature:videosplitter:impl` — Zero-permission video picker (`PickVisualMedia(VideoOnly)`), `VideoView` preview with playhead polling, Type-B overlap timeline, **Cut-at-Playhead** CTA (`CutAtPlayhead`), **Frame-Accurate Cut** toggle (`ToggleFrameAccurate`), `CustomCutDialog.kt`, dynamic per-segment video-frame thumbnails on recompute, per-segment & **Batch Cover (`BatchCoverBannerCard` with 1-tap `VideoCoverEmbedMode` switcher)** pickers backed by `rememberSaveable` + `PrepareCoverTarget` + persistent cache, and batch `.mp4` export queuing (zero loose sidecar `.jpg` files).
  - `:feature:audiostudio:api` & `:feature:audiostudio:impl` — Zero-permission media picker, `MediaPlayer` playback with live Fade In/Out preview (`AudioPlaybackController.kt`), real decoded PCM waveform peaks, trim sliders, **Peak Normalization** toggle (`AudioNormalizeToggleCard`), honest C++17 DSP M4A / Lossless indicator, ID3v2 + cover editor, and polished empty state.
  - `:feature:merge:api` & `:feature:merge:impl` — Multi-file picker, Video/Audio toggle, reorder up/down & delete, output name, adaptive lossless/smart-transcode notice, empty states, and merge queuing.
  - `:feature:compress:api` & `:feature:compress:impl` — Video picker, `1080p`/`720p`/`480p`/`Custom` bitrate slider, **Target FPS selector** (`Original` / `30 FPS` / `60 FPS`), keep-audio toggle, live size estimate, empty state, and compression queuing.
  - `:feature:exportqueue:api` & `:feature:exportqueue:impl` — FIFO sequential auto-advance export queue, `CancelJob` & `RetryJob`, background `MediaExportForegroundService` notification sync, polished empty state, and `OutputPreviewDialog` with `Share`.
  - `:feature:presets:api` & `:feature:presets:impl` — Persistent Video/Audio presets (`AndroidPresetsRepository` via `SharedPreferences` + JSON), Audio format chips (`MP3 320kbps` / `192kbps` / `AAC`), and per-tab empty states.
  - `:feature:settings:api` & `:feature:settings:impl` — Appearance (`SYSTEM`/`LIGHT`/`DARK`), Language Picker (`SYSTEM`/`VI`/`EN`), SAF `OpenDocumentTree` Output Folder picker, **Video Cover Insertion Mode** (`SettingsVideoCoverCard`: `MP4_METADATA_ATOM` default vs `VIDEO_INTRO_FRAME`), and About card featuring **Nguyen Thanh An** + live **C++17 Core status dot**.
- **Native C++17 Source**
  - `app/src/main/cpp/` — `timeline_planner.{hpp,cpp}`, `batch_queue_planner.{hpp,cpp}`, `audio_dsp.{hpp,cpp}` (includes `ComputePeakNormalizationGain`), `container_metadata.{hpp,cpp}` (`BuildId3v23Tag` + `BuildMp4UdtaCoverBox`), `nexotool_jni.cpp`, `tests/nexotool_core_test.cpp`, `CMakeLists.txt`.

### File Size Discipline
- All Kotlin source files across `:app`, `:core`, and `:feature` are strictly `< 400` lines (verified via `wc -l`).
- `app/proguard-rules.pro` explicitly retains `JniNativeBridge` native methods (`-keepclasseswithmembernames`) for release builds.

### Versioning & GitHub Workflow Lifecycle
- `version.json` — Single source of truth for app `stable` (`vMAJOR.MINOR.PATCH`) and `beta` (`vMAJOR.MINOR.PATCH-beta.N`) channels, `maxIssuedVersionCode`, and immutable history. Read by `app/build.gradle.kts`.
- `.github/workflow-version.json`, `scripts/versioning/{version_manager,workflow_manager}.py`, `.github/actions/`, `.github/workflows/`, `docs/WORKFLOW_LIFECYCLE.md`.

## Entry Points & Core Flows
1. `MainActivity.onCreate()` → `enableEdgeToEdge()` → `NexoToolApp()`.
2. `NexoToolApp()` initializes repositories, resolves Light/Dark mode (`SYSTEM` follows device), attaches `NexoAppEffectCollectors` and `ExportQueueBackgroundObserver` (`MediaExportForegroundService` + API 33+ `POST_NOTIFICATIONS` request).
3. `StudioScreen` → routes to `VideoSplitterScreen`, `AudioStudioScreen`, `MergeScreen`, `CompressScreen`, `SettingsScreen`, or bottom nav tabs, and opens `RecentProjectActionDialog` (`Play` / `Share` / `Open in editor`) for completed recents.
4. `VideoSplitterViewModel` inspects video, supports uniform & custom cuts (including `CutAtPlayhead` + optional `FrameAccurateVideoTrimmer`), extracts scaled segment thumbnails across all recomputations, caches single & batch cover images via `cachePickedCoverImage`, computes Type-B overlap via `NexoCoreEngine`, and queues export jobs configured with the user's `VideoCoverEmbedMode` (`MP4_METADATA_ATOM` default or `VIDEO_INTRO_FRAME`) plus `MediaScannerConnection.scanFile` refresh for local MP4 exports.
5. `AudioStudioViewModel` inspects audio/video, plays live `computeFadeGain` preview, configures Fade In/Out + `normalizeAudio` (`RealAudioDspExporter` → C++17 DSP → `.m4a` AAC-LC or lossless copy), edits ID3v2/cover art, and queues export jobs.
6. `MergeViewModel` inspects clips and queues `RealMediaMerger` (fast lossless concat or `SmartMediaMergeTranscoder` H.264 + AAC normalization).
7. `CompressViewModel` estimates size and queues `RealVideoCompressor` hardware H.264/AVC transcoding with selected `targetFps`, retained thumbnail `cover`, and lossless audio passthrough.
8. `ExportQueueViewModel` runs jobs FIFO, emits live progress updates to `MediaExportForegroundService`, records `outputPath` into `RecentProjectsStore`, and opens `MediaOutputPreviewDialog` with `Share`.

## Key Contracts & Interfaces
- `NexoCoreEngine`: `planUniformSplitTypeB`, `planCustomSplitTypeB`, `buildSegmentArtifactNames`, `canTransitionJobState`, `computeFadeGain`, `applyFadeEnvelopePcm16`, `buildId3v23Tag`, `buildMp4UdtaCoverBox`.
- `MediaPipelineRepository`: `inspectMedia`, `extractEmbeddedCover`, `extractVideoFrame`, `cachePickedCoverImage`, `loadWaveformPeaks`, `buildVideoBatchJobs`, `buildAudioExportJob`, `buildMergeJob`, `buildCompressJob`, `processJobProgress`.
- `PresetsRepository`: `readPresets`, `savePresets`.
- `SettingsRepository`: `readThemeMode`, `saveThemeMode`, `readLanguage`, `saveLanguage`, `readOutputFolderUri`, `readOutputFolderLabel`, `saveOutputFolder`, `readVideoCoverEmbedMode`, `saveVideoCoverEmbedMode`; `APP_AUTHOR_NAME = "Nguyen Thanh An"`.
- Resource ownership: `:core:ui` owns `com.nexo.tool.core.ui.R`; `:app` owns `com.example.R` and `com.example.BuildConfig`.

## Current State & Verification Notes
- **Current App Version (`version.json`):** `stable` `1.5.0` (`versionCode = 7`, tag `v1.5.0`, draft) / `beta` `1.6.0-beta.1` (`versionCode = 8`, tag `v1.6.0-beta.1`, draft).
- **Zero sample/mock items & zero "coming soon" stubs:** Studio Recents, Presets, Video Splitter, Audio Studio, Export Queue, Merge, and Compress all start cleanly empty with `NexoEmptyStateCard` and run real on-device pipelines.
- **Verified checks:** `./gradlew :core:native-engine:test :app:testDebugUnitTest :app:verifyAppVersion :app:verifyWorkflowLifecycle -Pnexotool.requireGitHistory=false` → **BUILD SUCCESSFUL** (`NexoCoreEngineTest`: 10 tests, `NexoToolRobolectricTest`: 5 tests, `VideoCoverPipelineTest`: 4 tests, `version.json`, and workflow lifecycle).
- `(unconfirmed)` C++17 native binary (`libnexotool_engine.so`) & CTest (`nexotool_core_test`) cannot be compiled in this sandbox (no NDK / `cmake` / `g++` installed); verified by GitHub Actions CI (`cpp-tests` + Android build).
- `(unconfirmed)` Hardware `MediaExtractor`/`MediaMuxer`/`MediaCodec` + EGL14 pipelines (`RealAudioDspExporter`, `FrameAccurateVideoTrimmer`, `SmartMediaMergeTranscoder`, `RealVideoCompressor`) and `MediaExportForegroundService`/`FileProvider` sharing require physical device or emulator runtime verification.
- `(unconfirmed)` External GitHub Action references use official major tags (`@v4`/`@v2`) — pin exact 40-char commit SHAs before running `--strict-sha`.
- `(unconfirmed)` Workspace root is not initialized as a `.git` repo in this sandbox.
