# NexoCut — Codebase Map

## Tech Stack & Build
- **App Name:** `NexoCut` (`strings.xml`, `settings.gradle.kts`, `metadata.json`)
- **Application ID:** `com.nexo.tool` (`namespace = "com.example"` retained for `R` and template manifest compatibility)
- **Toolchain:** Gradle `9.3.1`, AGP `9.1.1`, Kotlin `2.4.21` (built-in AGP Kotlin), Java `11` (`compileOptions`), `compileSdk = 37`, `targetSdk = 37`, `minSdk = 24`, Configuration Cache enabled (`org.gradle.configuration-cache=true`).
- **UI:** Jetpack Compose + Material 3 Dark-First Studio theme, bundled static fonts (`Plus Jakarta Sans`, `JetBrains Mono` in `app/src/main/res/font/`).
- **Native Core:** C++17 static library (`nexotool_core`) + JNI shared library (`nexotool_engine`) defined in `app/src/main/cpp/CMakeLists.txt`.
- **Verification Policy:** No APK build in this environment; verified via `./gradlew :app:testDebugUnitTest :app:verifyWorkflowLifecycle` and isolated Python/Git lifecycle tests.

## Module & Folder Map
Single Gradle module (`:app`) chosen to avoid adding unapproved Gradle plugins/dependencies while enforcing strict package-level **Feature-first + API/Impl** boundaries under `app/src/main/java/com/nexo/tool/`:
- `app/src/main/java/com/example/MainActivity.kt` — Thin edge-to-edge activity delegating to `NexoToolApp()`.
- `app/src/main/java/com/nexo/tool/app/NexoToolApp.kt` — Constructor-injected root shell, bottom navigation, dialogs, and one-shot effect routing.
- `app/src/main/java/com/nexo/tool/core/model/DomainModels.kt` — Pure Kotlin immutable models (zero `android.*` imports).
- `app/src/main/java/com/nexo/tool/core/common/CommonUtils.kt` — Pure Kotlin `DispatcherProvider` & `TimeFormatter`.
- `app/src/main/java/com/nexo/tool/core/nativeengine/` — Explicit `NexoCoreEngine` contract + `JniNativeBridge` (loads `libnexotool_engine.so`, falls back cleanly to 1:1 `ReferenceCoreEngine` on JVM/Robolectric).
- `app/src/main/java/com/nexo/tool/core/mediaandroid/MediaPipelineRepository.kt` — Background-thread media boundary (`Dispatchers.Default` / `Dispatchers.IO`).
- `app/src/main/java/com/nexo/tool/core/ui/` — Dark studio theme tokens (`NexoColors.kt`, `NexoTheme.kt`) and `CoverThumbnail.kt` (Photo Picker URI decode on `Dispatchers.IO`).
- `app/src/main/java/com/nexo/tool/feature/studio/{api,impl}/` — Studio Bento hub, search, recent projects.
- `app/src/main/java/com/nexo/tool/feature/videosplitter/{api,impl}/` — Video preview, Type-B overlap timeline, uniform/custom cuts, Photo Picker per-segment cover selection, batch export CTA.
- `app/src/main/java/com/nexo/tool/feature/audiostudio/{api,impl}/` — Waveform trimmer, Fade In/Out cards, format chips (`MP3 320kbps`, `192kbps`, `AAC`), ID3v2 editor & cover picker.
- `app/src/main/java/com/nexo/tool/feature/exportqueue/{api,impl}/` — Sequential export queue UI with paired cover names and state transitions.
- `app/src/main/java/com/nexo/tool/feature/presets/{api,impl}/` — Video/Audio presets with Play-compliant internal icons.
- `app/src/main/cpp/` — C++17 core: `timeline_planner.{hpp,cpp}`, `batch_queue_planner.{hpp,cpp}`, `audio_dsp.{hpp,cpp}`, `container_metadata.{hpp,cpp}`, `nexotool_jni.cpp`, `CMakeLists.txt`.

