---
name: Bug Report
about: Report a crash, audio issue, transcription error, or UI bug in OpenWisp
title: "[Bug]: "
labels: bug
---

### Summary
Briefly describe what happened and what you expected to happen.

### Environment
- **OpenWisp version / APK variant:** (e.g. `3.0.0 dotprod`, `universal`, `flagship-i8mm`, or self-built commit SHA)
- **Device & SoC:** (e.g. Redmi Note 10 Pro / Snapdragon 732G, Pixel 8 / Tensor G3)
- **RAM & Android version:** (e.g. 6 GB / Android 15)
- **Dictation Mode:** `Local` / `Live` / `Cloud (BYOK)`
- **Noise Shield Mode:** `Off` / `Balanced (GTCRN)` / `Subway (DPDFNet)` / `Crowd Lock (VoxLock)`
- **Active Models:** (STT model ID + LLM model ID, or Custom GGUF/BIN)
- **App Language / Dictation Language:** (e.g. `EN` / `DE`)

### Steps to Reproduce
1.
2.
3.

### Logs / Screenshots
If the app crashed or failed to load a model, attach `adb logcat -d -s AndroidRuntime:E WispPipeline:E WispLlama:I SherpaSttEngine:I` (redact any personal transcripts or API keys).
