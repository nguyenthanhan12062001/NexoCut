# NexoCut

**NexoCut** (`com.nexo.tool`) is a local-first, modular Android video and audio studio built with **Kotlin**, **Jetpack Compose (Material 3)**, **Android MediaCodec / MediaExtractor / MediaMuxer + OpenGL ES (EGL14)**, and a **C++17 native engine** over JNI.

All media editing, timeline planning, PCM audio DSP, container metadata tagging, hardware video transcoding, and batch exporting run strictly on-device with zero cloud dependency.

---

## Core Capabilities

| Tool | Capabilities |
| :--- | :--- |
| **Split Video & Covers** | Uniform splits or custom cut points with **Type-B continuity overlap** (`exportStart = max(0, coreStart - overlap)`), live **Cut-at-Playhead**, optional **Frame-Accurate H.264/AVC** re-encode mode alongside fast **Keyframe Lossless** trimming, per-segment **& batch-applied** cover art via the zero-permission Android Photo Picker, and direct in-MP4 cover embedding (**MP4 `covr` metadata atom** or **0.5s H.264 intro frame** selectable in Settings). |
| **Audio Studio (MP4 to MP3 & Trim/Edit)** | Real PCM waveform decoding, precision trim range sliders, **C++17 DSP Fade In/Out** and **Peak Normalization** (`ApplyFadeEnvelopePcm16` → `.m4a` AAC-LC export), lossless stream copy when DSP effects are off, live fade preview in `MediaPlayer`, and full **ID3v2.3** tag editing (`TIT2`, `TPE1`, `TALB`, `APIC` embedded cover art). |
| **Merge Media (Video & Audio)** | Multi-file picker, drag-free up/down reordering, fast lossless stream concatenation for matching clips, automatic **Smart Merge** normalization (H.264/AVC + aspect-fit rotation/letterboxing via `EglVideoSurfaceBlitter` + 44.1 kHz stereo AAC-LC) when video specs differ, and direct MP3 frame concatenation with duplicate ID3v2 stripping. |
| **Compress Video** | Hardware **H.264/AVC MediaCodec** transcoder with `1080p (4 Mbps)`, `720p (2.5 Mbps)`, `480p (1.2 Mbps)`, and `Custom (0.5–8 Mbps)` presets, selectable **Target FPS** (`Original`, `30 FPS`, `60 FPS`), live estimated file size & savings ratio, rotation preservation, and lossless audio passthrough. |
| **Batch Export Queue & Background Service** | FIFO auto-advancing execution queue with `Cancel` and `Retry`, live progress notifications backed by a Play-compliant `dataSync` **`MediaExportForegroundService`**, built-in audio/video preview dialog, and direct **`FileProvider` Share Sheet** integration. |
| **Presets, Recents & Localization** | Persistent Video/Audio presets, Recent Projects history with quick **Play / Share / Reopen in Editor** modal, **System / Light / Dark** Studio Bento UI, instant **Vietnamese & English** switching, custom **SAF (`OpenDocumentTree`)** output folder selection, and live **C++17 Core** status indicator. |

---

## Architecture

NexoCut enforces a **22-module Feature-first (`:api` / `:impl`)** Gradle architecture with strict **Unidirectional Data Flow (MVI / StateFlow)** and zero cross-feature `:impl` dependencies.

```
:app                         Composition root, Foreground Service, FileProvider Share, Recents Store
 ├── :core:model             Pure Kotlin domain models (zero android.* imports)
 ├── :core:common            Pure Kotlin dispatchers & time formatters (zero android.* imports)
 ├── :core:native-engine     Typed NexoCoreEngine contract, JniNativeBridge, 1:1 JVM ReferenceCoreEngine
 ├── :core:media-android     MediaExtractor / MediaMuxer / MediaCodec / EGL14 / C++17 DSP pipelines
 ├── :core:ui                Studio Light/Dark M3 theme, reusable Bento cards, shared preview dialog, i18n strings
 └── :feature:<name>
      ├── :api               Pure Kotlin navigation routes, UiState, UiEvent contracts
      └── :impl              Compose UI, ViewModel, Repository implementations
```

