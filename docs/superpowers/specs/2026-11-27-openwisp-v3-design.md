# OpenWisp 3.0 — Architecture, Audio, Model & Visual Overhaul Design

**Date:** 2026-11-27  
**Repository:** `MrNeBwa/OpenWIsp`  
**License:** Apache-2.0  
**Primary Languages (Phase 1):** English (`en`) & German (`de`) — extensible for Russian (`ru`), Polish (`pl`), and additional locales next  
**Primary Verification Device:** Connected rooted Redmi Note 10 Pro (`M2101K6G` / `sweet`, Snapdragon 732G `SM7150`, ARMv8.2-A `fp16`+`dotprod` without `i8mm`, 6 GB RAM / ~2.8 GB available, Android 16 API 36, Magisk root)

---

## 1. Intent & Why

OpenWisp is an open-source, privacy-first Android voice dictation overlay (an open alternative to Wispr Flow and Gboard voice typing) that works inside any app (Telegram, WhatsApp, Signal, Slack, Discord, email, notes).

The current prototype (`WispFlow v2.2.2`) works on a single flagship phone (Snapdragon 8 Gen 3, Russian-only UI/prompts) and suffers from five critical gaps preventing it from being a reliable, star-worthy open-source project:
1. **Hardware incompatibility (`SIGILL`):** Both native C++ engines hardcode `-DGGML_CPU_ARM_ARCH=armv8.2-a+fp16+dotprod+i8mm`, which crashes on mid-range ARM64 CPUs lacking `i8mm` (including the test phone's Snapdragon 732G).
2. **Noise fragility in real life (U-Bahn / crowds):** `AudioEnhancer` uses only an 85 Hz biquad filter and RMS soft noise gate, which fails in subway roar, train screech, PA announcements, and overlapping crowd speech.
3. **Outdated / Russian-centric model & prompt stack:** Prompts hardcode Russian and male first-person grammar; catalog lacks 2025–2026 top EN/DE compact models (`Canary 180M Flash`, `Qwen3.5-0.8B/2B`).
4. **Single-palette Wispr Flow clone UI:** Hardcoded dark lavender palette, Russian-only strings, no light/color themes, and no user-selectable Gboard-style live online dictation option.
5. **Not open-source ready:** Zero git commits, missing license, untracked 82 MB APK in root, hardcoded keystore password in `app/build.gradle.kts`, and `third_party/` ignored instead of reproducible submodules.

**Success criteria:**
- Installs, launches, and runs end-to-end **without crashes** on the connected rooted Redmi Note 10 Pro (SM7150, 6 GB RAM) with live measured benchmarks.
- Demonstrates dramatic noise/crowd suppression using neural models already supported by `sherpa-onnx-2.0.3.aar`.
- Delivers a fresh, modern minimalist multi-theme UI (app + floating overlay) localized cleanly in English and German.
- Lets users switch effortlessly between **Local Offline** (default, private), **Live System** (Gboard-like real-time streaming), and **Cloud API (BYOK)** (optional OpenAI-compatible endpoint).
- Ships on GitHub with clean feature-branch history, Apache-2.0 license, CI workflow, human-written `README.md`, and a concrete GitHub growth strategy.

---

## 2. Goals, Non-Goals & Anti-Goals

### Goals
- **Universal ARM64 native compatibility + maximum speed** on both mid-range (SM7150, 6 GB) and flagship (Snapdragon 8 Gen 3+, 12–16 GB) Android phones, with 16 KB page alignment preserved.
- **3-tier neural Audio Shield** for U-Bahn and crowded areas: bundled `TEN-VAD` + `GTCRN` (~665 KB total, works out of the box), downloadable `DPDFNet-2/4` (~10–12 MB for heavy subway roar), and downloadable `VoxLock` (~72 MB target-speaker isolation with 3–5 s voice enrollment).
- **Best-in-class HuggingFace EN/DE (+ multilingual) models** verified live on device, with RAM-tier recommendations and safe fallback.
- **Selectable Dictation Modes:** Local Offline (default), Live System (Gboard-style streaming), and Cloud BYOK (Groq/OpenAI/self-hosted OpenAI-compatible).
- **Modern minimalist multi-theme visual rewrite from scratch** (6 curated color themes including Light, Dark, and Material You Dynamic, synced to both app and floating overlay).
- **Full EN + DE localization** (including German `Du` vs `Sie` register toggle and German messenger placeholder detection), engineered for drop-in `values-ru` / `values-pl` community PRs.
- **Clean code architecture & GitHub readiness:** clear separation of concerns, unit tests, Apache-2.0 license, git submodules for `third_party/`, zero leaked secrets, human-written `README.md`, and `docs/GROWTH_STRATEGY.md`.

### Non-Goals
- Full Input Method Editor (IME) soft keyboard replacement (OpenWisp remains a universal floating overlay + Quick Settings Tile + Accessibility auto-insert that works alongside any keyboard).
- Hosting a proprietary cloud backend or collecting any analytics/telemetry.
- Building iOS or desktop apps in this release.
- Supporting 32-bit `armeabi-v7a` devices (modern on-device LLMs require 64-bit `arm64-v8a` address space).

### Anti-Goals (Failure even if code compiles)
- Crashing with `SIGILL` or OOM on a 6 GB RAM mid-range phone (`SM7150`).
- Sending any audio or text over the network while in default `LOCAL_OFFLINE` mode.
- Requiring mandatory downloads just to test basic neural noise cancellation (bundled `GTCRN` + `TEN-VAD` must work immediately).
- Leaving hardcoded Russian strings, hardcoded personal gender assumptions, or hardcoded keystore credentials in the codebase.
- Generic AI-generated "buzzword soup" `README.md`.

---

## 3. Approaches Considered

| Approach | Summary | Trade-offs | Decision |
|---|---|---|---|
| **1. OpenWisp 3.0 Full Overhaul + 3-Tier Neural Audio + Multi-Theme Minimalist UI + Online/Gboard Mode** | Fix native ARM64 compatibility, curate best HF EN/DE models, build 3-tier neural Audio Shield (`GTCRN` + `DPDFNet` + `VoxLock` + `TEN-VAD`), add Local / Live-System / Cloud-BYOK modes, rewrite visual layer with 6 minimalist themes, ship clean repo + README + star strategy across parallel agent branches. | Highest engineering scope (~4 parallel feature branches + device benchmarking), but creates a genuine technical moat (U-Bahn + Crowd Voice Lock) and broad user appeal. | **Selected** (with user additions: multi-theme minimalist color system + Gboard-like online mode) |
| **2. Ultra-Light Offline Only** | Bundle `GTCRN` + `DPDFNet-2` only, skip `VoxLock` voiceprint isolation and skip online/live modes. | Faster to build, smaller download, but loses both crowd speaker isolation (the biggest GitHub differentiator) and zero-download Gboard-style instant typing. | Rejected |
| **3. Streaming-First Local ASR** | Replace offline batch ASR with continuous local `OnlineRecognizer` + `OnlineSpeechDenoiser`. | Live local preview feels responsive in English, but `sherpa-onnx` streaming models have lower German accuracy than offline Canary/Parakeet TDT v3 and throttle CPU thermally on SM7150. | Rejected (live streaming instead solved cleanly via optional `LIVE_SYSTEM` mode) |

---

## 4. Technical Architecture & Module Boundaries

### 4.1 Repository & Branch Strategy
The repository starts from a clean initial baseline commit on `main` (migrated from unborn `master`) with:
- Root `LICENSE` (Apache-2.0)
- Proper git submodules for `third_party/llama.cpp` (pinned to `b12681`) and `third_party/whisper.cpp` (pinned to `v1.9.6`)
- **`sherpa-onnx-2.0.3.aar` (52.4 MB) excluded from git** to avoid GitHub's 50 MiB blob warning and permanent clone bloat *(Builder call)*: `scripts/setup-deps.sh` and a Gradle verification task fetch `https://github.com/k2-fsa/sherpa-onnx/releases/download/v2.0.3/sherpa-onnx-2.0.3.aar` and verify SHA-256 (`4c766e2e74c9d33d595338c21fe3b305c73ba45d47e96a235675c33142a2ec50`). Bundled baseline neural audio assets (`gtcrn_simple.onnx` 536 KB + `ten-vad.int8.onnx` 130 KB, total ~666 KB) are also downloaded + SHA-256 verified by `scripts/setup-deps.sh` into `app/src/main/assets/models/` (gitignored, or optionally cached in CI) so the repo remains pure source code.
- `.gitignore` excluding `*.apk`, `*.aab`, `*.jks`, `*.keystore`, `keystore.properties`, `app/libs/*.aar`, `app/src/main/assets/models/*.onnx`, and build artifacts
- Removed untracked `WispFlow-v2.2.2-arm64.apk` and removed hardcoded signing password from `app/build.gradle.kts` (reads optional `keystore.properties` or env vars `OPENWISP_STORE_*`, falls back to debug signing)
- GitHub Actions CI (`.github/workflows/android-ci.yml`) runs unit tests and builds **three tuned ARM64 release APK variants** via `-PwispArmArch`:
  - `openwisp-arm64-universal.apk` (`armv8-a` — runs on every 64-bit Android phone incl. Snapdragon 680/665/845)
  - `openwisp-arm64-dotprod.apk` (`armv8.2-a+fp16+dotprod` — local dev default; runs fast on SM7150 & modern mid-range/flagships)
  - `openwisp-arm64-flagship-i8mm.apk` (`armv8.2-a+fp16+dotprod+i8mm` — peak +20–40% LLM speed on Snapdragon 8 Gen 2/3/Elite)

Feature development is cleanly separated across parallel subagent branches (using isolated workspaces / git worktrees) and merged sequentially into `main` with full verification after each merge:
1. `chore/repo-foundation` — License, `.gitignore`, submodules, `scripts/setup-deps.sh`, signing hygiene, package/branding baseline, CI workflow.
2. `feat/native-and-models` — ARM64 `-PwispArmArch` build parameterization (`armv8.2-a+fp16+dotprod` default), KV-cache `Q8_0` quantization, RAM-tier advisor, HuggingFace model catalog (Canary 180M Flash, Parakeet TDT v3, Qwen3.5-0.8B/2B, Qwen2.5-1.5B, Qwen3-4B, Whisper, GigaAM v3), decoupled `OpenAiCompatibleClient` (BYOK STT + LLM), `LiveSystemSpeechEngine` (Gboard-like), strict privacy-enforced `LOCAL_OFFLINE` no-model handling.
3. `feat/ubahn-neural-audio` — Bundled `gtcrn_simple.onnx` + `ten-vad.int8.onnx` asset loading, `SherpaSpeechDenoiser` (`GTCRN` / `DPDFNet` / `VoxLock`), `NeuralVadTrimmer`, `VoiceEnrollmentManager`, upgraded `VoiceRecorder` & `AudioEnhancer`, before/after `AudioTrack` playback helper.
4. `feat/minimalist-themes-ui` — Complete visual rewrite: 6 minimalist themes (`OpenWispTheme` + `FlowPalette` sync), redesigned 4-tab Compose UI + theme picker sheet + audio shield / voiceprint UI + engine mode switcher + quick `EN | DE` language pill + redesigned Dynamic-Island-style `OverlayPillView` + full EN & DE `strings.xml` + multilingual `PromptBuilder` (with German `Du`/`Sie` register) & `PlaceholderDetector`.
5. `docs/readme-and-growth` — Real device benchmark collection on connected Redmi Note 10 Pro, human-written `README.md`, `CONTRIBUTING.md`, GitHub templates, and `docs/GROWTH_STRATEGY.md`.

### 4.2 Application Package Separation & Contracts
Keep JNI symbols (`com.wispflow.llama.LlamaEngine`, `com.wispflow.whisper.WhisperEngine`) stable to avoid fragile native header rewrites, while setting public `applicationId = "dev.openwisp.app"` and app display name `OpenWisp` *(Builder call — user may override)*.

#### Dictation Mode & Privacy Contracts *(Resolved from Engineering Review)*
1. **`LOCAL_OFFLINE` (Default — Strict Zero-Network Guarantee):**
   - Never silently falls back to Android `SpeechRecognizer` or any network call.
   - On a fresh install before any local STT model is downloaded, tapping Dictate surfaces an actionable **Setup / Model Missing state** in both `HomeScreen` and `OverlayPillView` with two 1-tap actions: **"Download Canary 180M (~198 MB)"** or **"Switch to Live System (Gboard-style)"**.
2. **`LIVE_SYSTEM` (Gboard-Style Real-Time Streaming):** *(Builder calls below — user may adjust)*
   - Uses Android's `SpeechRecognizer` with `EXTRA_PREFER_OFFLINE = false` and proper BCP-47 locale (`en-US`, `de-DE`, `ru-RU`, `pl-PL`, or system default for `auto`). Audio Shield is intentionally bypassed because the OS recognizer owns the mic.
   - **Partials display:** Streams live partial text directly inside OpenWisp's floating overlay pill (and Home playground) rather than mutating third-party `EditText` spans mid-speech (avoids Telegram/WhatsApp cursor corruption), then inserts the final text cleanly in one shot.
   - **Multi-pause continuity:** Automatically restarts and stitches segments across brief OS silence timeouts (`ERROR_NO_MATCH` / `onResults`) until the user explicitly taps Confirm or releases Push-to-Talk.
   - **Post-STT polishing:** Inserts immediately with fast `RuleBasedCleaner` by default for instant Gboard feel, with an optional toggle `"Polish Live results with local LLM"` (OFF by default).
3. **`CLOUD_BYOK` (Decoupled Online API with U-Bahn Offline Fallback):**
   - **Decoupled STT and Polisher endpoints** so LLM-only servers (Ollama, LM Studio) and STT-only servers work cleanly together:
     - *Cloud STT Provider:* `GROQ_WHISPER`, `OPENAI_WHISPER`, `CUSTOM_WHISPER_URL`, or `USE_LOCAL_STT` (pairs local Canary/Parakeet/Whisper with cloud or LAN Ollama/LM Studio polishing!).
     - *Cloud LLM Provider:* `GROQ_LLM`, `OPENAI_LLM`, `CUSTOM_OPENAI_COMPAT` (Ollama / LM Studio / vLLM), `USE_LOCAL_LLM`, or `OFF` (rule-based only).
   - **Auto-fallback on dropped signal (e.g., entering U-Bahn tunnel):** Configurable toggle (ON by default) automatically falls back to any downloaded local STT/LLM model if a cloud HTTP request fails/times out, tagging the result pill clearly with `"Offline fallback"`.
   - Local neural Audio Shield still runs before cloud STT upload when enabled, improving cloud accuracy in loud trains too.
4. **Canary 180M Flash Language Handling:**
   - `OfflineCanaryModelConfig` requires an explicit language in `{en, de, es, fr}` (no `"auto"` detection) and configures `srcLang = tgtLang = resolvedLang`, `usePnc = true` (same-language dictation; cross-language translation is out of scope for Phase 1).
   - When Canary is selected and language is `"auto"`, OpenWisp maps `"auto"` to the Android device locale if it is in `{en, de, es, fr}` (otherwise `"en"`), and displays a prominent 1-tap **`EN | DE`** language pill directly on `HomeScreen` and the floating recording bar so switching languages takes a single tap. Switching language dynamically reconfigures Canary via `OfflineRecognizer.setConfig(...)` (or reloads cleanly if needed).

Inside `app/src/main/kotlin/com/wispflow/app/`:
- `audio/`
  - `AudioModels.kt` — `NoiseShieldMode` (`OFF`, `BALANCED_GTCRN`, `SUBWAY_DPDFNET`, `CROWD_VOXLOCK`), `AudioEnhanceConfig`, `AudioDiagnostics` (input RMS, output RMS, estimated SNR delta, processing ms, denoise engine used).
  - `AudioEnhancer.kt` — Classical pre-conditioning (80 Hz Butterworth HPF) + post-conditioning (SNR-guarded adaptive gain + soft-knee peak limiter).
  - `SherpaSpeechDenoiser.kt` — Wraps `sherpa-onnx` `OfflineSpeechDenoiser` for `GTCRN` (from APK assets), `DPDFNet-2/4` (from model storage, tuned `attenuationLimitDb = 24f`), and `VoxLock` (from model storage + enrolled `voice_sample.wav`). Graceful fallback to bundled `GTCRN` if selected model isn't downloaded.
  - `NeuralVadTrimmer.kt` — Wraps `sherpa-onnx` `Vad` with bundled `ten-vad.int8.onnx` (from APK assets) to strip non-speech U-Bahn rumble before/after speech and detect silence-only recordings.
  - `VoiceEnrollmentManager.kt` — Records, validates (3–6 s, non-silent RMS check), stores (`filesDir/voiceprint/voice_sample.wav` as 16 kHz mono 16-bit WAV), plays back, and deletes the user's VoxLock voice sample.
  - `AudioPreviewPlayer.kt` — Lightweight `AudioTrack` PCM player for comparing Raw vs Denoised audio in the app's Audio Shield test card.
  - `VoiceRecorder.kt` — Low-latency 16 kHz mono PCM capture + live RMS/spectrum amplitude bands for equalizer visualization; returns both `rawSamples` and `enhancedSamples` + `AudioDiagnostics`.
- `ai/`
  - `DictationMode.kt` — `DictationMode` (`LOCAL_OFFLINE`, `LIVE_SYSTEM`, `CLOUD_BYOK`), `CloudSttProvider`, `CloudLlmProvider`, `CloudConfig`.
  - `stt/SherpaSttEngine.kt` — Supports `SHERPA_NEMO_CTC` (GigaAM v3), `SHERPA_NEMO_TRANSDUCER` (Parakeet TDT 0.6B v3), and **`SHERPA_NEMO_CANARY`** (`OfflineCanaryModelConfig` with dynamic `srcLang = tgtLang` and `usePnc = true`).
  - `stt/LiveSystemSpeechEngine.kt` — Upgraded Gboard-style live streaming wrapper around Android `SpeechRecognizer` with continuous multi-pause stitching, online streaming (`EXTRA_PREFER_OFFLINE = false`), and EN/DE/RU/PL/auto BCP-47 mapping.
  - `cloud/OpenAiCompatibleClient.kt` — Zero-extra-dependency `HttpURLConnection` client for optional decoupled Cloud BYOK (`POST /audio/transcriptions` with in-memory 16 kHz WAV + `POST /chat/completions`), supporting Groq, OpenAI, and custom LAN endpoints (Ollama / LM Studio / self-hosted Whisper).
  - `llm/PromptBuilder.kt` & `llm/RuleBasedCleaner.kt` — Multilingual EN + DE (+ RU/PL ready) prompts, neutral by default, configurable German formality (`Du` casual / `Sie` formal / `Auto`), configurable filler cleanup (`um, uh, like`, `äh, ähm, halt, quasi`, `эээ, ну, типа`).
  - `WispPipeline.kt` — Clean orchestrator delegating to Audio Shield → STT (`Local` / `LiveSystem` / `Cloud`) → Polisher (`Local LLM` / `Cloud LLM` / `RuleBased`) → Output (`AccessibilityService` / `Clipboard`). Enforces strict zero-network in `LOCAL_OFFLINE` and exposes last raw/denoised buffers for A/B audio testing.
  - `ModelDownloader.kt` — Resumable HTTP downloader supporting single files, multi-part HuggingFace directories, and `.tar.bz2` archive extraction (for `sherpa-onnx-voxlock-int8.tar.bz2`, using `org.apache.commons:commons-compress`).
- `data/`
  - `DeviceCapabilities.kt` — Inspects total/available RAM, CPU core count, and `/proc/cpuinfo` flags (`asimdhp`, `asimddp`, `i8mm`) to classify device tier (`COMPACT_6GB`, `STANDARD_8GB`, `FLAGSHIP_12GB`) and recommend optimal defaults.
  - `ModelCatalog.kt` — Curated HuggingFace & Sherpa-ONNX catalog across `STT`, `LLM`, and `DENOISER` kinds with verified URLs, byte sizes, language tags (`EN`, `DE`, `25 EU`, `RU`, `99 langs`), and RAM tier badges.
  - `AppSettings.kt` / `SettingsRepository.kt` — Versioned JSON settings with backward-compatible `@SerialName` annotations and secure local storage for optional Cloud API key (never serialized into exported logs).
- `overlay/`
  - `FlowPalette.kt` — Generates overlay colors dynamically from the active `AppThemeId` (all 6 minimalist themes + Light/Dark parity).
  - `FlowVectorWidgets.kt` — Precision minimalist vector waveform pill, live 9-band equalizer, audio-shield status indicator, and dismiss target.
  - `OverlayPillView.kt` & `OverlayService.kt` — Dynamic-Island-inspired morphing pill supporting idle capsule, live recording bar (with live streaming transcript preview in Gboard/Live mode!), processing state, compact inserted toast, and expanded result card.
  - `PlaceholderDetector.kt` & `WispAccessibilityService.kt` — Added German messenger placeholders (`Nachricht`, `Nachricht schreiben`, `Antworten`, `Kommentar hinzufügen`, `Nachricht an `, `Nachricht #`).
- `ui/`
  - `theme/OpenWispTheme.kt` — 6 curated minimalist themes via `CompositionLocalProvider(LocalWispPalette provides palette)`:
    1. **Obsidian** (Matte dark monochrome + crisp ivory accent)
    2. **Paper** (Warm minimalist light `#FAF9F6` + ink charcoal accent)
    3. **Cobalt** (Deep graphite + clean cobalt blue accent)
    4. **Sage** (Soft neutral slate + calm botanical sage/emerald accent)
    5. **Amber** (Matte warm charcoal + Dieter Rams / Teenage Engineering signal-amber accent)
    6. **Dynamic** (Android 12+ Material You wallpaper-derived light/dark adaptive palette)
  - `components/` — Reusable minimalist primitives (zero-clutter surfaces, hairline 1px dividers, spring-animated segmented selectors, subtle theme swatch grid, live equalizer).
  - `screens/` — `HomeScreen` (Dictate & Live Playground), `StyleScreen` (Voiceprint + Writing Styles + Dictionary), `ModelsScreen` (RAM-aware Engine & Model Hub + Cloud BYOK), `HistoryScreen` (Searchable Dictation Feed).

---

## 5. Native Engine Optimizations (`engine-whisper` & `engine-llama`)

1. **Universal ARM64 Compatibility + Flagship Speed (Fixes `SIGILL` on SM7150 & older ARMv8 devices):**
   - Parameterize `-DGGML_CPU_ARM_ARCH` in both `engine-whisper/build.gradle.kts` and `engine-llama/build.gradle.kts` via `-PwispArmArch` (defaulting locally to `armv8.2-a+fp16+dotprod`, which works crash-free on SM7150 and modern mid-range/flagship phones without `GGML_BACKEND_DL` symbol collisions between `whisper.cpp` and `llama.cpp`).
   - GitHub Actions Release workflow compiles three dedicated ARM64 APKs from the exact same codebase: `universal` (`armv8-a`), `dotprod` (`armv8.2-a+fp16+dotprod`), and `flagship-i8mm` (`armv8.2-a+fp16+dotprod+i8mm`), giving every device zero crashes AND flagship Snapdragon 8 Gen 2/3/Elite full `+20–40%` `i8mm` throughput.
   - Keep `-Wl,-z,max-page-size=16384` and `-DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON` for Android 15/16 16 KB page alignment.
2. **LLM Memory & Latency Optimizations (`wisp_llama_jni.cpp`):**
   - Enable `Q8_0` KV cache (`cparams.type_k = GGML_TYPE_Q8_0; cparams.type_v = GGML_TYPE_Q8_0;`) to reduce context memory footprint by ~45% on 6 GB RAM phones.
   - Verify & support **Qwen3.5** (`LLM_ARCH_QWEN35`) hybrid recurrent/attention memory clearing safely alongside pure Transformer KV-cache prefix reuse (`Qwen3` / `Qwen2.5`).
   - Add a `nativeGetModelArch()` or inspect model metadata so `WispPipeline` knows whether to apply `<think>\n\n</think>\n` no-think prefill (for Qwen3/Qwen3.5 thinking models) cleanly.
   - Auto-cap `n_ctx` to `1536` on `COMPACT_6GB` devices (`2048` on `8 GB+`) to keep free RAM headroom healthy during background overlay usage.
3. **Sherpa-ONNX Thread & Model Optimization:**
   - Dynamically set ONNX thread count to `min(4, max(2, bigCoreCount))` to prevent thermal throttling and thread-contention slowdowns on 2-big+6-little SoCs like SM7150 (Snapdragon 732G has 2 big Kryo 470 Gold + 6 little Kryo 470 Silver cores — note `detect_performance_cores()` in C++ will detect those exact 2 big cores!).
   - **Important SM7150 catch:** On a 2-big-core SoC (2× A76 + 6× A55), pinning all 4 threads exclusively to the 2 big cores would cap threads at 2, whereas allowing 4 threads across all cores (or 2 big + 2 little) may benchmark differently — we will **benchmark both on the connected SM7150 device** and pick the fastest, stutter-free threading rule!

---

## 6. Curated HuggingFace & Sherpa-ONNX Model Catalog

### Speech-to-Text (STT)
| ID | Model | Engine | Size | Languages | Target Tier |
|---|---|---|---|---|---|
| `canary-180m-flash-int8` | **NVIDIA Canary 180M Flash (INT8)** | Sherpa Canary | ~198 MB | **EN, DE**, ES, FR (+ auto punctuation) | **Default / 6 GB RAM** |
| `parakeet-tdt-0.6b-v3-int8` | **NVIDIA Parakeet TDT 0.6B v3 (INT8)** | Sherpa TDT | ~670 MB | **25 EU langs (EN, DE, RU, PL, …)** (+ auto punctuation) | **Recommended / 8+ GB** |
| `whisper-small-q8_0` | **Whisper Small (Q8_0)** | whisper.cpp | ~264 MB | 99 languages + dictionary prompt | Compact multilingual |
| `whisper-large-v3-turbo-q5_0` | **Whisper Large-v3-Turbo (Q5_0)** | whisper.cpp | ~574 MB | 99 languages + dictionary prompt | High-accuracy multilingual |
| `gigaam-v3-ru-int8` | **GigaAM v3 (Russian, INT8)** | Sherpa CTC | ~225 MB | Russian (optional pack) | Russian specialist |

### Local Text Polisher (LLM — GGUF)
| ID | Model | Size | Target Tier | Notes |
|---|---|---|---|---|
| `qwen3.5-0.8b-q4_k_m` | **Qwen 3.5 0.8B (Q4_K_M)** | ~508 MB | **Default / 6 GB RAM** | Ultra-fast EN/DE/multilingual cleanup (`unsloth/Qwen3.5-0.8B-GGUF`) |
| `qwen3.5-2b-q4_k_m` | **Qwen 3.5 2B (Q4_K_M)** | ~1.22 GB | **Recommended / 8+ GB** | Strong German & English nuance (`unsloth/Qwen3.5-2B-GGUF`) |
| `qwen2.5-1.5b-instruct-q4_k_m` | **Qwen 2.5 1.5B (Q4_K_M)** | ~1.12 GB | Balanced / Fast KV Cache | Pure Transformer with instant KV-prefix reuse |
| `qwen3-4b-q4_k_m` | **Qwen 3 4B (Q4_K_M)** | ~2.50 GB | Flagship / 12+ GB | Highest editorial quality (`Qwen/Qwen3-4B-GGUF`) |

### Neural Audio Shield (U-Bahn & Crowds)
| ID | Model | Size | Delivery | Role |
|---|---|---|---|---|
| `ten-vad-int8` | **TEN-VAD (INT8)** | 130 KB | **Bundled in APK assets** | Neural speech endpointing & pure-noise rejection |
| `gtcrn-simple` | **GTCRN Simple** | 536 KB | **Bundled in APK assets** | Zero-download baseline neural denoiser |
| `dpdfnet-2` | **DPDFNet-2 (16 kHz)** | 10.2 MB | 1-tap download | **U-Bahn / Subway Shield** (heavy rumble & screech) |
| `dpdfnet-4` | **DPDFNet-4 (16 kHz)** | 11.7 MB | 1-tap download | Maximum non-stationary noise suppression |
| `voxlock-int8` | **VoxLock (INT8)** | 72.5 MB | 1-tap download (`.tar.bz2` auto-extracted) | **Crowd Voice Lock** (target-speaker isolation via 3–5 s voiceprint) |

---

## 7. Verification & Device Testing Plan

All work will be verified end-to-end before completion:
1. **Unit tests (`./gradlew :app:testDebugUnitTest`):** Audio DSP + limiter tests, multilingual EN/DE/RU `RuleBasedCleaner` & `PromptBuilder` tests (including German `Du`/`Sie` register), German/English/Russian `PlaceholderDetector` tests, `StyleAnalyzer` tests, `DeviceCapabilities` tier tests, and `ModelCatalog` integrity checks.
2. **Real-device testing on rooted Redmi Note 10 Pro (`dfd82209`):**
   - Build & install APK (`./gradlew :app:assembleDebug` / `assembleRelease` + `adb install -r`).
   - Grant runtime permissions & Accessibility/Overlay permissions cleanly via rooted `adb` for automated verification.
   - Inspect live UI screenshots across all 4 tabs, multiple color themes (Obsidian, Paper, Amber, Cobalt), German locale (`de`), and floating overlay states via `adb exec-out screencap`.
   - Push & run real on-device benchmarks:
     - `GTCRN` vs `DPDFNet-2` vs `VoxLock` latency & synthetic U-Bahn-noise SNR recovery test.
     - `Canary 180M Flash` vs `Parakeet TDT v3` STT transcription accuracy & latency (EN + DE).
     - `Qwen3.5-0.8B` vs `Qwen2.5-1.5B` LLM polish speed (tok/s, prefill ms, RAM RSS via `dumpsys meminfo`) and German/English output quality.
   - Verify `LIVE_SYSTEM` (Gboard-like) mode and `CLOUD_BYOK` config validation cleanly.
   - Record all real measured benchmark numbers into `README.md`.

---

## 8. Decisions Made as Defaults (For User Confirmation)

- **License:** `Apache-2.0` (matches `sherpa-onnx` and adds patent protection).
- **Application ID:** `dev.openwisp.app` (clean open-source ID, keeps existing JNI package names internally so C++ bindings remain untouched).
- **Default Dictation Mode & Privacy:** `LOCAL_OFFLINE` with strict zero-network enforcement (fresh installs prompt to download a local STT model or switch to `LIVE_SYSTEM` rather than silently sending audio to Google).
- **Live System (Gboard-like) UX:** Streams live partial text inside OpenWisp's floating pill (safer than mutating third-party `EditText` cursors mid-speech), stitches across short pauses until confirmed, and inserts immediately with rule-based cleanup (with an optional toggle to polish via local LLM).
- **Cloud BYOK:** Decoupled STT + LLM provider selectors (so LAN Ollama / LM Studio work cleanly paired with local or Groq Whisper STT) + automatic U-Bahn offline fallback when network drops.
- **Canary 180M Flash Language UX:** Same-language dictation (`srcLang = tgtLang`, `usePnc = true`) with a 1-tap `EN | DE` switcher on Home and the recording bar; `Auto` resolves to device locale for Canary and natively auto-detects on Parakeet TDT v3 / Whisper.
- **Binary & Build Hygiene:** `sherpa-onnx-2.0.3.aar` (52.4 MB) and bundled `gtcrn_simple.onnx` + `ten-vad.int8.onnx` (~666 KB) are excluded from git and downloaded with SHA-256 verification via `scripts/setup-deps.sh` + CI; GitHub Releases build 3 tuned ARM64 APKs (`universal`, `dotprod`, `flagship-i8mm`).
- **Default Theme:** `Obsidian` (with 5 more minimalist themes — `Paper`, `Cobalt`, `Sage`, `Amber`, `Dynamic Material You` — switchable live from the top bar).
- **What is left to the builder:** Exact Compose spacing/animation curves, internal helper class decomposition, BZip2 tar extraction library (`org.apache.commons:commons-compress`), and GitHub Actions caching details.
