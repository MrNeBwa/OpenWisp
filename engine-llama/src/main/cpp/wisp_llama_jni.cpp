#include <jni.h>
#include <android/log.h>
#include <unistd.h>
#include <algorithm>
#include <atomic>
#include <chrono>
#include <climits>
#include <cstdint>
#include <cstring>
#include <fstream>
#include <mutex>
#include <string>
#include <vector>

#include "llama.h"
#include "ggml-backend.h"
#include "ggml-cpu.h"

#define LOG_TAG "WispLlama"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {
std::once_flag g_backend_once;
std::mutex g_mutex;
llama_model* g_model = nullptr;
llama_context* g_ctx = nullptr;
ggml_threadpool_t g_tp_decode = nullptr;
ggml_threadpool_t g_tp_batch = nullptr;
std::string g_loaded_path;
int g_loaded_req_threads = 5;
int g_loaded_decode_threads = 4;
int g_loaded_batch_threads = 5;
int g_loaded_ctx = 2048;
bool g_loaded_gpu = false;
bool g_loaded_quantize_kv = true;
bool g_lm_head_warmed = false;
std::string g_backend_name = "CPU ARM64";
std::vector<llama_token> g_cached_tokens;
std::atomic<bool> g_abort{false};
std::atomic<int64_t> g_last_elapsed_ms{0};

bool abort_callback(void* /*user_data*/) {
    return g_abort.load(std::memory_order_relaxed);
}

