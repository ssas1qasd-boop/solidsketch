// AI engine (owner 2026-12-03, debug builds only): llama.cpp from Qualcomm AI Hub GenieX's Android libraries, called
// through its C API so ONE model copy decodes MANY agents in the same steps (one llama.cpp sequence per agent).
// libllama.so and the ggml libraries are not linked: they are opened with dlopen at run time (they are only in the
// owner's phone APK, arm64; the emulator APK has none and says so). The headers are llama.cpp 93cf736a (MIT), the commit
// GenieX 0.12.0 pins, so the structs match the libraries.
#include <jni.h>
#include <dlfcn.h>
#include <android/log.h>
#include <deque>
#include <mutex>
#include <string>
#include <vector>
#include <map>
#include "../llama/llama.h"
#include "../llama/mtmd.h"
#include "../llama/mtmd-helper.h"

#define TAG "SsAi"

namespace {

struct Api {
    decltype(&llama_backend_init) backend_init = nullptr;
    decltype(&llama_log_set) log_set = nullptr;
    decltype(&llama_model_default_params) model_default_params = nullptr;
    decltype(&llama_context_default_params) context_default_params = nullptr;
    decltype(&llama_model_load_from_file) model_load = nullptr;
    decltype(&llama_model_free) model_free = nullptr;
    decltype(&llama_init_from_model) init_from_model = nullptr;
    decltype(&llama_free) free_ctx = nullptr;
    decltype(&llama_model_get_vocab) get_vocab = nullptr;
    decltype(&llama_vocab_n_tokens) n_tokens = nullptr;
    decltype(&llama_vocab_is_eog) is_eog = nullptr;
    decltype(&llama_tokenize) tokenize = nullptr;
    decltype(&llama_token_to_piece) to_piece = nullptr;
    decltype(&llama_batch_init) batch_init = nullptr;
    decltype(&llama_batch_free) batch_free = nullptr;
    decltype(&llama_decode) decode = nullptr;
    decltype(&llama_get_logits_ith) logits_ith = nullptr;
    decltype(&llama_get_memory) get_memory = nullptr;
    decltype(&llama_memory_seq_rm) seq_rm = nullptr;
    decltype(&llama_model_desc) model_desc = nullptr;
    decltype(&llama_model_size) model_size = nullptr;
    decltype(&ggml_backend_dev_count) dev_count = nullptr;
    decltype(&ggml_backend_dev_get) dev_get = nullptr;
    decltype(&ggml_backend_dev_name) dev_name = nullptr;
    decltype(&ggml_backend_dev_description) dev_desc = nullptr;
    decltype(&ggml_backend_dev_type) dev_type = nullptr;
    decltype(&ggml_backend_dev_memory) dev_memory = nullptr;
    // Qwen3-VL (owner 2026-12-03): shared prompt cells, the GGUF's chat template, a grammar per sequence
    decltype(&llama_memory_seq_cp) seq_cp = nullptr;
    decltype(&llama_model_chat_template) chat_template = nullptr;
    decltype(&llama_sampler_chain_default_params) chain_params = nullptr;
    decltype(&llama_sampler_chain_init) chain_init = nullptr;
    decltype(&llama_sampler_chain_add) chain_add = nullptr;
    decltype(&llama_sampler_init_grammar) init_grammar = nullptr;
    decltype(&llama_sampler_init_greedy) init_greedy = nullptr;
    decltype(&llama_sampler_sample) sample = nullptr;
    decltype(&llama_sampler_reset) sampler_reset = nullptr;
    decltype(&llama_sampler_free) sampler_free = nullptr;
};

// libmtmd.so (the vision part); optional: without it the app runs text only and says so
struct Mtmd {
    decltype(&mtmd_context_params_default) params_default = nullptr;
    decltype(&mtmd_init_from_file) init = nullptr;
    decltype(&mtmd_free) free_ctx = nullptr;
    decltype(&mtmd_support_vision) support_vision = nullptr;
    decltype(&mtmd_default_marker) marker = nullptr;
    decltype(&mtmd_bitmap_init) bitmap_init = nullptr;
    decltype(&mtmd_bitmap_free) bitmap_free = nullptr;
    decltype(&mtmd_input_chunks_init) chunks_init = nullptr;
    decltype(&mtmd_input_chunks_free) chunks_free = nullptr;
    decltype(&mtmd_tokenize) tokenize = nullptr;
    decltype(&mtmd_helper_eval_chunks) eval_chunks = nullptr;
};
Mtmd mt;
bool mtOk = false;
mtmd_context *vision = nullptr;
std::string visionInfo;
// one sampler chain (grammar + greedy) per sequence that has a grammar; key = context * 1000 + sequence
std::map<int, llama_sampler *> samplers;
std::map<int, std::string> samplerGbnf;

Api api;
bool libsOk = false;
std::string libsError;
llama_model *model = nullptr;
// two contexts on the one model: 0 = the agents (one sequence each), 1 = the planner (one long sequence)
llama_context *ctxs[2] = {nullptr, nullptr};
const llama_vocab *vocab = nullptr;
llama_batch batches[2]{};
int batchCap[2] = {0, 0};
std::string usedDevice;
std::mutex logMu;
std::deque<std::string> logLines;

void onLog(ggml_log_level level, const char *text, void *) {
    if (!text) return;
    __android_log_print(level >= GGML_LOG_LEVEL_ERROR ? ANDROID_LOG_ERROR : ANDROID_LOG_INFO, "SsAiLlama", "%s", text);
    std::lock_guard<std::mutex> g(logMu);
    logLines.emplace_back(text);
    while (logLines.size() > 600) logLines.pop_front();
}

template <class T> bool sym(void *h, const char *name, T &out, std::string &missing) {
    out = reinterpret_cast<T>(dlsym(h, name));
    if (!out) { missing += std::string(missing.empty() ? "" : ", ") + name; return false; }
    return true;
}

std::string jstr(JNIEnv *env, jstring s) {
    if (!s) return {};
    const char *c = env->GetStringUTFChars(s, nullptr);
    std::string r(c ? c : "");
    if (c) env->ReleaseStringUTFChars(s, c);
    return r;
}

}  // namespace

