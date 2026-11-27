# OpenWisp GitHub Star & Distribution Playbook

A practical, low-fluff strategy to turn OpenWisp into a widely starred Android open-source project without paid ads or hype spam.

---

## 1. Core Positioning (Why People Star Immediately)

Technical users star repos that solve a real pain point **and prove it in under 15 seconds**.

- **One-line pitch:** *Open-source, offline-first Wispr Flow for Android — with on-device neural noise cancellation that actually works on the U-Bahn.*
- **Differentiators no other Android FOSS dictation app bundles together:**
  1. **Zero-signal, high-noise reliability:** Bundled `GTCRN` + `TEN-VAD` out of the box, optional `DPDFNet-2/4` for subway roar, and `VoxLock` voiceprint isolation for crowded rooms.
  2. **Runs on normal phones, not just 16 GB flagships:** Proven benchmarks on a 5-year-old Snapdragon 732G (6 GB RAM, no `i8mm`), 1.6 GB combined PSS, automatic hardware advisor.
  3. **Your choice of engine:** Strict zero-network `Local` mode, instant Gboard-style `Live` streaming, or `Cloud (BYOK)` with local LAN Ollama / LM Studio and automatic underground fallback.
  4. **Native EN / DE polish** (including German `du` / `Sie` control) and 6 minimalist themes synced to the floating Dynamic-Island pill.

---

## 2. The #1 Highest-ROI Asset: The 30-Second U-Bahn A/B Clip

Videos beat text walls by 5–10× on `r/LocalLLaMA`, `r/Android`, `r/de_EDV`, X/Twitter, and Mastodon. Record **one honest 30-second vertical/square screen recording + audio clip** on an actual train or busy street (or playing real Berlin U-Bahn ambience through a speaker while holding the phone):

| Time | What the viewer sees & hears | On-screen caption |
| :--- | :--- | :--- |
| `0:00–0:05` | Airplane mode icon visible. Tap OpenWisp floating pill over WhatsApp/Telegram. | *"Airplane mode. Real U-Bahn background noise."* |
| `0:05–0:13` | Speak a messy EN or DE message with fillers and a self-correction (*"Ähm, ich bin gerade in der U8, warte nein, in zehn Minuten am Alexanderplatz, kannst du schon mal bestellen?"*). | *"Speaking naturally over train roar"* |
| `0:13–0:20` | OpenWisp A/B audio preview toggle: play 3 s **Raw mic** (loud roar) → tap **Clean** (isolated crisp voice via DPDFNet-2 / VoxLock). | *"Raw mic vs. on-device neural Noise Shield (+27 dB SNR)"* |
| `0:20–0:26` | Canary 180M Flash transcribes → Qwen 3.5 0.8B cleans fillers & self-correction → auto-inserts clean text into chat. | *"Canary 180M + Qwen 3.5 0.8B · 100% offline on a 6 GB Snapdragon 732G"* |
| `0:26–0:30` | Quick 2-second flash of Obsidian → Paper Light theme switch + GitHub URL. | *"Apache-2.0 · github.com/MrNeBwa/OpenWisp"* |

Embed a short GIF/MP4 link right under the first paragraph of `README.md` once recorded.

---

## 3. Zero-Friction Install Funnel (Convert Visitors into Users & Stars)

Many Android developers and privacy users will not clone and compile a C++ NDK project just to try an app. Make trying OpenWisp take 30 seconds:

1. **GitHub Releases (`v3.0.0`) with 3 Signed ARM64 APKs + `SHA256SUMS.txt`:**
   - `openwisp-arm64-dotprod.apk` *(Recommended — 95% of 2019+ phones)*
   - `openwisp-arm64-flagship-i8mm.apk` *(Snapdragon 8 Gen 2/3/Elite, Tensor G3/G4, Dimensity 9200+)*
   - `openwisp-arm64-universal.apk` *(Older ARMv8.0 64-bit devices)*
   - Generate and attach `SHA256SUMS.txt` (`sha256sum openwisp-arm64-*.apk > SHA256SUMS.txt`) alongside the CI-built APKs, plus a 3-line *"Which APK should I download?"* table directly in the Release notes.
2. **Obtainium (Day 1 — zero approval delay):**
   - Publish a ready-to-import Obtainium JSON link in `README.md` / Release notes so privacy-focused Android users get automatic updates straight from GitHub Releases.
3. **IzzyOnDroid (Week 1 — fast track to FOSS Android discovery):**
   - Submit a listing request to IzzyOnDroid referencing the GitHub Releases APK and `fastlane/metadata/android/en-US` + `de-DE` store text + screenshots. IzzyOnDroid routinely drives hundreds of early installs and GitHub stars.
4. **F-Droid Main Repo (Month 1 — permanent organic star engine):**
   - Already well-positioned: Apache-2.0 license, pinned git submodules (`llama.cpp`, `whisper.cpp`), reproducible SHA-256 `setup-deps.sh`, zero proprietary Play Services or analytics SDKs.
   - Note for F-Droid: F-Droid requires building `sherpa-onnx` from source (no prebuilt `.aar` download during build), so create a dedicated `fdroid` recipe branch/metadata later once `v3.0` stabilizes.

