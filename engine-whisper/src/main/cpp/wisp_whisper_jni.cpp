#include <jni.h>
#include <android/log.h>
#include <sched.h>
#include <unistd.h>
#include <algorithm>
#include <atomic>
#include <chrono>
#include <climits>
#include <cmath>
#include <cstring>
#include <fstream>
#include <mutex>
#include <string>
#include <vector>

#include "whisper.h"
#include "ggml-backend.h"

#define LOG_TAG "WispWhisper"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {
std::mutex g_mutex;
whisper_context* g_ctx = nullptr;
std::string g_loaded_path;
bool g_loaded_gpu = false;
std::string g_backend_name = "CPU ARM64";
std::atomic<bool> g_abort{false};
std::atomic<int64_t> g_last_elapsed_ms{0};

bool abort_callback(void* /*user_data*/) {
    return g_abort.load(std::memory_order_relaxed);
}

jbyteArray string_to_utf8_bytes(JNIEnv* env, const std::string& s) {
    jsize len = static_cast<jsize>(s.size());
    jbyteArray arr = env->NewByteArray(len);
    if (arr && len > 0) {
        env->SetByteArrayRegion(arr, 0, len, reinterpret_cast<const jbyte*>(s.data()));
    }
    return arr;
}

std::string detect_gpu_name() {
    const size_t n = ggml_backend_dev_count();
    for (size_t i = 0; i < n; ++i) {
        ggml_backend_dev_t dev = ggml_backend_dev_get(i);
        if (ggml_backend_dev_type(dev) == GGML_BACKEND_DEVICE_TYPE_GPU ||
            ggml_backend_dev_type(dev) == GGML_BACKEND_DEVICE_TYPE_IGPU) {
            const char* desc = ggml_backend_dev_description(dev);
            if (desc && desc[0] != '\0') {
                return std::string("Vulkan GPU (") + desc + ")";
            }
            return "Vulkan GPU";
        }
    }
    return "";
}

// Pin worker thread away from slow Cortex-A520 efficiency cores on big.LITTLE SoCs.
// Returns the number of pinned performance cores (or 0 if unpinned) so n_threads never oversubscribes.
int pin_to_performance_cores() {
    long ncpu = sysconf(_SC_NPROCESSORS_CONF);
    if (ncpu <= 2 || ncpu > 64) return 0;

    std::vector<long> maxFreqs(static_cast<size_t>(ncpu), 0);
    long minFreq = LONG_MAX;
    long maxFreq = 0;
    for (long i = 0; i < ncpu; ++i) {
        std::string p = "/sys/devices/system/cpu/cpu" + std::to_string(i) + "/cpufreq/cpuinfo_max_freq";
        std::ifstream f(p);
        long freq = 0;
        if (f >> freq && freq > 0) {
            maxFreqs[static_cast<size_t>(i)] = freq;
            minFreq = std::min(minFreq, freq);
            maxFreq = std::max(maxFreq, freq);
        }
    }
    if (maxFreq <= minFreq) return 0;

    cpu_set_t cpuset;
    CPU_ZERO(&cpuset);
    int added = 0;
    for (long i = 0; i < ncpu; ++i) {
        if (maxFreqs[static_cast<size_t>(i)] > minFreq) {
            CPU_SET(static_cast<int>(i), &cpuset);
            ++added;
        }
    }
    if (added >= 2) {
        sched_setaffinity(0, sizeof(cpu_set_t), &cpuset);
        return added;
    }
    return 0;
}

int compute_dynamic_audio_ctx(int nSamples, int maxAudioCtx) {
    // Whisper mel rate = 100 frames/s, encoder stride-2 = 50 positions/s.
    // For clips <= 22s, trim unused 30s silence padding with generous 2.5s tail margin.
    const double durationSec = static_cast<double>(nSamples) / 16000.0;
    if (durationSec >= 22.0) {
        return 0; // Full context (1500)
    }
    int needed = static_cast<int>(std::ceil((durationSec + 2.5) * 50.0));
    // Round up to multiple of 64 for optimal GPU/FlashAttention tiling
    needed = ((needed + 63) / 64) * 64;
    needed = std::max(256, std::min(maxAudioCtx, needed));
    if (needed >= maxAudioCtx - 64) {
        return 0;
    }
    return needed;
}

} // namespace

