# OpenWisp

Offline-first voice dictation for Android that works over any app — even underground on the U-Bahn with no signal and train noise in the background.

[![License](https://img.shields.io/badge/License-Apache_2.0-blue.svg)](LICENSE)
[![Android](https://img.shields.io/badge/Android-9%2B_(API_28)-3DDC84.svg)](app/build.gradle.kts)
[![CI](https://github.com/MrNeBwa/OpenWIsp/actions/workflows/android-ci.yml/badge.svg)](https://github.com/MrNeBwa/OpenWIsp/actions/workflows/android-ci.yml)
[![ABI](https://img.shields.io/badge/ABI-arm64--v8a-informational.svg)](#building-from-source)

Most voice dictation apps break the moment you walk into a subway station, speak in a noisy café, or switch between English and German mid-sentence. Others require a paid subscription and upload every word you say to a remote server.

OpenWisp sits as a small floating pill above WhatsApp, Telegram, Slack, email, or notes. Tap it, talk naturally — fillers, restarts, and self-corrections included — and it strips the background noise locally, transcribes on-device, cleans up your phrasing to match how you actually write, and drops the finished text straight into the active field.

---

## Screenshots

<table>
  <tr>
    <td align="center"><img src="docs/screenshots/home-obsidian.png" width="195" alt="Obsidian dark theme" /><br /><sub><b>Obsidian</b> · Local + Subway Shield</sub></td>
    <td align="center"><img src="docs/screenshots/home-paper.png" width="195" alt="Paper light theme" /><br /><sub><b>Paper</b> · Minimalist Light</sub></td>
    <td align="center"><img src="docs/screenshots/theme-picker.png" width="195" alt="Theme picker" /><br /><sub><b>6 Color Themes</b> · Synced to Pill</sub></td>
    <td align="center"><img src="docs/screenshots/models-advisor.png" width="195" alt="Hardware advisor and models" /><br /><sub><b>Hardware Advisor</b> · HuggingFace Models</sub></td>
    <td align="center"><img src="docs/screenshots/home-german.png" width="195" alt="German localization" /><br /><sub><b>Deutsch</b> · EN / DE Native UI</sub></td>
  </tr>
</table>

---

## Three Dictation Modes

Switch modes in one tap on the home screen depending on where you are:

| Mode | How it works | Network usage | Best for |
| :--- | :--- | :--- | :--- |
| **Local** *(default)* | On-device neural denoiser + local STT (`sherpa-onnx` / `whisper.cpp`) + local LLM (`llama.cpp`) | **Zero.** Hard-blocked from touching the network | Everyday privacy, U-Bahn/flights, offline work |
| **Live** *(Gboard-style)* | Real-time streaming captions via Android `SpeechRecognizer` with multi-pause stitching + optional local LLM cleanup | Uses your device's system speech provider | Instant streaming text when you want zero wait |
| **Cloud (BYOK)** | OpenAI-compatible STT & LLM endpoints — Groq, OpenAI, or your own **Ollama / LM Studio** on LAN | Only to the URL you configure | Fast cloud models or home-server GPUs, with **automatic Local fallback** when offline |

Cloud STT and Cloud LLM are decoupled: you can mix local STT with a remote LLM, or Groq Whisper with local Qwen cleanup.

---

## Clear Voice in Crowds & Underground (3-Tier Neural Audio Shield)

Raw microphone recordings in trains and busy streets cause small speech models to hallucinate or miss words. Before audio ever reaches STT, OpenWisp runs a 4-stage pipeline on-device:

1. **80 Hz Butterworth High-Pass Filter** — removes sub-bass subway rumble, wind buffeting, and handling thumps.
2. **Neural Speech Enhancement** (selectable per environment):
   - **Balanced — `GTCRN` (535 KB, bundled)** — ships inside the APK, always ready offline, runs 2×–6× faster than real time.
   - **Subway — `DPDFNet-2` / `DPDFNet-4` (10–11 MB, optional download)** — dual-path neural speech enhancement for heavy transit roar and rail screech.
   - **Crowd Lock — `VoxLock INT8` (69 MB, optional download)** — target-speaker isolation. Record a 3–5 second voiceprint once in a quiet spot, and OpenWisp locks onto your voice while suppressing nearby conversations (automatically falls back to GTCRN until enrolled).
3. **Neural VAD Trimming (`TEN-VAD`, 130 KB, bundled)** — strips dead silence and pure rumble so empty recordings produce zero hallucinated text.
4. **Adaptive Gain + Soft Limiter** — normalizes quiet speech without amplifying background hiss, with an in-app **Raw vs. Clean A/B playback** check so you can hear the difference yourself.

---

## Curated Models & Hardware Advisor

OpenWisp inspects your phone's RAM, big/little CPU topology, and ARM64 SIMD extensions (`fp16`, `dotprod`, `i8mm`) at startup and recommends a model pair that actually fits without crashing or stalling.

### Speech Recognition (STT)

| Model | Engine | Size | Languages | Recommended RAM |
| :--- | :--- | :--- | :--- | :--- |
| **NVIDIA Canary 180M Flash (INT8)** *(default)* | `sherpa-onnx` | 198 MB | EN, DE, ES, FR (auto punctuation) | 6 GB+ |
| **NVIDIA Parakeet TDT 0.6B v3 (INT8)** | `sherpa-onnx` | 640 MB | 25 European languages (EN, DE, RU, PL, …) | 8 GB+ |
| **Whisper Small (Q8_0)** | `whisper.cpp` | 252 MB | 99 languages + custom dictionary prompt | 6 GB+ |
| **Whisper Large-v3-Turbo (Q5_0)** | `whisper.cpp` | 547 MB | 99 languages + custom dictionary prompt | 8 GB+ |
| **GigaAM v3 (INT8)** | `sherpa-onnx` | 214 MB | Russian specialist | 6 GB+ |

### Text Cleanup & Style Editor (LLM)

| Model | Quantization | Size | Recommended RAM | Notes |
| :--- | :--- | :--- | :--- | :--- |
| **Qwen 3.5 0.8B** *(default)* | `Q4_K_M` | 508 MB | 6 GB+ | Fast EN/DE cleanup, low memory footprint |
| **Qwen 3.5 2B** | `Q4_K_M` | 1.19 GB | 8 GB+ | Stronger German & English register nuance |
| **Qwen 2.5 1.5B Instruct** | `Q4_K_M` | 1.04 GB | 8 GB+ | Pure Transformer with fast KV-cache reuse |
| **Qwen 3 4B** | `Q4_K_M` | 2.33 GB | 12 GB+ | Highest editorial quality on flagships |

You can also import any local `.gguf` LLM or `.bin` Whisper model directly from phone storage, or disable the LLM altogether for instant rule-based filler removal (`um`, `uh`, `ähm`, `halt`, `эм`, repeated words).

---

## Real On-Device Benchmarks

No synthetic desktop numbers — everything below was measured directly via [`OnDeviceHardwareBenchmarkTest`](app/src/androidTest/kotlin/com/wispflow/app/OnDeviceHardwareBenchmarkTest.kt) on a **5-year-old mid-range phone** without flagship `i8mm` instructions:

> **Test device:** Xiaomi Redmi Note 10 Pro (`M2101K6G` / Snapdragon 732G, 8 cores = 2 big + 6 little, `fp16` + `dotprod`, no `i8mm`, 5.4 GB RAM, Android 16)
> **Build:** `armv8.2-a+fp16+dotprod`, `Q8_0` quantized KV cache, `ctx = 1536`, 4 CPU threads

| Stage | Input | Measured Result | Notes |
| :--- | :--- | :--- | :--- |
| **GTCRN + TEN-VAD** *(bundled)* | 9.77 s noisy speech | **1.55–4.36 s** (`RTF 0.16–0.45`) | **+27.8 dB** est. SNR gain · VAD `207–240 ms` |
| **Pure subway rumble** *(48 + 110 Hz)* | 3.0 s non-speech | **Rejected (`speech=false`)** | Zero hallucinated transcript (`outRms = 0.0`) |
| **DPDFNet-2** *(Subway Shield)* | 9.77 s noisy speech | **10.09 s** (`RTF 1.03`) | **+27.6 dB** est. SNR gain (~3.1 s for a 3 s note) |
| **Canary 180M Flash (INT8)** | 9.77 s speech | **4.93 s** (`RTF 0.50`, load `3.0 s`) | 2× faster than real time · `EN → DE` switch in ~4 ms |
| **Qwen 3.5 0.8B (`Q4_K_M`)** | Warm KV prefix (`380/425` cached) | **3.15–4.91 s** (`8.8–9.3 tok/s`) | Load `2.78 s` · background KV warmup `8.8 s` once |
| **Peak combined RAM (PSS)** | Canary + Qwen 0.8B + DPDFNet-2 + VAD | **1,637 MB** | Fits comfortably on 6 GB RAM phones |

On newer phones with ARMv8.6 `i8mm` (Snapdragon 8 Gen 2/3/Elite, Dimensity 9200/9300/9400, Tensor G3/G4), the `flagship-i8mm` build variant cuts LLM prefill and decode times significantly further.

---

## Personal Style, Themes & Languages

- **Style Learning:** Paste 3–10 of your real messages and OpenWisp extracts your habits locally (lowercase starts, trailing periods, sentence length, casual tone, emoji usage) and passes them to the editor.
- **Built-in Modes:** `Mine`, `Chat`, `Work`, `Brief`, `Clean` — plus custom profiles and a personal dictionary for names and technical jargon.
- **German `du` / `Sie` / `Auto` Control:** Dedicated formality switch so German dictations come out polite for work emails (`Sie`) or relaxed for friends (`du`).
- **6 Minimalist Themes:** `Obsidian` (dark ink), `Paper` (warm light), `Cobalt`, `Sage`, `Amber`, and `Dynamic` (Android 12+ Material You wallpaper). Switching themes updates both the app and the floating dictation pill immediately.
- **UI Languages:** Full **English** and **German** (`Deutsch`) with in-app switching. **Russian**, **Polish**, **French**, and **Spanish** UI translations are next — PRs for `values-<lang>/strings.xml` are very welcome.

---

## Architecture

```text
OpenWisp
├── app/                 Jetpack Compose UI, 6-theme system, OverlayService (Dynamic Island pill),
│                        AccessibilityService auto-insert, 3-tier Audio Shield, DictationRouter,
│                        SherpaSttEngine, LiveSystemSpeechEngine, OpenAiCompatibleClient
├── engine-llama/        JNI bridge + CMake build for llama.cpp (Q8_0 KV cache, prefix caching,
│                        big-core aware threadpools, parameterized ARM64 SIMD flags)
├── engine-whisper/      JNI bridge + CMake build for whisper.cpp (GGML quantized Whisper models)
├── third_party/
│   ├── llama.cpp/       Pinned git submodule
│   └── whisper.cpp/     Pinned git submodule
└── scripts/
    └── setup-deps.sh    SHA-256 verified downloader for sherpa-onnx AAR + bundled GTCRN & TEN-VAD
```

---

## Building from Source

### Prerequisites
- **JDK 17**
- **Android SDK** (API 35) + **Android NDK** (`27.x` or `28.x`) + **CMake 3.22+**

### 1. Clone with submodules and fetch pinned audio dependencies

```bash
git clone --recursive https://github.com/MrNeBwa/OpenWIsp.git
cd OpenWIsp
./scripts/setup-deps.sh
```

`setup-deps.sh` downloads `sherpa-onnx-2.0.3.aar`, `gtcrn_simple.onnx` (535 KB), and `ten-vad.onnx` (130 KB) and verifies every SHA-256 checksum before placing them in `app/libs/` and `app/src/main/assets/audio/`.

### 2. Run tests and build an APK

```bash
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

For a release build, create a local `keystore.properties` (gitignored) with `storeFile`, `storePassword`, `keyAlias`, and `keyPassword`, then run:

```bash
./gradlew :app:assembleRelease
```

### ARM64 Build Variants

Control native CPU instructions via `-PwispArmArch` (defaults to `armv8.2-a+fp16+dotprod`, safe on almost all post-2019 ARM64 Android phones):

```bash
# Universal ARMv8.0 fallback (older 64-bit devices)
./gradlew :app:assembleRelease -PwispArmArch=armv8-a

# Default: FP16 + DotProd (Snapdragon 732G/778G/855/865/888+, Exynos, MediaTek)
./gradlew :app:assembleRelease -PwispArmArch=armv8.2-a+fp16+dotprod

# Flagship i8mm (Snapdragon 8 Gen 2/3/Elite, Tensor G3/G4, Dimensity 9200+)
./gradlew :app:assembleRelease -PwispArmArch=armv8.2-a+fp16+dotprod+i8mm
```

### Running the On-Device Hardware Benchmark

Connect an Android device with USB debugging enabled and run:

```bash
./gradlew :app:connectedDebugAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.class=com.wispflow.app.OnDeviceHardwareBenchmarkTest
```

---

## Permissions & Privacy

- **Microphone (`RECORD_AUDIO`)** — only active while you are actively recording or enrolling a voiceprint.
- **Display over other apps (`SYSTEM_ALERT_WINDOW`)** — renders the floating dictation pill above other apps.
- **Accessibility Service (`WispAccessibilityService`, optional)** — inserts finished text straight into the focused input field. Never reads screens in the background or transmits input; if disabled, OpenWisp copies to your clipboard instead.
- **Network (`INTERNET`)** — used for downloading models you choose from HuggingFace / GitHub Releases, or when you explicitly switch to `Cloud (BYOK)` or `Live` mode. In `Local` mode, zero network calls are made during dictation.

---

## Contributing

Bug reports, device benchmark measurements, HuggingFace model suggestions, and UI translations (especially Russian, Polish, French, and Spanish) are all welcome. See [CONTRIBUTING.md](CONTRIBUTING.md) to get started.

## License

OpenWisp is licensed under the [Apache License 2.0](LICENSE).

Built on top of [llama.cpp](https://github.com/ggml-org/llama.cpp), [whisper.cpp](https://github.com/ggml-org/whisper.cpp), and [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx).