### Feature Modules
- `:feature:studio:{api,impl}` — Studio Bento hub, tool search, and recent export history
- `:feature:videosplitter:{api,impl}` — Type-B overlap splitting, Cut-at-Playhead, frame-accurate/lossless trim
- `:feature:audiostudio:{api,impl}` — Waveform extraction, live Fade preview, C++17 DSP & ID3v2.3 editor
- `:feature:merge:{api,impl}` — Video & Audio multi-clip lossless/normalized concatenation
- `:feature:compress:{api,impl}` — Hardware H.264 compression with bitrate & target FPS controls
- `:feature:exportqueue:{api,impl}` — Sequential batch execution queue, preview modal, and share actions
- `:feature:presets:{api,impl}` — Persistent Video and Audio export presets
- `:feature:settings:{api,impl}` — Theme, instant VI/EN language picker, SAF output folder, C++17 core diagnostics

### C++17 Native Engine (`app/src/main/cpp/`)
- **`timeline_planner.{hpp,cpp}`** — Type-B uniform & custom cut boundary calculations and short-tail merging
- **`batch_queue_planner.{hpp,cpp}`** — Sanitized artifact naming and export job state-machine validation
- **`audio_dsp.{hpp,cpp}`** — Linear Fade In/Out curve, safe peak normalization (`ComputePeakNormalizationGain`), and PCM16 DSP (`ApplyFadeEnvelopePcm16`)
- **`container_metadata.{hpp,cpp}`** — Binary ID3v2.3 (`TIT2`, `TPE1`, `TALB`, `APIC`) and MP4 `udta -> meta -> hdlr + ilst -> covr -> data` box builders
- **`nexotool_jni.cpp`** — JNI exports bridged through `NexoCoreEngine` / `JniNativeBridge` (with 16 KB page-size linker support in `CMakeLists.txt`)

---

## Tech Stack

- **Language & UI:** Kotlin `2.4.21`, Jetpack Compose (BOM `2026.06.01`), Material Design 3, static bundled `Plus Jakarta Sans` & `JetBrains Mono` fonts
- **Build System:** Gradle `9.3.1`, Android Gradle Plugin `9.1.1`, CMake `3.22.1` (`-std=c++17`), `compileSdk = 37`, `targetSdk = 37`, `minSdk = 24`
- **Media & Graphics:** `MediaExtractor`, `MediaMuxer`, `MediaCodec`, `MediaMetadataRetriever`, OpenGL ES / `EGL14`
- **Testing:** JUnit 4, Robolectric `4.16.1`, Jetpack Compose UI Test, standalone C++17 `CTest` (`nexotool_core_test`)

---

## Verification & Testing

### JVM Unit & Robolectric Tests + Version Lifecycle Checks
```bash
./gradlew :core:native-engine:test :app:testDebugUnitTest :app:verifyAppVersion :app:verifyWorkflowLifecycle -Pnexotool.requireGitHistory=false
```

### Standalone C++17 Native Core Tests (CMake + CTest)
```bash
cmake -S app/src/main/cpp -B build-cpp -DNEXOTOOL_BUILD_TESTS=ON
cmake --build build-cpp --parallel
ctest --test-dir build-cpp --output-on-failure
```

### Build Debug / Release APK
```bash
./gradlew :app:assembleDebug
```

---

## Versioning & CI/CD Workflows

Release metadata is centrally managed in `version.json` (currently **`1.10.1`** / `versionCode = 19`) and enforced via `scripts/versioning/` and `.github/workflows/`:
- **`ci.yml`** — Validates `version.json` & workflow DAGs, executes JVM/Robolectric tests, and builds/runs C++17 `nexotool_core_test` via CTest.
- **`release-beta.yml` / `release-stable.yml`** — Automated artifact builds, changelog generation (`docs/releases/`), and tagged releases.

---

## Privacy & Play Policy Compliance

- **100% On-Device Processing:** Media files never leave the device; no accounts, analytics, or external AI/cloud uploads are used.
- **Least-Privilege Media Access:** Uses zero-permission **Android Photo Picker** (`PickVisualMedia` / `PickMultipleVisualMedia`) and **Storage Access Framework** (`OpenDocument` / `OpenDocumentTree`) instead of broad storage permissions (`READ_MEDIA_*` / `MANAGE_EXTERNAL_STORAGE`).

---

## Developer

**Nguyen Thanh An** (`ngthan120601@gmail.com`) — [CODEBASE_MAP](docs/CODEBASE_MAP.md) • [Workflow Lifecycle](docs/WORKFLOW_LIFECYCLE.md)

---

## License

This project is distributed under the **NexoCut Non-Commercial Software License** — see [LICENSE](LICENSE) for full terms. Personal, educational, and research use is permitted with attribution; commercial use, monetization, or commercial redistribution requires prior written permission from the author.