void ensure_backend() {
    std::call_once(g_backend_once, []() {
        llama_backend_init();
        LOGI("llama_backend_init complete (devices=%zu)", ggml_backend_dev_count());
    });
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

/**
 * Returns CPU indices of performance/big cores (frequencies above minFreq) on big.LITTLE SoCs.
 * Never oversubscribes: threadpools are always strictly capped to <= perfCores.size().
 */
std::vector<int> detect_performance_cores() {
    long ncpu = sysconf(_SC_NPROCESSORS_CONF);
    if (ncpu <= 2 || ncpu > GGML_MAX_N_THREADS) return {};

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
    if (maxFreq <= minFreq) return {};

    std::vector<int> perf;
    for (long i = 0; i < ncpu; ++i) {
        if (maxFreqs[static_cast<size_t>(i)] > minFreq) {
            perf.push_back(static_cast<int>(i));
        }
    }
    return perf;
}

void compute_safe_thread_counts(
        int requestedThreads,
        const std::vector<int>& perfCores,
        int& outDecodeThreads,
        int& outBatchThreads) {
    long totalCpus = std::max<long>(2L, sysconf(_SC_NPROCESSORS_CONF));
    if (perfCores.size() <= 2) {
        // On 2-big+6-little SoCs (e.g. SM7150), do not pin threads exclusively to 2 cores
        // when requestedThreads > 2; allow OS scheduling across all cores up to 4 threads.
        int maxThreads = std::min(4, static_cast<int>(totalCpus));
        outBatchThreads = std::max(2, std::min(requestedThreads, maxThreads));
        outDecodeThreads = std::max(2, std::min(requestedThreads, maxThreads));
        return;
    }

    int maxBatch = std::min(6, static_cast<int>(perfCores.size()));
    // Leave at least 1 performance core free during single-token decode so Android UI/audio
    // never preempts a barrier worker and triggers spin-wait livelock.
    int maxDecode = std::max(2, std::min(5, maxBatch - 1));

    outBatchThreads = std::max(2, std::min(requestedThreads, maxBatch));
    outDecodeThreads = std::max(2, std::min(requestedThreads, maxDecode));
}

ggml_threadpool_t create_threadpool(int nThreads, const std::vector<int>& perfCores) {
    ggml_threadpool_params tpp = ggml_threadpool_params_default(nThreads);
    // Low poll count (10 instead of default 50) prevents multi-second CFS spin-barrier livelocks
    // if Android temporarily preempts a worker core, while keeping barriers fast when uncontended.
    tpp.poll = 10;
    tpp.prio = GGML_SCHED_PRIO_NORMAL;
    tpp.strict_cpu = false;
    tpp.paused = false;

    // Only set cpumask when enough performance cores exist; on 2-big-core SoCs with >2 threads
    // leave cpumask unset so the OS scheduler spans all cores cleanly.
    if (perfCores.size() >= static_cast<size_t>(nThreads) &&
        (perfCores.size() > 2 || nThreads <= 2)) {
        std::memset(tpp.cpumask, 0, sizeof(tpp.cpumask));
        for (int cpuId : perfCores) {
            if (cpuId >= 0 && cpuId < GGML_MAX_N_THREADS) {
                tpp.cpumask[cpuId] = true;
            }
        }
    }
    return ggml_threadpool_new(&tpp);
}

void free_threadpools_locked() {
    if (g_ctx) {
        llama_detach_threadpool(g_ctx);
    }
    if (g_tp_batch && g_tp_batch != g_tp_decode) {
        ggml_threadpool_free(g_tp_batch);
    }
    if (g_tp_decode) {
        ggml_threadpool_free(g_tp_decode);
    }
    g_tp_batch = nullptr;
    g_tp_decode = nullptr;
}

void attach_threadpools_locked(int requestedThreads) {
    free_threadpools_locked();

    const std::vector<int> perfCores = detect_performance_cores();
    int decodeThreads = 4;
    int batchThreads = 5;
    compute_safe_thread_counts(requestedThreads, perfCores, decodeThreads, batchThreads);

    g_tp_decode = create_threadpool(decodeThreads, perfCores);
    g_tp_batch = (batchThreads == decodeThreads)
            ? g_tp_decode
            : create_threadpool(batchThreads, perfCores);

    if (g_ctx && g_tp_decode && g_tp_batch) {
        llama_attach_threadpool(g_ctx, g_tp_decode, g_tp_batch);
    }
    if (g_ctx) {
        llama_set_n_threads(g_ctx, decodeThreads, batchThreads);
    }
    g_loaded_req_threads = requestedThreads;
    g_loaded_decode_threads = decodeThreads;
    g_loaded_batch_threads = batchThreads;
    LOGI("Threadpools ready: decode=%d, batch=%d (requested=%d, perfCores=%zu, poll=10)",
         decodeThreads, batchThreads, requestedThreads, perfCores.size());
}

std::string jbytes_to_string(JNIEnv* env, jbyteArray arr) {
    if (!arr) return {};
    jsize len = env->GetArrayLength(arr);
    if (len <= 0) return {};
    std::string out(static_cast<size_t>(len), '\0');
    env->GetByteArrayRegion(arr, 0, len, reinterpret_cast<jbyte*>(out.data()));
    return out;
}

jbyteArray string_to_jbytes(JNIEnv* env, const std::string& s) {
    jsize len = static_cast<jsize>(s.size());
    jbyteArray arr = env->NewByteArray(len);
    if (arr && len > 0) {
        env->SetByteArrayRegion(arr, 0, len, reinterpret_cast<const jbyte*>(s.data()));
    }
    return arr;
}

size_t utf8_complete_prefix_len(const char* data, size_t len) {
    size_t i = 0;
    while (i < len) {
        unsigned char c = static_cast<unsigned char>(data[i]);
        size_t seq = 1;
        if (c < 0x80) {
            seq = 1;
        } else if ((c & 0xE0) == 0xC0) {
            seq = 2;
        } else if ((c & 0xF0) == 0xE0) {
            seq = 3;
        } else if ((c & 0xF8) == 0xF0) {
            seq = 4;
        } else {
            ++i;
            continue;
        }
        if (i + seq > len) {
            break;
        }
        i += seq;
    }
    return i;
}

std::string format_chat_prompt(
        llama_model* model,
        const std::string& systemPrompt,
        const std::string& userPrompt,
        const std::string& assistantPrefill) {
    const char* tmpl = llama_model_chat_template(model, nullptr);
    std::vector<llama_chat_message> msgs;
    if (!systemPrompt.empty()) {
        msgs.push_back({"system", systemPrompt.c_str()});
    }
    msgs.push_back({"user", userPrompt.c_str()});

    std::string formatted;
    if (tmpl && tmpl[0] != '\0') {
        size_t bufSize = (systemPrompt.size() + userPrompt.size()) * 2 + 512;
        std::vector<char> buf(bufSize);
        int32_t res = llama_chat_apply_template(
                tmpl, msgs.data(), msgs.size(), true, buf.data(), static_cast<int32_t>(buf.size()));
        if (res > static_cast<int32_t>(buf.size())) {
            buf.resize(static_cast<size_t>(res) + 16);
            res = llama_chat_apply_template(
                    tmpl, msgs.data(), msgs.size(), true, buf.data(), static_cast<int32_t>(buf.size()));
        }
        if (res > 0) {
            formatted.assign(buf.data(), static_cast<size_t>(res));
        }
    }

    if (formatted.empty()) {
        if (!systemPrompt.empty()) {
            formatted += "<|im_start|>system\n";
            formatted += systemPrompt;
            formatted += "<|im_end|>\n";
        }
        formatted += "<|im_start|>user\n";
        formatted += userPrompt;
        formatted += "<|im_end|>\n<|im_start|>assistant\n";
    }

    if (!assistantPrefill.empty()) {
        formatted += assistantPrefill;
    }
    return formatted;
}

std::string format_system_prefix(llama_model* model, const std::string& systemPrompt) {
    static const std::string kSentinel = "__WISP_USER_CUT__";
    std::string full = format_chat_prompt(model, systemPrompt, kSentinel, "");
    size_t pos = full.find(kSentinel);
    if (pos != std::string::npos) {
        return full.substr(0, pos);
    }
    return "<|im_start|>system\n" + systemPrompt + "<|im_end|>\n<|im_start|>user\n";
}

bool tokenize_text(const llama_vocab* vocab, const std::string& text, std::vector<llama_token>& outTokens) {
    int32_t est = -llama_tokenize(
            vocab, text.c_str(), static_cast<int32_t>(text.size()),
            nullptr, 0, true, true);
    if (est <= 0) return false;

    outTokens.resize(static_cast<size_t>(est));
    int32_t n = llama_tokenize(
            vocab, text.c_str(), static_cast<int32_t>(text.size()),
            outTokens.data(), est, true, true);
    if (n <= 0) {
        outTokens.clear();
        return false;
    }
    outTokens.resize(static_cast<size_t>(n));
    return true;
}

bool is_prefix_already_cached_locked(const std::vector<llama_token>& prefixTokens) {
    if (prefixTokens.empty() || g_cached_tokens.size() < prefixTokens.size()) {
        return false;
    }
    for (size_t i = 0; i < prefixTokens.size(); ++i) {
        if (g_cached_tokens[i] != prefixTokens[i]) {
            return false;
        }
    }
    return true;
}

void reset_kv_cache_locked() {
    if (g_ctx) {
        llama_memory_clear(llama_get_memory(g_ctx), true);
    }
    g_cached_tokens.clear();
}

void free_locked() {
    g_cached_tokens.clear();
    g_lm_head_warmed = false;
    free_threadpools_locked();
    if (g_ctx) {
        llama_free(g_ctx);
        g_ctx = nullptr;
    }
    if (g_model) {
        llama_model_free(g_model);
        g_model = nullptr;
    }
    g_loaded_path.clear();
}

bool create_context_locked(int targetCtx, int requestedThreads, bool offloadKqv, bool quantizeKv) {
    const int32_t trainedCtx = llama_model_n_ctx_train(g_model);
    if (trainedCtx > 0 && targetCtx > trainedCtx) {
        targetCtx = trainedCtx;
    }

    const std::vector<int> perfCores = detect_performance_cores();
    int decodeThreads = 4;
    int batchThreads = 5;
    compute_safe_thread_counts(requestedThreads, perfCores, decodeThreads, batchThreads);

    llama_context_params cparams = llama_context_default_params();
    cparams.n_ctx = static_cast<uint32_t>(targetCtx);
    cparams.n_batch = 512;
    cparams.n_ubatch = 512;
    cparams.n_threads = decodeThreads;
    cparams.n_threads_batch = batchThreads;
    cparams.flash_attn_type = LLAMA_FLASH_ATTN_TYPE_AUTO;
    if (quantizeKv) {
        cparams.type_k = GGML_TYPE_Q8_0;
        cparams.type_v = GGML_TYPE_Q8_0;
    }
    cparams.offload_kqv = offloadKqv;
    cparams.abort_callback = abort_callback;
    cparams.abort_callback_data = nullptr;
    cparams.no_perf = true;

    g_ctx = llama_init_from_model(g_model, cparams);
    if (!g_ctx && quantizeKv) {
        LOGI("Q8_0 KV cache init failed; falling back to F16 KV cache");
        cparams.type_k = GGML_TYPE_F16;
        cparams.type_v = GGML_TYPE_F16;
        g_ctx = llama_init_from_model(g_model, cparams);
    }
    if (g_ctx) {
        g_loaded_ctx = targetCtx;
        g_cached_tokens.clear();
        g_lm_head_warmed = false;
        attach_threadpools_locked(requestedThreads);
        return true;
    }
    return false;
}

/**
 * Evaluates `tokens` into sequence 0 while reusing the longest matching KV-cache prefix
 * from `g_cached_tokens`. Keeps `g_cached_tokens` strictly synchronized with KV memory.
 */
bool evaluate_with_prefix_cache_locked(
        const std::vector<llama_token>& tokens,
        bool needLastLogits,
        int32_t& outReusedPrefix,
        int32_t& outEvaluated,
        llama_pos& outCurPos) {
    outReusedPrefix = 0;
    outEvaluated = 0;
    outCurPos = 0;

    const int32_t nTotal = static_cast<int32_t>(tokens.size());
    if (nTotal <= 0) return false;

    const int32_t nCached = static_cast<int32_t>(g_cached_tokens.size());
    int32_t common = 0;
    while (common < nCached && common < nTotal &&
           g_cached_tokens[static_cast<size_t>(common)] == tokens[static_cast<size_t>(common)]) {
        ++common;
    }

    if (needLastLogits && common >= nTotal) {
        common = nTotal - 1;
    }

    llama_memory_t mem = llama_get_memory(g_ctx);
    if (common == 0) {
        if (nCached > 0) {
            llama_memory_clear(mem, true);
            g_cached_tokens.clear();
        }
    } else if (common < nCached) {
        if (!llama_memory_seq_rm(mem, 0, common, -1)) {
            llama_memory_clear(mem, true);
            g_cached_tokens.clear();
            common = 0;
        } else {
            g_cached_tokens.resize(static_cast<size_t>(common));
        }
    }

    outReusedPrefix = common;
    outCurPos = static_cast<llama_pos>(common);

    if (common >= nTotal) {
        return true;
    }

    llama_batch_ext* batch = llama_batch_ext_init(g_ctx);
    if (!batch) {
        LOGE("llama_batch_ext_init failed");
        return false;
    }

    const int32_t batchCap = static_cast<int32_t>(llama_n_batch(g_ctx));
    for (int32_t offset = common; offset < nTotal; offset += batchCap) {
        if (g_abort.load(std::memory_order_relaxed)) {
            llama_batch_ext_free(batch);
            reset_kv_cache_locked();
            return false;
        }
        int32_t chunk = std::min(batchCap, nTotal - offset);
        llama_batch_ext_clear(batch);
        for (int32_t i = 0; i < chunk; ++i) {
            int32_t idx = llama_batch_ext_add_token(batch, 0, tokens[static_cast<size_t>(offset + i)]);
            llama_pos pos = outCurPos++;
            llama_batch_ext_set_pos(batch, idx, &pos);
            bool isVeryLast = needLastLogits && (offset + i == nTotal - 1);
            llama_batch_ext_set_output_logits(batch, idx, isVeryLast);
        }
        int32_t rc = llama_process(g_ctx, LLAMA_PROCESS_TYPE_DECODE, batch);
        if (rc != 0) {
            LOGE("Prompt decode failed: rc=%d (offset=%d, chunk=%d)", rc, offset, chunk);
            llama_batch_ext_free(batch);
            reset_kv_cache_locked();
            return false;
        }
        g_cached_tokens.insert(
                g_cached_tokens.end(),
                tokens.begin() + offset,
                tokens.begin() + offset + chunk);
        outEvaluated += chunk;
    }

    if (needLastLogits) {
        g_lm_head_warmed = true;
    }

    llama_batch_ext_free(batch);
    return true;
}

} // namespace