extern "C" {

// Opens libllama.so and the ggml libraries (from the app's own lib folder). "" = ok, else why not.
JNIEXPORT jstring JNICALL Java_com_solidsketchapp_app_ai_LlamaNative_openLibs(JNIEnv *env, jclass) {
    if (libsOk) return env->NewStringUTF("");
    void *base = dlopen("libggml-base.so", RTLD_NOW | RTLD_GLOBAL);
    void *ll = dlopen("libllama.so", RTLD_NOW | RTLD_GLOBAL);
    if (!base || !ll) {
        const char *e = dlerror();
        libsError = std::string("llama.cpp libraries not in this APK (") + (e ? e : "dlopen failed") + ")";
        return env->NewStringUTF(libsError.c_str());
    }
    std::string missing;
    sym(ll, "llama_backend_init", api.backend_init, missing);
    sym(ll, "llama_log_set", api.log_set, missing);
    sym(ll, "llama_model_default_params", api.model_default_params, missing);
    sym(ll, "llama_context_default_params", api.context_default_params, missing);
    sym(ll, "llama_model_load_from_file", api.model_load, missing);
    sym(ll, "llama_model_free", api.model_free, missing);
    sym(ll, "llama_init_from_model", api.init_from_model, missing);
    sym(ll, "llama_free", api.free_ctx, missing);
    sym(ll, "llama_model_get_vocab", api.get_vocab, missing);
    sym(ll, "llama_vocab_n_tokens", api.n_tokens, missing);
    sym(ll, "llama_vocab_is_eog", api.is_eog, missing);
    sym(ll, "llama_tokenize", api.tokenize, missing);
    sym(ll, "llama_token_to_piece", api.to_piece, missing);
    sym(ll, "llama_batch_init", api.batch_init, missing);
    sym(ll, "llama_batch_free", api.batch_free, missing);
    sym(ll, "llama_decode", api.decode, missing);
    sym(ll, "llama_get_logits_ith", api.logits_ith, missing);
    sym(ll, "llama_get_memory", api.get_memory, missing);
    sym(ll, "llama_memory_seq_rm", api.seq_rm, missing);
    sym(ll, "llama_model_desc", api.model_desc, missing);
    sym(ll, "llama_model_size", api.model_size, missing);
    sym(base, "ggml_backend_dev_count", api.dev_count, missing);
    sym(base, "ggml_backend_dev_get", api.dev_get, missing);
    sym(base, "ggml_backend_dev_name", api.dev_name, missing);
    sym(base, "ggml_backend_dev_description", api.dev_desc, missing);
    sym(base, "ggml_backend_dev_type", api.dev_type, missing);
    sym(base, "ggml_backend_dev_memory", api.dev_memory, missing);
    sym(ll, "llama_memory_seq_cp", api.seq_cp, missing);
    sym(ll, "llama_model_chat_template", api.chat_template, missing);
    sym(ll, "llama_sampler_chain_default_params", api.chain_params, missing);
    sym(ll, "llama_sampler_chain_init", api.chain_init, missing);
    sym(ll, "llama_sampler_chain_add", api.chain_add, missing);
    sym(ll, "llama_sampler_init_grammar", api.init_grammar, missing);
    sym(ll, "llama_sampler_init_greedy", api.init_greedy, missing);
    sym(ll, "llama_sampler_sample", api.sample, missing);
    sym(ll, "llama_sampler_reset", api.sampler_reset, missing);
    sym(ll, "llama_sampler_free", api.sampler_free, missing);
    if (void *m = dlopen("libmtmd.so", RTLD_NOW | RTLD_GLOBAL)) {
        std::string mm;
        sym(m, "mtmd_context_params_default", mt.params_default, mm);
        sym(m, "mtmd_init_from_file", mt.init, mm);
        sym(m, "mtmd_free", mt.free_ctx, mm);
        sym(m, "mtmd_support_vision", mt.support_vision, mm);
        sym(m, "mtmd_default_marker", mt.marker, mm);
        sym(m, "mtmd_bitmap_init", mt.bitmap_init, mm);
        sym(m, "mtmd_bitmap_free", mt.bitmap_free, mm);
        sym(m, "mtmd_input_chunks_init", mt.chunks_init, mm);
        sym(m, "mtmd_input_chunks_free", mt.chunks_free, mm);
        sym(m, "mtmd_tokenize", mt.tokenize, mm);
        sym(m, "mtmd_helper_eval_chunks", mt.eval_chunks, mm);
        mtOk = mm.empty();
        if (!mtOk) visionInfo = "libmtmd.so lacks: " + mm;
    } else {
        const char *e = dlerror();
        visionInfo = std::string("libmtmd.so not in this APK (") + (e ? e : "dlopen failed") + ")";
    }
    if (!missing.empty()) {
        libsError = "llama.cpp libraries lack: " + missing;
        return env->NewStringUTF(libsError.c_str());
    }
    api.log_set(onLog, nullptr);
    api.backend_init();
    libsOk = true;
    return env->NewStringUTF("");
}

// The compute devices llama.cpp sees: one line each, "name\tdescription\ttype\tfreeMB\ttotalMB".
JNIEXPORT jstring JNICALL Java_com_solidsketchapp_app_ai_LlamaNative_devices(JNIEnv *env, jclass) {
    if (!libsOk) return env->NewStringUTF("");
    std::string out;
    for (size_t i = 0; i < api.dev_count(); i++) {
        ggml_backend_dev_t d = api.dev_get(i);
        size_t fr = 0, tot = 0;
        api.dev_memory(d, &fr, &tot);
        const char *t = "?";
        switch (api.dev_type(d)) {
            case GGML_BACKEND_DEVICE_TYPE_CPU: t = "CPU"; break;
            case GGML_BACKEND_DEVICE_TYPE_GPU: t = "GPU"; break;
            case GGML_BACKEND_DEVICE_TYPE_IGPU: t = "IGPU"; break;
            case GGML_BACKEND_DEVICE_TYPE_ACCEL: t = "ACCEL"; break;
            default: break;
        }
        out += std::string(api.dev_name(d)) + "\t" + api.dev_desc(d) + "\t" + t + "\t" + std::to_string(fr >> 20) + "\t" +
               std::to_string(tot >> 20) + "\n";
    }
    return env->NewStringUTF(out.c_str());
}

static llama_context *makeCtx(int nSeq, int nCtxTotal, int nBatch, int nThreads) {
    llama_context_params cp = api.context_default_params();
    cp.n_seq_max = (uint32_t) nSeq;
    cp.n_ctx = (uint32_t) nCtxTotal;
    cp.n_batch = (uint32_t) nBatch;
    cp.n_ubatch = (uint32_t) (nBatch < 512 ? nBatch : 512);
    cp.n_threads = nThreads; cp.n_threads_batch = nThreads;
    // Qwen3-VL-4B's cache is 144 KiB per token: ONE shared pool of nCtxTotal cells for all sequences (each still attends
    // only to its own tokens), so the system prompt is held once and copied to every agent (llama_memory_seq_cp)
    cp.kv_unified = true;
    cp.no_perf = true;
    return api.init_from_model(model, cp);
}

// Loads the model once. device: "npu" (the Hexagon device, all layers), "cpu", or "auto" (NPU if there is one).
// Context 0: nSeq sequences (the agents and the shared prompt) in ONE pool of nCtx cells; context 1: the planner, one
// sequence of planCtx tokens. mmproj: the vision part ("" = text only; a failure there leaves the text model working).
// "" = ok, else why not.
JNIEXPORT jstring JNICALL Java_com_solidsketchapp_app_ai_LlamaNative_load(JNIEnv *env, jclass, jstring jpath, jstring jmmproj,
                                                                        jint nSeq, jint nCtx, jint nBatch, jint nThreads,
                                                                        jstring jdev, jint planCtx) {
    if (!libsOk) return env->NewStringUTF(libsError.empty() ? "libraries not opened" : libsError.c_str());
    if (ctxs[0]) return env->NewStringUTF("");
    std::string path = jstr(env, jpath), dev = jstr(env, jdev);
    ggml_backend_dev_t htp = nullptr;
    for (size_t i = 0; i < api.dev_count(); i++) {
        ggml_backend_dev_t d = api.dev_get(i);
        std::string n = api.dev_name(d);
        if (n.rfind("HTP", 0) == 0) { htp = d; break; }
    }
    llama_model_params mp = api.model_default_params();
    static ggml_backend_dev_t devs[2] = {nullptr, nullptr};
    if (dev == "cpu" || (dev == "auto" && !htp)) {
        mp.n_gpu_layers = 0;
        devs[0] = nullptr; mp.devices = devs;
        usedDevice = "CPU";
    } else {
        if (!htp) return env->NewStringUTF("no Hexagon NPU device (HTP) found by llama.cpp");
        devs[0] = htp; devs[1] = nullptr;
        mp.devices = devs;
        mp.n_gpu_layers = 999;
        usedDevice = std::string("NPU ") + api.dev_name(htp) + " (" + api.dev_desc(htp) + ")";
    }
    model = api.model_load(path.c_str(), mp);
    if (!model) return env->NewStringUTF(("llama.cpp could not load " + path).c_str());
    vocab = api.get_vocab(model);
    ctxs[0] = makeCtx(nSeq, nCtx, nBatch, nThreads);
    ctxs[1] = ctxs[0] ? makeCtx(1, planCtx, nBatch, nThreads) : nullptr;
    if (!ctxs[0] || !ctxs[1]) {
        for (auto &c : ctxs) if (c) { api.free_ctx(c); c = nullptr; }
        api.model_free(model); model = nullptr;
        return env->NewStringUTF("llama.cpp could not make the contexts (memory?)");
    }
    for (int i = 0; i < 2; i++) { batchCap[i] = nBatch; batches[i] = api.batch_init(nBatch, 0, 1); }
    std::string mmproj = jstr(env, jmmproj);
    if (!mmproj.empty() && mtOk) {
        mtmd_context_params p = mt.params_default();
        p.use_gpu = false;  // the vision encoder on the CPU (the Hexagon backend may not run its convolutions)
        p.n_threads = nThreads;
        p.print_timings = false;
        p.warmup = false;
        p.image_max_tokens = 256;  // at most 256 image tokens (about 512 px) per picture
        vision = mt.init(mmproj.c_str(), model, p);
        visionInfo = vision && mt.support_vision(vision) ? "vision: " + mmproj + " (CPU)" : "vision: could not load " + mmproj;
    } else if (!mmproj.empty() && visionInfo.empty()) {
        visionInfo = "vision: libmtmd.so not opened";
    } else if (mmproj.empty()) {
        visionInfo = "vision: no mmproj file (text only)";
    }
    return env->NewStringUTF("");
}

// The chat template inside the GGUF ("" if none).
JNIEXPORT jstring JNICALL Java_com_solidsketchapp_app_ai_LlamaNative_chatTemplate(JNIEnv *env, jclass) {
    const char *t = model ? api.chat_template(model, nullptr) : nullptr;
    return env->NewStringUTF(t ? t : "");
}

// "vision: ..." (loaded, or why not).
JNIEXPORT jstring JNICALL Java_com_solidsketchapp_app_ai_LlamaNative_vision(JNIEnv *env, jclass) {
    return env->NewStringUTF(visionInfo.c_str());
}

// Copies sequence src's cells to dst (shared cells: no extra memory).
JNIEXPORT void JNICALL Java_com_solidsketchapp_app_ai_LlamaNative_seqCp(JNIEnv *, jclass, jint c, jint src, jint dst) {
    if (c < 0 || c > 1 || !ctxs[c]) return;
    api.seq_cp(api.get_memory(ctxs[c]), src, dst, -1, -1);
}

// A GBNF grammar for sequence seq's next answer (grammar + greedy); "" = none. The same text again only resets it.
// false = the grammar could not be made (the sequence then writes freely).
JNIEXPORT jboolean JNICALL Java_com_solidsketchapp_app_ai_LlamaNative_grammar(JNIEnv *env, jclass, jint c, jint seq, jstring jg) {
    int key = c * 1000 + seq;
    std::string g = jstr(env, jg);
    auto it = samplers.find(key);
    if (it != samplers.end() && !g.empty() && samplerGbnf[key] == g) { api.sampler_reset(it->second); return JNI_TRUE; }
    if (it != samplers.end()) { api.sampler_free(it->second); samplers.erase(it); samplerGbnf.erase(key); }
    if (g.empty() || !vocab) return g.empty() ? JNI_TRUE : JNI_FALSE;
    llama_sampler *gr = nullptr;
    try { gr = api.init_grammar(vocab, g.c_str(), "root"); } catch (...) { gr = nullptr; }
    if (!gr) return JNI_FALSE;
    llama_sampler *ch = api.chain_init(api.chain_params());
    api.chain_add(ch, gr);
    api.chain_add(ch, api.init_greedy());
    samplers[key] = ch; samplerGbnf[key] = g;
    return JNI_TRUE;
}

// The next token of sequence seq after batch row i (-1 = the last logits): through its grammar if it has one, else the
// most likely token. -2 = the grammar allowed nothing.
JNIEXPORT jint JNICALL Java_com_solidsketchapp_app_ai_LlamaNative_sample(JNIEnv *, jclass, jint c, jint i, jint seq) {
    if (c < 0 || c > 1 || !ctxs[c]) return -1;
    auto it = samplers.find(c * 1000 + seq);
    if (it != samplers.end()) {
        try { return api.sample(it->second, ctxs[c], i); } catch (...) { return -2; }
    }
    const float *l = api.logits_ith(ctxs[c], i);
    if (!l) return -1;
    int nv = api.n_tokens(vocab), best = 0;
    for (int k = 1; k < nv; k++) if (l[k] > l[best]) best = k;
    return best;
}

// A turn with a picture: text holds the media marker; rgb is nx*ny*3 bytes. The picture goes ONLY into sequence seq,
// from position pos. Returns the next position (M-RoPE: a picture takes fewer positions than tokens), or < 0.
JNIEXPORT jint JNICALL Java_com_solidsketchapp_app_ai_LlamaNative_image(JNIEnv *env, jclass, jint c, jint seq, jint pos,
                                                                       jstring jtext, jbyteArray jrgb, jint nx, jint ny) {
    if (c < 0 || c > 1 || !ctxs[c]) return -101;
    if (!vision) return -102;
    std::string text = jstr(env, jtext);
    jsize n = env->GetArrayLength(jrgb);
    if (n != nx * ny * 3) return -103;
    std::vector<unsigned char> rgb(n);
    env->GetByteArrayRegion(jrgb, 0, n, reinterpret_cast<jbyte *>(rgb.data()));
    mtmd_bitmap *bmp = mt.bitmap_init((uint32_t) nx, (uint32_t) ny, rgb.data());
    mtmd_input_chunks *chunks = mt.chunks_init();
    mtmd_input_text in{text.c_str(), text.size(), false, true};
    const mtmd_bitmap *bmps[1] = {bmp};
    int rc;
    llama_pos next = pos;
    try {
        rc = mt.tokenize(vision, chunks, &in, bmps, 1);
        if (rc == 0) rc = mt.eval_chunks(vision, ctxs[c], chunks, pos, seq, batchCap[c], true, &next);
    } catch (...) { rc = 99; }
    mt.chunks_free(chunks);
    mt.bitmap_free(bmp);
    return rc == 0 ? (jint) next : (jint) (rc > 0 ? -rc - 200 : rc - 200);
}

// The media marker the text must hold where the picture goes.
JNIEXPORT jstring JNICALL Java_com_solidsketchapp_app_ai_LlamaNative_marker(JNIEnv *env, jclass) {
    return env->NewStringUTF(mtOk ? mt.marker() : "<__media__>");
}

JNIEXPORT jstring JNICALL Java_com_solidsketchapp_app_ai_LlamaNative_info(JNIEnv *env, jclass) {
    if (!model) return env->NewStringUTF("");
    char buf[256] = {0};
    api.model_desc(model, buf, sizeof buf);
    std::string s = std::string(buf) + "\t" + std::to_string(api.model_size(model) >> 20) + " MB\t" + usedDevice;
    return env->NewStringUTF(s.c_str());
}

// Text to tokens (special tokens such as <|im_start|> parsed).
JNIEXPORT jintArray JNICALL Java_com_solidsketchapp_app_ai_LlamaNative_tokenize(JNIEnv *env, jclass, jstring jtext) {
    std::string t = jstr(env, jtext);
    std::vector<llama_token> out(t.size() + 16);
    int n = api.tokenize(vocab, t.c_str(), (int32_t) t.size(), out.data(), (int32_t) out.size(), false, true);
    if (n < 0) { out.resize(-n); n = api.tokenize(vocab, t.c_str(), (int32_t) t.size(), out.data(), (int32_t) out.size(), false, true); }
    if (n < 0) n = 0;
    jintArray a = env->NewIntArray(n);
    env->SetIntArrayRegion(a, 0, n, reinterpret_cast<const jint *>(out.data()));
    return a;
}

// One decode step: token i at position pos[i] of sequence seq[i]; logits wanted where want[i]. 0 = ok.
JNIEXPORT jint JNICALL Java_com_solidsketchapp_app_ai_LlamaNative_decode(JNIEnv *env, jclass, jint c, jintArray jtok,
                                                                        jintArray jpos, jintArray jseq, jbooleanArray jwant) {
    if (c < 0 || c > 1 || !ctxs[c]) return -101;
    jsize n = env->GetArrayLength(jtok);
    if (n <= 0 || n > batchCap[c]) return -100;
    llama_batch &batch = batches[c];
    std::vector<jint> tok(n), pos(n), seq(n);
    std::vector<jboolean> want(n);
    env->GetIntArrayRegion(jtok, 0, n, tok.data());
    env->GetIntArrayRegion(jpos, 0, n, pos.data());
    env->GetIntArrayRegion(jseq, 0, n, seq.data());
    env->GetBooleanArrayRegion(jwant, 0, n, want.data());
    batch.n_tokens = n;
    for (int i = 0; i < n; i++) {
        batch.token[i] = tok[i]; batch.pos[i] = pos[i];
        batch.n_seq_id[i] = 1; batch.seq_id[i][0] = seq[i];
        batch.logits[i] = want[i] ? 1 : 0;
    }
    return api.decode(ctxs[c], batch);
}

JNIEXPORT jboolean JNICALL Java_com_solidsketchapp_app_ai_LlamaNative_isEog(JNIEnv *, jclass, jint t) {
    return api.is_eog(vocab, t) ? JNI_TRUE : JNI_FALSE;
}

// A token's text bytes (control tokens give nothing). Bytes, as one character can span tokens.
JNIEXPORT jbyteArray JNICALL Java_com_solidsketchapp_app_ai_LlamaNative_piece(JNIEnv *env, jclass, jint t) {
    char buf[256];
    int n = api.to_piece(vocab, t, buf, sizeof buf, 0, false);
    if (n < 0) n = 0;
    jbyteArray a = env->NewByteArray(n);
    env->SetByteArrayRegion(a, 0, n, reinterpret_cast<const jbyte *>(buf));
    return a;
}

// Forgets sequence seq from position p0 on (p0 = 0: the whole agent).
JNIEXPORT jboolean JNICALL Java_com_solidsketchapp_app_ai_LlamaNative_seqRm(JNIEnv *, jclass, jint c, jint seq, jint p0) {
    if (c < 0 || c > 1 || !ctxs[c]) return JNI_FALSE;
    return api.seq_rm(api.get_memory(ctxs[c]), seq, p0, -1) ? JNI_TRUE : JNI_FALSE;
}

// The last lines llama.cpp and ggml wrote (which devices took the layers, the Hexagon set-up).
JNIEXPORT jstring JNICALL Java_com_solidsketchapp_app_ai_LlamaNative_log(JNIEnv *env, jclass) {
    std::lock_guard<std::mutex> g(logMu);
    std::string s;
    for (auto &l : logLines) s += l;
    return env->NewStringUTF(s.c_str());
}

JNIEXPORT void JNICALL Java_com_solidsketchapp_app_ai_LlamaNative_free(JNIEnv *, jclass) {
    for (auto &kv : samplers) api.sampler_free(kv.second);
    samplers.clear(); samplerGbnf.clear();
    if (vision) { mt.free_ctx(vision); vision = nullptr; }
    for (int i = 0; i < 2; i++) {
        if (batchCap[i]) { api.batch_free(batches[i]); batchCap[i] = 0; }
        if (ctxs[i]) { api.free_ctx(ctxs[i]); ctxs[i] = nullptr; }
    }
    if (model) { api.model_free(model); model = nullptr; }
}

}  // extern "C"