---

## 4. Phased Launch Calendar (High-Signal Communities)

Do **not** dump links everywhere on the same day. Space posts across 10–14 days so you can incorporate feedback from each audience before the next wave.

| Day | Channel | Angle / Hook | Why it resonates there |
| :--- | :--- | :--- | :--- |
| **Day 1** | **GitHub Release `v3.0.0`** | Clean release notes + 3 APKs + real Redmi Note 10 Pro benchmarks | Required before any public post so readers can install immediately |
| **Day 2** | **`r/LocalLLaMA`** | *"I built an offline Android voice dictation overlay (Canary 180M + Qwen 3.5 0.8B + on-device neural denoiser) that runs in 1.6 GB RAM on a 5-year-old Snapdragon 732G"* | Loves honest mobile `llama.cpp` benchmarks, `Q8_0` KV cache details, and non-flagship results; attach the 30 s clip |
| **Day 4** | **`r/de_EDV`** *(in German)* | *"OpenWisp: Lokale, offline-fähige Spracheingabe für Android (inkl. U-Bahn-Rauschfilter & du/Sie-Umschaltung)"* | German tech community strongly values privacy/DSGVO, offline transit usability, and native `du`/`Sie` handling |
| **Day 6** | **`r/selfhosted`** | Highlight `Cloud (BYOK)` pointing at local **Ollama / LM Studio** on home LAN + automatic offline fallback when you leave Wi-Fi | Huge self-hosted user base looking for a clean mobile voice front-end for their home GPU |
| **Day 8** | **`Show HN` (Hacker News)** | *"Show HN: OpenWisp – Offline Android voice dictation with neural noise cancellation"* (link directly to GitHub repo; post a concise, humble first comment explaining the SM7150 `i8mm` SIGILL fix, `-O3` debug catch, `GTCRN`/`DPDFNet`/`VoxLock` stack, and exact measured numbers) | HN rewards technical candor, real engineering tradeoffs, and clean Apache-2.0 repos |
| **Day 11** | **`r/Android` & `r/fossdroid`** | Emphasize floating pill UX, 6 minimalist themes (Obsidian/Paper/Material You), Gboard-style Live option, and zero telemetry | High consumer/FOSS Android reach; screenshots + Obtainium link convert well |
| **Day 14** | **HuggingFace / `sherpa-onnx` Community** | Share a brief showcase in `k2-fsa/sherpa-onnx` Discussions (showing real Android integration of `Canary 180M Flash` + `GTCRN` + `DPDFNet-2` + `VoxLock` + `TEN-VAD`) and post a HuggingFace Community thread tagging the quantized models | Pulls in ML engineers & mobile AI developers who frequently star reference implementations |

---

## 5. GitHub Repository Hygiene & Conversion Tweaks

Before the first public post, configure these in the GitHub repo settings (`MrNeBwa/OpenWisp`):

- **Description:** `Offline-first Android voice dictation overlay with 3-tier neural noise cancellation (GTCRN/DPDFNet/VoxLock), Canary/Parakeet/Whisper STT, and local Qwen LLM cleanup.`
- **Topics (add 10–12 targeted tags):**
  `android`, `voice-dictation`, `speech-to-text`, `offline-ai`, `llama-cpp`, `whisper-cpp`, `sherpa-onnx`, `noise-cancellation`, `local-llm`, `jetpack-compose`, `privacy`, `open-source`
- **Social Preview Image (1280×640):** Composite the Obsidian + Paper Light + Models Advisor phone mockups on a matte `#09090B` background with the bold title *"OpenWisp — Offline Android Voice Dictation for Loud Places"*. This image shows up on every X, Reddit, Telegram, and LinkedIn preview card.
- **Enable GitHub Discussions** with two pinned threads:
  1. **Community Device Benchmarks** — ask users to paste their `OnDeviceHardwareBenchmarkTest` output (`SoC`, `RAM`, `RTF`, `tok/s`, `PSS`) and add verified devices to a wiki/table.
  2. **Translation Hub (`RU`, `PL`, `FR`, `ES`, …)** — coordinate language PRs.

---

## 6. Contributor Flywheel (Turn Users into Contributors)

Open 5 clean, welcoming `good first issue` tickets on Day 1:

1. `[i18n] Add Russian (ru) UI translation` (`values-ru/strings.xml` + `LocaleHelper` entry)
2. `[i18n] Add Polish (pl) UI translation` (`values-pl/strings.xml` + `LocaleHelper` entry)
3. `[i18n] Add French (fr) & Spanish (es) UI translations` (matches Canary 180M's 4 native languages!)
4. `[Benchmarks] Collect real-device RTF & tok/s numbers on Pixel / Samsung / OnePlus`
5. `[Feature] Add Fastlane metadata (`fastlane/metadata/android/`) for IzzyOnDroid & F-Droid`

Translations are the single easiest first PR for non-C++ contributors — every translator naturally shares the project in their local language communities (Russian Telegram channels, Polish Wykop/dev groups, French/Spanish Android forums), compounding star growth organically.