extern "C" {

JNIEXPORT jboolean JNICALL
Java_com_wispflow_whisper_WhisperEngine_nativeLoadModel(
        JNIEnv* env,
        jobject /*thiz*/,
        jstring jModelPath,
        jboolean useGpu) {
    if (!jModelPath) return JNI_FALSE;
    const char* cPath = env->GetStringUTFChars(jModelPath, nullptr);
    if (!cPath) return JNI_FALSE;
    std::string path(cPath);
    env->ReleaseStringUTFChars(jModelPath, cPath);

    const bool wantGpu = (useGpu == JNI_TRUE);

    std::lock_guard<std::mutex> lock(g_mutex);
    if (g_ctx && g_loaded_path == path && g_loaded_gpu == wantGpu) {
        LOGI("Model already loaded (%s): %s", g_backend_name.c_str(), path.c_str());
        return JNI_TRUE;
    }

    if (g_ctx) {
        whisper_free(g_ctx);
        g_ctx = nullptr;
        g_loaded_path.clear();
    }

    const auto t0 = std::chrono::steady_clock::now();
    const std::string gpuDesc = detect_gpu_name();
    bool tryGpu = wantGpu && !gpuDesc.empty();

    whisper_context_params cparams = whisper_context_default_params();
    cparams.use_gpu = tryGpu;
    cparams.flash_attn = true;

    LOGI("Loading Whisper model: %s (tryGpu=%d, gpu=%s)",
         path.c_str(), tryGpu ? 1 : 0, gpuDesc.c_str());

    g_ctx = whisper_init_from_file_with_params(path.c_str(), cparams);
    if (!g_ctx && tryGpu) {
        LOGE("Vulkan GPU init failed for Whisper, falling back to CPU ARM64");
        cparams.use_gpu = false;
        cparams.flash_attn = true;
        tryGpu = false;
        g_ctx = whisper_init_from_file_with_params(path.c_str(), cparams);
    }

    if (!g_ctx) {
        LOGE("Failed to load Whisper model: %s", path.c_str());
        return JNI_FALSE;
    }

    const auto loadMs = std::chrono::duration_cast<std::chrono::milliseconds>(
            std::chrono::steady_clock::now() - t0).count();
    g_loaded_path = path;
    g_loaded_gpu = wantGpu;
    g_backend_name = tryGpu ? gpuDesc : "CPU ARM64";
    LOGI("Whisper loaded in %lld ms on %s", static_cast<long long>(loadMs), g_backend_name.c_str());
    return JNI_TRUE;
}

JNIEXPORT jbyteArray JNICALL
Java_com_wispflow_whisper_WhisperEngine_nativeTranscribe(
        JNIEnv* env,
        jobject /*thiz*/,
        jfloatArray jSamples,
        jstring jLanguage,
        jstring jInitialPrompt,
        jint nThreads,
        jboolean dynamicAudioCtx) {
    if (!jSamples) {
        return string_to_utf8_bytes(env, "");
    }

    std::string language;
    if (jLanguage) {
        const char* cLang = env->GetStringUTFChars(jLanguage, nullptr);
        if (cLang) {
            language = cLang;
            env->ReleaseStringUTFChars(jLanguage, cLang);
        }
    }

    std::string initialPrompt;
    if (jInitialPrompt) {
        const char* cPrompt = env->GetStringUTFChars(jInitialPrompt, nullptr);
        if (cPrompt) {
            initialPrompt = cPrompt;
            env->ReleaseStringUTFChars(jInitialPrompt, cPrompt);
        }
    }

    const jsize nSamples = env->GetArrayLength(jSamples);
    if (nSamples <= 0) {
        return string_to_utf8_bytes(env, "");
    }

    std::vector<float> pcm(static_cast<size_t>(nSamples));
    env->GetFloatArrayRegion(jSamples, 0, nSamples, pcm.data());

    g_abort.store(false, std::memory_order_relaxed);
    const int perfCores = pin_to_performance_cores();

    std::lock_guard<std::mutex> lock(g_mutex);
    if (!g_ctx) {
        LOGE("Whisper model not loaded");
        return string_to_utf8_bytes(env, "");
    }

    const int maxAudioCtx = whisper_n_audio_ctx(g_ctx);
    const int audioCtx = (dynamicAudioCtx == JNI_TRUE)
            ? compute_dynamic_audio_ctx(static_cast<int>(nSamples), maxAudioCtx)
            : 0;

    whisper_full_params params = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    int requestedThreads = nThreads > 0 ? static_cast<int>(nThreads) : 5;
    int maxSafeThreads = perfCores >= 2 ? std::min(6, perfCores) : 6;
    params.n_threads = std::max(2, std::min(requestedThreads, maxSafeThreads));
    params.translate = false;
    params.no_context = true;
    params.no_timestamps = true;
    params.single_segment = false;
    params.print_special = false;
    params.print_progress = false;
    params.print_realtime = false;
    params.print_timestamps = false;
    params.suppress_blank = true;
    params.suppress_nst = true;
    params.audio_ctx = audioCtx;
    // Prevent slow multi-pass temperature fallback loops
    params.greedy.best_of = 1;
    params.temperature = 0.0f;
    params.temperature_inc = 0.0f;
    params.no_speech_thold = 0.65f;
    params.abort_callback = abort_callback;
    params.abort_callback_user_data = nullptr;

    if (!language.empty() && language != "auto") {
        params.language = language.c_str();
    } else {
        params.language = "auto";
    }

    if (!initialPrompt.empty()) {
        params.initial_prompt = initialPrompt.c_str();
    }

    whisper_reset_timings(g_ctx);
    const auto t0 = std::chrono::steady_clock::now();
    LOGI("Running whisper_full on %d samples (%.2fs) [backend=%s, lang=%s, threads=%d, audio_ctx=%d]",
         static_cast<int>(nSamples), nSamples / 16000.0,
         g_backend_name.c_str(), params.language, params.n_threads, audioCtx);

    int rc = whisper_full(g_ctx, params, pcm.data(), static_cast<int>(pcm.size()));
    const auto elapsedMs = std::chrono::duration_cast<std::chrono::milliseconds>(
            std::chrono::steady_clock::now() - t0).count();
    g_last_elapsed_ms.store(elapsedMs, std::memory_order_relaxed);

    if (rc != 0) {
        LOGE("whisper_full failed or aborted: rc=%d (%lld ms)", rc, static_cast<long long>(elapsedMs));
        return string_to_utf8_bytes(env, "");
    }

    const auto* timings = whisper_get_timings(g_ctx);
    if (timings) {
        LOGI("Whisper timings: total=%lld ms (encode=%.0fms, decode=%.0fms, batchd=%.0fms, sample=%.0fms)",
             static_cast<long long>(elapsedMs),
             timings->encode_ms, timings->decode_ms, timings->batchd_ms, timings->sample_ms);
    }

    std::string out;
    const int nSegments = whisper_full_n_segments(g_ctx);
    for (int i = 0; i < nSegments; ++i) {
        const char* seg = whisper_full_get_segment_text(g_ctx, i);
        if (seg) {
            out += seg;
        }
    }

    LOGI("Whisper done in %lld ms: %d segments, %zu bytes",
         static_cast<long long>(elapsedMs), nSegments, out.size());
    return string_to_utf8_bytes(env, out);
}

JNIEXPORT jbyteArray JNICALL
Java_com_wispflow_whisper_WhisperEngine_nativeGetBackendName(JNIEnv* env, jobject /*thiz*/) {
    std::lock_guard<std::mutex> lock(g_mutex);
    return string_to_utf8_bytes(env, g_backend_name);
}

JNIEXPORT jlong JNICALL
Java_com_wispflow_whisper_WhisperEngine_nativeGetLastElapsedMs(JNIEnv* /*env*/, jobject /*thiz*/) {
    return static_cast<jlong>(g_last_elapsed_ms.load(std::memory_order_relaxed));
}

JNIEXPORT void JNICALL
Java_com_wispflow_whisper_WhisperEngine_nativeCancel(JNIEnv* /*env*/, jobject /*thiz*/) {
    g_abort.store(true, std::memory_order_relaxed);
}

JNIEXPORT void JNICALL
Java_com_wispflow_whisper_WhisperEngine_nativeRelease(JNIEnv* /*env*/, jobject /*thiz*/) {
    g_abort.store(true, std::memory_order_relaxed);
    std::lock_guard<std::mutex> lock(g_mutex);
    if (g_ctx) {
        whisper_free(g_ctx);
        g_ctx = nullptr;
        g_loaded_path.clear();
        LOGI("Whisper context released");
    }
}

JNIEXPORT jboolean JNICALL
Java_com_wispflow_whisper_WhisperEngine_nativeIsLoaded(JNIEnv* /*env*/, jobject /*thiz*/) {
    std::lock_guard<std::mutex> lock(g_mutex);
    return g_ctx != nullptr ? JNI_TRUE : JNI_FALSE;
}

} // extern "C"
