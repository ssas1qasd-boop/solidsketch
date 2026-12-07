// Stage 5, LoRA per role (owner 2026-12-07; docs/ai/STAGE5.md 12): the workers' small model through llama.cpp (MIT),
// debug builds only (built when SSCORE_EDITOR is on). One GGUF base in memory, one context (the workers take turns),
// role adapters loaded once (llama_adapter_lora_init) and switched per request (llama_set_adapters_lora). The KV cache
// is kept between turns while the adapter is the same and the new prompt starts with the tokens already in it.
// JNI class: com.solidsketchapp.app.ai.SsLlama.
#include <jni.h>
#include <android/log.h>
#include <chrono>
#include <mutex>
#include <string>
#include <vector>
#include "llama.h"

#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, "SsLlama", __VA_ARGS__)

namespace {
struct State {
    llama_model *model = nullptr;
    llama_context *ctx = nullptr;
    std::vector<llama_adapter_lora *> adapters;
    std::vector<llama_token> past;   // tokens in the KV cache
    int adapter = -2;                // the adapter the cache was made with (-1 = none)
    std::string error;
    long last_swap_us = 0, last_prefill_tokens = 0;
};
State S;
std::mutex M;

std::string str(JNIEnv *e, jstring s) {
    const char *c = e->GetStringUTFChars(s, nullptr); std::string r(c); e->ReleaseStringUTFChars(s, c); return r;
}

long now_us() {
    return std::chrono::duration_cast<std::chrono::microseconds>(std::chrono::steady_clock::now().time_since_epoch()).count();
}

bool decode(const std::vector<llama_token> &toks, size_t from) {
    llama_batch_ext *b = llama_batch_ext_init(S.ctx);
    const size_t chunk = 256;
    bool ok = true;
    for (size_t i = from; i < toks.size() && ok; i += chunk) {
        size_t n = std::min(chunk, toks.size() - i);
        llama_batch_ext_clear(b);
        for (size_t k = 0; k < n; ++k) {
            int32_t idx = llama_batch_ext_add_token(b, 0, toks[i + k]);
            llama_pos pos = (llama_pos)(i + k);
            llama_batch_ext_set_pos(b, idx, &pos);
        }
        llama_batch_ext_set_output_logits(b, (int32_t)n - 1, true);
        long t0 = now_us();
        ok = llama_process(S.ctx, LLAMA_PROCESS_TYPE_DECODE, b) == 0;
        if (n > 1) LOGI("prefill chunk %zu..%zu of %zu: %ld ms%s", i, i + n, toks.size(), (now_us() - t0) / 1000, ok ? "" : " FAILED");
    }
    llama_batch_ext_free(b);
    return ok;
}
}  // namespace

extern "C" JNIEXPORT jboolean JNICALL
Java_com_solidsketchapp_app_ai_SsLlama_load(JNIEnv *e, jclass, jstring path, jobjectArray loras, jint nctx, jint threads) {
    std::lock_guard<std::mutex> g(M);
    llama_backend_init();
    auto mp = llama_model_default_params();
    S.model = llama_model_load_from_file(str(e, path).c_str(), mp);
    if (!S.model) { S.error = "model not loaded"; return JNI_FALSE; }
    auto cp = llama_context_default_params();
    cp.n_ctx = nctx; cp.n_batch = 256; cp.n_ubatch = 256; cp.n_threads = threads; cp.n_threads_batch = threads;
    S.ctx = llama_init_from_model(S.model, cp);
    if (!S.ctx) { S.error = "context not made"; return JNI_FALSE; }
    jsize n = e->GetArrayLength(loras);
    for (jsize i = 0; i < n; ++i) {
        std::string p = str(e, (jstring)e->GetObjectArrayElement(loras, i));
        long t0 = now_us();
        llama_adapter_lora *a = llama_adapter_lora_init(S.model, p.c_str());
        if (!a) { S.error = "adapter not loaded: " + p; return JNI_FALSE; }
        S.adapters.push_back(a);
        LOGI("adapter %d loaded in %ld us: %s", (int)i, now_us() - t0, p.c_str());
    }
    LOGI("model loaded, %d adapters, n_ctx %d, threads %d", (int)n, nctx, threads);
    return JNI_TRUE;
}

