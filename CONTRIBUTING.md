# Contributing to OpenWisp

Thanks for taking an interest in OpenWisp. Whether you want to add a translation, benchmark your phone's SoC, tune a HuggingFace model preset, or fix an edge case in the audio or Compose layer, pull requests are welcome.

## Quick Setup

1. Clone with submodules:
   ```bash
   git clone --recursive https://github.com/MrNeBwa/OpenWisp.git
   cd OpenWisp
   ```
2. Download the pinned `sherpa-onnx` AAR and bundled `GTCRN` + `TEN-VAD` ONNX models (verified by SHA-256):
   ```bash
   ./scripts/setup-deps.sh
   ```
3. Verify the local unit test suite and debug build pass (JDK 17 required):
   ```bash
   ./gradlew :app:verifyBundledDeps :app:testDebugUnitTest :app:assembleDebug
   ```

## Easiest Ways to Help Right Now

### 1. Add a UI Translation (`ru`, `pl`, `fr`, `es`, …)
OpenWisp currently ships with full English (`app/src/main/res/values/strings.xml`) and German (`app/src/main/res/values-de/strings.xml`) UI localization.

To add a new language (e.g., Russian `ru` or Polish `pl`):
1. Copy `app/src/main/res/values/strings.xml` to `app/src/main/res/values-ru/strings.xml` (or `values-pl`, `values-fr`, `values-es`).
2. Translate all string values while preserving format specifiers (`%1$s`, `%1$d`, etc.) and keeping short labels concise so segmented controls fit without wrapping or ellipsis.
3. Register the locale code in `LocaleHelper.kt` (`normalizeLocaleCode` and `readSystemPerAppLocale`) and add it to the App Language selector in `ModelsScreen.kt`.
4. Run `./gradlew :app:testDebugUnitTest` and verify every key from `values/strings.xml` exists in your new file.

### 2. Submit Device Benchmarks
Run the instrumentation benchmark on your Android phone and open a PR or Discussion post with your SoC, RAM, build variant (`universal` / `dotprod` / `flagship-i8mm`), and `WispBench` logcat output:

```bash
./gradlew :app:connectedDebugAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.class=com.wispflow.app.OnDeviceHardwareBenchmarkTest
adb logcat -d -s WispBench:I WispLlama:I
```

### 3. Curate New HuggingFace Models
When proposing a new STT, LLM, or denoiser model in `ModelCatalog.kt`:
- Verify the direct download URL and exact byte length (`expectedBytes`).
- Test on a real ARM64 Android device (avoid models that exceed the target `DeviceRamTier`).
- Include measured load time, peak PSS memory, and real-time factor (RTF) or tokens/sec in your PR description.

## Pull Request Checklist

- Branch from `main` using a descriptive name (`feat/...`, `fix/...`, `i18n/...`, `docs/...`).
- Keep changes scoped; avoid committing large binaries, APKs, `.onnx` files, or keystores.
- Add or update JVM unit tests in `app/src/test/` for any logic changes (regexes, prompts, audio DSP, routing, downloader).
- Remember Android ART ICU differs slightly from desktop JVM regexes — never use inline `(?U)` flags (`UNICODE_CHARACTER_CLASS`), which throw `PatternSyntaxException` on Android.
- Ensure `./gradlew :app:testDebugUnitTest :app:assembleDebug` passes cleanly with zero new warnings.

## License

By contributing, you agree that your contributions will be licensed under the [Apache License 2.0](LICENSE).