extern "C" {

JNIEXPORT jboolean JNICALL
Java_com_wispflow_llama_LlamaEngine_nativeLoadModel(
        JNIEnv* env,
        jobject /*thiz*/,
        jbyteArray jPathUtf8,
        jint nCtx,
        jint nThreads,
        jboolean useGpu,
        jboolean quantizeKv) {
    ensure_backend();
    std::string path = jbytes_to_string(env, jPathUtf8);
    if (path.empty()) return JNI_FALSE;

    const int targetCtx = std::max(512, std::min(4096, static_cast<int>(nCtx)));
    const int reqThreads = std::max(2, std::min(6, static_cast<int>(nThreads)));
    const bool wantGpu = (useGpu == JNI_TRUE);
    const bool wantQuantizeKv = (quantizeKv == JNI_TRUE);

    std::lock_guard<std::mutex> lock(g_mutex);
    if (g_model && g_ctx && g_loaded_path == path && g_loaded_ctx == targetCtx &&
        g_loaded_gpu == wantGpu && g_loaded_quantize_kv == wantQuantizeKv) {
        if (g_loaded_req_threads != reqThreads) {
            attach_threadpools_locked(reqThreads);
        }
        return JNI_TRUE;
    }

    free_locked();

    const auto t0 = std::chrono::steady_clock::now();
    const std::string gpuDesc = detect_gpu_name();
    bool tryGpu = wantGpu && !gpuDesc.empty();

    llama_model_params mparams = llama_model_default_params();
    mparams.n_gpu_layers = tryGpu ? 99 : 0;

    LOGI("Loading GGUF model: %s (tryGpu=%d, gpu=%s, q8Kv=%d)",
         path.c_str(), tryGpu ? 1 : 0, gpuDesc.c_str(), wantQuantizeKv ? 1 : 0);
    g_model = llama_model_load_from_file(path.c_str(), mparams);
    if (g_model && !create_context_locked(targetCtx, reqThreads, tryGpu, wantQuantizeKv)) {
        llama_model_free(g_model);
        g_model = nullptr;
    }

    if (!g_model && tryGpu) {
        LOGE("Vulkan GPU load failed for LLM, falling back to CPU ARM64");
        tryGpu = false;
        mparams.n_gpu_layers = 0;
        g_model = llama_model_load_from_file(path.c_str(), mparams);
        if (g_model && !create_context_locked(targetCtx, reqThreads, false, wantQuantizeKv)) {
            llama_model_free(g_model);
            g_model = nullptr;
        }
    }

    if (!g_model || !g_ctx) {
        LOGE("Failed to load GGUF model: %s", path.c_str());
        free_locked();
        return JNI_FALSE;
    }

    const auto loadMs = std::chrono::duration_cast<std::chrono::milliseconds>(
            std::chrono::steady_clock::now() - t0).count();
    g_loaded_path = path;
    g_loaded_gpu = wantGpu;
    g_loaded_quantize_kv = wantQuantizeKv;
    g_backend_name = tryGpu ? gpuDesc : "CPU ARM64";
    LOGI("GGUF loaded in %lld ms on %s (ctx=%d, decode=%d, batch=%d, q8Kv=%d)",
         static_cast<long long>(loadMs), g_backend_name.c_str(),
         g_loaded_ctx, g_loaded_decode_threads, g_loaded_batch_threads, wantQuantizeKv ? 1 : 0);
    return JNI_TRUE;
}

JNIEXPORT jboolean JNICALL
Java_com_wispflow_llama_LlamaEngine_nativeWarmupSystemPrompt(
        JNIEnv* env,
        jobject /*thiz*/,
        jbyteArray jSystemUtf8) {
    std::string systemPrompt = jbytes_to_string(env, jSystemUtf8);
    if (systemPrompt.empty()) return JNI_FALSE;

    std::lock_guard<std::mutex> lock(g_mutex);
    if (!g_model || !g_ctx) return JNI_FALSE;

    const llama_vocab* vocab = llama_model_get_vocab(g_model);
    std::string prefix = format_system_prefix(g_model, systemPrompt);

    std::vector<llama_token> prefixTokens;
    if (!tokenize_text(vocab, prefix, prefixTokens)) {
        return JNI_FALSE;
    }

    const int32_t maxWarm = static_cast<int32_t>(llama_n_ctx(g_ctx)) - 256;
    if (static_cast<int32_t>(prefixTokens.size()) > maxWarm && maxWarm > 32) {
        prefixTokens.resize(static_cast<size_t>(maxWarm));
    }

    // Fast 0ms exit if the exact system prompt is already resident in KV cache and lm_head is warm.
    if (g_lm_head_warmed && is_prefix_already_cached_locked(prefixTokens)) {
        return JNI_TRUE;
    }

    g_abort.store(false, std::memory_order_relaxed);
    const auto t0 = std::chrono::steady_clock::now();
    int32_t reused = 0;
    int32_t evaluated = 0;
    llama_pos curPos = 0;
    bool needLogits = !g_lm_head_warmed;
    bool ok = evaluate_with_prefix_cache_locked(prefixTokens, needLogits, reused, evaluated, curPos);
    const auto ms = std::chrono::duration_cast<std::chrono::milliseconds>(
            std::chrono::steady_clock::now() - t0).count();
    LOGI("KV warmup: total=%zu tok (cached=%d, eval=%d) in %lld ms",
         prefixTokens.size(), reused, evaluated, static_cast<long long>(ms));
    return ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jbyteArray JNICALL
Java_com_wispflow_llama_LlamaEngine_nativeGenerate(
        JNIEnv* env,
        jobject /*thiz*/,
        jbyteArray jSystemUtf8,
        jbyteArray jUserUtf8,
        jbyteArray jPrefillUtf8,
        jint maxTokens,
        jfloat temperature,
        jfloat topP,
        jfloat repeatPenalty,
        jobject callback) {
    std::string systemPrompt = jbytes_to_string(env, jSystemUtf8);
    std::string userPrompt = jbytes_to_string(env, jUserUtf8);
    std::string prefill = jbytes_to_string(env, jPrefillUtf8);

    jmethodID onChunkMethod = nullptr;
    if (callback) {
        jclass cls = env->GetObjectClass(callback);
        if (cls) {
            onChunkMethod = env->GetMethodID(cls, "onChunk", "([B)V");
            env->DeleteLocalRef(cls);
        }
    }

    g_abort.store(false, std::memory_order_relaxed);

    std::lock_guard<std::mutex> lock(g_mutex);
    if (!g_model || !g_ctx) {
        LOGE("LLM model not loaded");
        return string_to_jbytes(env, "");
    }

    const auto tStart = std::chrono::steady_clock::now();
    const llama_vocab* vocab = llama_model_get_vocab(g_model);
    std::string prompt = format_chat_prompt(g_model, systemPrompt, userPrompt, prefill);

    std::vector<llama_token> promptTokens;
    if (!tokenize_text(vocab, prompt, promptTokens)) {
        LOGE("Tokenization failed");
        return string_to_jbytes(env, "");
    }
    int32_t nPrompt = static_cast<int32_t>(promptTokens.size());

    const int32_t nCtx = static_cast<int32_t>(llama_n_ctx(g_ctx));
    const int32_t nGenMax = std::max(16, std::min(static_cast<int32_t>(maxTokens), nCtx - 64));
    if (nPrompt >= nCtx - 32) {
        int32_t keep = std::max(64, nCtx - nGenMax - 32);
        if (keep < nPrompt) {
            promptTokens.erase(promptTokens.begin() + (keep / 2), promptTokens.end() - (keep / 2));
            nPrompt = static_cast<int32_t>(promptTokens.size());
        }
    }

    int32_t reusedPrefix = 0;
    int32_t evalPromptTokens = 0;
    llama_pos curPos = 0;
    if (!evaluate_with_prefix_cache_locked(promptTokens, true, reusedPrefix, evalPromptTokens, curPos)) {
        return string_to_jbytes(env, "");
    }

    const auto tPrefillEnd = std::chrono::steady_clock::now();

    llama_batch_ext* batch = llama_batch_ext_init(g_ctx);
    if (!batch) {
        LOGE("llama_batch_ext_init failed during decode");
        return string_to_jbytes(env, "");
    }

    auto sparams = llama_sampler_chain_default_params();
    llama_sampler* smpl = llama_sampler_chain_init(sparams);
    llama_sampler_chain_add(smpl, llama_sampler_init_top_k(40));
    llama_sampler_chain_add(smpl, llama_sampler_init_top_p(topP, 1));
    llama_sampler_chain_add(smpl, llama_sampler_init_min_p(0.05f, 1));
    if (repeatPenalty > 1.0f) {
        llama_sampler_chain_add(
                smpl,
                llama_sampler_init_penalties(
                        llama_vocab_n_tokens(vocab), 64, repeatPenalty, 0.0f, 0.0f));
    }
    if (temperature <= 0.01f) {
        llama_sampler_chain_add(smpl, llama_sampler_init_greedy());
    } else {
        llama_sampler_chain_add(smpl, llama_sampler_init_temp(temperature));
        llama_sampler_chain_add(smpl, llama_sampler_init_dist(LLAMA_DEFAULT_SEED));
    }

    std::string fullOutput;
    std::string pendingUtf8;
    char pieceBuf[256];
    int32_t genTokens = 0;

    for (int32_t step = 0; step < nGenMax; ++step) {
        if (g_abort.load(std::memory_order_relaxed) || curPos >= nCtx - 1) {
            break;
        }

        llama_token nextTok = llama_sampler_sample(smpl, g_ctx, -1);
        llama_sampler_accept(smpl, nextTok);

        if (llama_vocab_is_eog(vocab, nextTok)) {
            break;
        }

        genTokens++;
        int32_t pieceLen = llama_token_to_piece(vocab, nextTok, pieceBuf, sizeof(pieceBuf), 0, false);
        if (pieceLen > 0) {
            fullOutput.append(pieceBuf, static_cast<size_t>(pieceLen));
            if (callback && onChunkMethod) {
                pendingUtf8.append(pieceBuf, static_cast<size_t>(pieceLen));
                size_t safeLen = utf8_complete_prefix_len(pendingUtf8.data(), pendingUtf8.size());
                if (safeLen > 0) {
                    jbyteArray chunkArr = env->NewByteArray(static_cast<jsize>(safeLen));
                    if (chunkArr) {
                        env->SetByteArrayRegion(
                                chunkArr, 0, static_cast<jsize>(safeLen),
                                reinterpret_cast<const jbyte*>(pendingUtf8.data()));
                        env->CallVoidMethod(callback, onChunkMethod, chunkArr);
                        env->DeleteLocalRef(chunkArr);
                        if (env->ExceptionCheck()) {
                            env->ExceptionClear();
                            break;
                        }
                    }
                    pendingUtf8.erase(0, safeLen);
                }
            }
        }

        llama_batch_ext_clear(batch);
        int32_t idx = llama_batch_ext_add_token(batch, 0, nextTok);
        llama_pos pos = curPos++;
        llama_batch_ext_set_pos(batch, idx, &pos);
        llama_batch_ext_set_output_logits(batch, idx, true);

        int32_t rc = llama_process(g_ctx, LLAMA_PROCESS_TYPE_DECODE, batch);
        if (rc != 0) {
            LOGE("Token decode failed at step %d: rc=%d", step, rc);
            reset_kv_cache_locked();
            break;
        }
        g_cached_tokens.push_back(nextTok);
    }

    const auto tEnd = std::chrono::steady_clock::now();
    const auto prefillMs = std::chrono::duration_cast<std::chrono::milliseconds>(tPrefillEnd - tStart).count();
    const auto genMs = std::chrono::duration_cast<std::chrono::milliseconds>(tEnd - tPrefillEnd).count();
    const auto totalMs = std::chrono::duration_cast<std::chrono::milliseconds>(tEnd - tStart).count();
    g_last_elapsed_ms.store(totalMs, std::memory_order_relaxed);

    const double tps = genMs > 0 ? (genTokens * 1000.0 / genMs) : 0.0;
    LOGI("LLM done [%s]: prompt=%d tok (cached=%d, eval=%d in %lld ms), gen=%d tok (%lld ms, %.1f tok/s), total=%lld ms",
         g_backend_name.c_str(), nPrompt, reusedPrefix, evalPromptTokens,
         static_cast<long long>(prefillMs), genTokens, static_cast<long long>(genMs), tps,
         static_cast<long long>(totalMs));

    llama_sampler_free(smpl);
    llama_batch_ext_free(batch);

    return string_to_jbytes(env, fullOutput);
}

JNIEXPORT jbyteArray JNICALL
Java_com_wispflow_llama_LlamaEngine_nativeGetBackendName(JNIEnv* env, jobject /*thiz*/) {
    std::lock_guard<std::mutex> lock(g_mutex);
    return string_to_jbytes(env, g_backend_name);
}

JNIEXPORT jlong JNICALL
Java_com_wispflow_llama_LlamaEngine_nativeGetLastElapsedMs(JNIEnv* /*env*/, jobject /*thiz*/) {
    return static_cast<jlong>(g_last_elapsed_ms.load(std::memory_order_relaxed));
}

JNIEXPORT void JNICALL
Java_com_wispflow_llama_LlamaEngine_nativeCancel(JNIEnv* /*env*/, jobject /*thiz*/) {
    g_abort.store(true, std::memory_order_relaxed);
}

JNIEXPORT void JNICALL
Java_com_wispflow_llama_LlamaEngine_nativeRelease(JNIEnv* /*env*/, jobject /*thiz*/) {
    g_abort.store(true, std::memory_order_relaxed);
    std::lock_guard<std::mutex> lock(g_mutex);
    free_locked();
    LOGI("LLM released");
}

JNIEXPORT jboolean JNICALL
Java_com_wispflow_llama_LlamaEngine_nativeIsLoaded(JNIEnv* /*env*/, jobject /*thiz*/) {
    std::lock_guard<std::mutex> lock(g_mutex);
    return (g_model != nullptr && g_ctx != nullptr) ? JNI_TRUE : JNI_FALSE;
}

} // extern "C"