### Versioning & GitHub Workflow Lifecycle
- `version.json` — Single source of truth for app `stable` (`vMAJOR.MINOR.PATCH`) and `beta` (`vMAJOR.MINOR.PATCH-beta.N`) channels, `maxIssuedVersionCode`, and immutable history. Read by `app/build.gradle.kts`.
- `.github/workflow-version.json` — Independent CI/CD workflow metadata (`wf/vMAJOR.MINOR.PATCH` prefix), allowed secrets, registered workflows, and milestones.
- `scripts/versioning/version_manager.py` — Validates `version.json` against full Git history/tags, resolves Gradle metadata, and generates separate `docs/releases/CHANGELOG_STABLE.md` and `docs/releases/CHANGELOG_BETA.md`.
- `scripts/versioning/workflow_manager.py` — Validates YAML syntax, job DAG, permissions, secrets allowlist, concurrency guards, action SHA pinning audit, `PATCH`/`MINOR`/`MAJOR` diff classification, independent workflow rollback, and provenance JSON generation.
- `.github/actions/` — Composite actions `setup-android-toolchain`, `decode-release-keystore` (maps `RELEASE_KEYSTORE_BASE64`, `RELEASE_STORE_PASSWORD`, `RELEASE_KEY_PASSWORD`, `RELEASE_KEY_ALIAS == "upload"`).
- `.github/workflows/` — `ci.yml`, `workflow-lint.yml`, `reusable-validate.yml`, `reusable-build.yml`, `release-beta.yml`, `release-stable.yml`, `workflow-rollback.yml`.
- `docs/WORKFLOW_LIFECYCLE.md` — Lifecycle rules, secrets mapping, and rollback instructions.

## Entry Points & Core Flows
1. `MainActivity.onCreate()` → `enableEdgeToEdge()` → `NexoToolApp()`.
2. `StudioScreen` → opens `VideoSplitterScreen`, `AudioStudioScreen`, or switches tabs (`ExportQueueScreen`, `PresetsScreen`).
3. `VideoSplitterViewModel` computes **Type-B overlap** segments (`seg[0] = [b0, b1]`, `seg[i] = [max(0, b_i - overlapMs), b_{i+1}]`) off the Main thread via `NexoCoreEngine` and queues paired media+cover jobs into `ExportQueueViewModel`.
4. `AudioStudioViewModel` loads waveform peaks on `Dispatchers.Default`, edits trim/fade/ID3 metadata, and queues MP3/AAC exports.

## Key Contracts & Interfaces
- `NexoCoreEngine`: `planUniformSplitTypeB`, `planCustomSplitTypeB`, `buildSegmentArtifactNames`, `canTransitionJobState`, `computeFadeGain`, `buildId3v23Tag`.
- `MediaPipelineRepository`: `loadWaveformPeaks`, `buildVideoBatchJobs`, `buildAudioExportJob`, `processJobProgress`.
- Gradle tasks: `:app:verifyAppVersion`, `:app:generateChangelogs`, `:app:verifyWorkflowLifecycle`.

## Current State & Verification Notes
- Unit & Robolectric tests pass via `./gradlew :app:testDebugUnitTest -Pnexotool.requireGitHistory=false` (13/13 passed).
- Versioning & workflow lifecycle scripts verified across 13 isolated Git test scenarios (all passed).
- `(unconfirmed)` C++17 native binary compilation (`libnexotool_engine.so`) could not run here because no Android NDK / `cmake` / `g++` is installed in this container.
- `(unconfirmed)` External Android `MediaExtractor`/`MediaMuxer`/`MediaCodec` hardware export execution and real `google-services.json` signing are not exercised in this container.
- `(unconfirmed)` External GitHub Action references currently use official major tags (`@v4`/`@v2`) — pin exact 40-char commit SHAs before running `--strict-sha` in production CI.
- `(unconfirmed)` Workspace root is not initialized as a `.git` repo in this sandbox; `version_manager.py validate --require-git` enforces full history automatically once pushed to GitHub.