// One answer: [prompt] already in the model's chat format; [adapter] = index of the role adapter, -1 = the base alone.
extern "C" JNIEXPORT jstring JNICALL
Java_com_solidsketchapp_app_ai_SsLlama_nGenerate(JNIEnv *e, jclass, jstring jprompt, jint adapter, jint maxTokens) {
    std::lock_guard<std::mutex> g(M);
    if (!S.ctx) return e->NewStringUTF("");
    const llama_vocab *v = llama_model_get_vocab(S.model);
    std::string prompt = str(e, jprompt);
    int n = -llama_tokenize(v, prompt.c_str(), (int32_t)prompt.size(), nullptr, 0, true, true);
    if (n > (int)llama_n_ctx(S.ctx) - maxTokens) LOGI("prompt %d tokens + %d > context %u", n, maxTokens, llama_n_ctx(S.ctx));
    std::vector<llama_token> toks(n);
    llama_tokenize(v, prompt.c_str(), (int32_t)prompt.size(), toks.data(), n, true, true);
    long t0 = now_us();
    if (adapter != S.adapter) {   // a different role: its adapter, and the cache (made with the other one) is cleared
        if (adapter >= 0 && adapter < (int)S.adapters.size()) {
            float scale = 1.0f; llama_set_adapters_lora(S.ctx, &S.adapters[adapter], 1, &scale);
        } else llama_set_adapters_lora(S.ctx, nullptr, 0, nullptr);
        llama_memory_clear(llama_get_memory(S.ctx), true); S.past.clear(); S.adapter = adapter;
    }
    S.last_swap_us = now_us() - t0;
    size_t keep = 0;
    while (keep < S.past.size() && keep < toks.size() && S.past[keep] == toks[keep]) ++keep;
    if (keep == toks.size() && keep > 0) --keep;   // at least one token to decode (the logits of the last one)
    if (keep < S.past.size()) llama_memory_seq_rm(llama_get_memory(S.ctx), 0, (llama_pos)keep, -1);
    S.last_prefill_tokens = (long)(toks.size() - keep);
    if (!decode(toks, keep)) { S.past.clear(); llama_memory_clear(llama_get_memory(S.ctx), true); S.error = "decode failed (context full?)"; return e->NewStringUTF(""); }
    S.past = toks;
    auto sp = llama_sampler_chain_default_params();
    llama_sampler *smpl = llama_sampler_chain_init(sp);
    llama_sampler_chain_add(smpl, llama_sampler_init_greedy());
    std::string out;
    for (int i = 0; i < maxTokens; ++i) {
        llama_token t = llama_sampler_sample(smpl, S.ctx, -1);
        if (llama_vocab_is_eog(v, t)) break;
        char buf[256]; int k = llama_token_to_piece(v, t, buf, sizeof(buf), 0, true);
        if (k > 0) out.append(buf, k);
        S.past.push_back(t);
        if (!decode(S.past, S.past.size() - 1)) break;
        if (out.find('\n') != std::string::npos && out.find('}') != std::string::npos) break;   // one JSON line is the answer
    }
    llama_sampler_free(smpl);
    LOGI("answer with adapter %d: swap %ld us, prefill %ld tokens, %d chars, %ld ms", adapter, S.last_swap_us, S.last_prefill_tokens, (int)out.size(), (now_us() - t0) / 1000);
    return e->NewStringUTF(out.c_str());
}

// The model's own chat template (llama_chat_apply_template) for [roles]/[contents]; ends with the assistant's start.
extern "C" JNIEXPORT jstring JNICALL
Java_com_solidsketchapp_app_ai_SsLlama_nFormat(JNIEnv *e, jclass, jobjectArray roles, jobjectArray contents) {
    std::lock_guard<std::mutex> g(M);
    jsize n = e->GetArrayLength(roles);
    std::vector<std::string> r(n), c(n); std::vector<llama_chat_message> msgs(n);
    size_t total = 0;
    for (jsize i = 0; i < n; ++i) {
        r[i] = str(e, (jstring)e->GetObjectArrayElement(roles, i)); c[i] = str(e, (jstring)e->GetObjectArrayElement(contents, i));
        msgs[i] = {r[i].c_str(), c[i].c_str()}; total += c[i].size();
    }
    const char *tmpl = S.model ? llama_model_chat_template(S.model, nullptr) : nullptr;
    std::vector<char> buf(total * 2 + 1024);
    int k = llama_chat_apply_template(tmpl, msgs.data(), n, true, buf.data(), (int32_t)buf.size());
    if (k > (int)buf.size()) { buf.resize(k + 1); k = llama_chat_apply_template(tmpl, msgs.data(), n, true, buf.data(), (int32_t)buf.size()); }
    return e->NewStringUTF(k > 0 ? std::string(buf.data(), k).c_str() : "");
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_solidsketchapp_app_ai_SsLlama_lastError(JNIEnv *e, jclass) { return e->NewStringUTF(S.error.c_str()); }

extern "C" JNIEXPORT jlong JNICALL
Java_com_solidsketchapp_app_ai_SsLlama_lastSwapUs(JNIEnv *, jclass) { return S.last_swap_us; }

extern "C" JNIEXPORT void JNICALL
Java_com_solidsketchapp_app_ai_SsLlama_free(JNIEnv *, jclass) {
    std::lock_guard<std::mutex> g(M);
    for (auto *a : S.adapters) llama_adapter_lora_free(a);
    S.adapters.clear(); S.past.clear(); S.adapter = -2;
    if (S.ctx) llama_free(S.ctx);
    if (S.model) llama_model_free(S.model);
    S.ctx = nullptr; S.model = nullptr;
}
