// NPU LoRA per role (owner 2026-12-07), DEBUG builds only: Qualcomm Genie (QAIRT 2.52, libGenie.so, "AI Stack License",
// object code inside our app only) for the team's role adapters on the Snapdragon NPU. JNI class
// com.solidsketchapp.app.ai.SsGenie. libGenie.so is opened with dlopen, so the app starts where it is missing; the
// function types come from the SDK's own GenieDialog.h (scripts/fetch_genie.sh), so a signature change fails the build.
#include <jni.h>
#include <dlfcn.h>
#include <android/log.h>
#include <mutex>
#include <string>
#include <deque>
#include <cstdarg>
#include <cstdio>
#include "ss_log_keep.h"
#include "ss_stderr_tap.h"
#include <vector>
#include "GenieLog.h"
#include "GenieCommon.h"
#include "GenieDialog.h"

#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, "SsGenie", __VA_ARGS__)

namespace {
std::mutex mu;
void* lib = nullptr;
GenieDialogConfig_Handle_t cfg = nullptr;
GenieDialog_Handle_t dlg = nullptr;
std::string err;
long last_apply_us = 0, last_query_ms = 0, last_pieces = 0;

#define GENIE_FN(n) decltype(&n) p_##n = nullptr;
GENIE_FN(GenieDialogConfig_createFromJson)
GENIE_FN(GenieDialogConfig_free)
GENIE_FN(GenieDialog_create)
GENIE_FN(GenieDialog_query)
GENIE_FN(GenieDialog_reset)
GENIE_FN(GenieDialog_applyLora)
GENIE_FN(GenieDialog_free)
GENIE_FN(GenieLog_create)
GENIE_FN(GenieLog_free)
GENIE_FN(GenieDialogConfig_bindLogger)
GenieLog_Handle_t logh = nullptr;
SsLogKeep ss_log_keep = SsLogKeep::all();   // owner 2026-12-11 12:33 UTC: the whole log of each load, no line cut
std::mutex logmu;
void on_log(const GenieLog_Handle_t, const char* fmt, GenieLog_Level_t level, uint64_t, va_list args) {
    // owner 2026-12-09: no line is cut (the old 1024-byte buffer cut the QnnDsp line) and 2000 lines are kept
    va_list again; va_copy(again, args); int n = vsnprintf(nullptr, 0, fmt ? fmt : "", again); va_end(again);
    std::string b(n > 0 ? n : 0, '\0'); if (n > 0) vsnprintf(&b[0], n + 1, fmt ? fmt : "", args);
    std::lock_guard<std::mutex> g(logmu); ss_log_keep.add((int) level, b);
    // not mirrored to logcat any more: thousands of verbose lines pushed the QnnDsp/adsprpc lines out of logcat's buffer,
    // and the app now reads its own logcat into genie-log.txt
}
void note(const std::string& t) { std::lock_guard<std::mutex> g(logmu); ss_log_keep.note(t); LOGI("%s", t.c_str()); }
long now_ms() { struct timespec t{}; clock_gettime(CLOCK_MONOTONIC, &t); return (long) (t.tv_sec * 1000L + t.tv_nsec / 1000000L); }
decltype(&GenieDialog_signal) p_GenieDialog_signal = nullptr;   // optional (abort after maxTokens)

bool open_lib() {
    if (lib) return true;
    lib = dlopen("libGenie.so", RTLD_NOW | RTLD_LOCAL);
    if (!lib) { const char* e = dlerror(); err = std::string("dlopen libGenie.so: ") + (e ? e : "?"); return false; }
#define GENIE_SYM(n) p_##n = reinterpret_cast<decltype(p_##n)>(dlsym(lib, #n)); if (!p_##n) { err = "missing " #n; return false; }
    GENIE_SYM(GenieDialogConfig_createFromJson) GENIE_SYM(GenieDialogConfig_free) GENIE_SYM(GenieDialog_create)
    GENIE_SYM(GenieDialog_query) GENIE_SYM(GenieDialog_reset) GENIE_SYM(GenieDialog_applyLora) GENIE_SYM(GenieDialog_free)
    p_GenieLog_create = reinterpret_cast<decltype(p_GenieLog_create)>(dlsym(lib, "GenieLog_create"));   // optional
    p_GenieLog_free = reinterpret_cast<decltype(p_GenieLog_free)>(dlsym(lib, "GenieLog_free"));
    p_GenieDialogConfig_bindLogger = reinterpret_cast<decltype(p_GenieDialogConfig_bindLogger)>(dlsym(lib, "GenieDialogConfig_bindLogger"));
    p_GenieDialog_signal = reinterpret_cast<decltype(p_GenieDialog_signal)>(dlsym(lib, "GenieDialog_signal"));
    return true;
}

void release() {
    if (dlg && p_GenieDialog_free) p_GenieDialog_free(dlg);
    if (cfg && p_GenieDialogConfig_free) p_GenieDialogConfig_free(cfg);
    dlg = nullptr; cfg = nullptr;
}

std::string jstr(JNIEnv* env, jstring s) {
    const char* c = env->GetStringUTFChars(s, nullptr); std::string r(c ? c : ""); env->ReleaseStringUTFChars(s, c); return r;
}

struct Answer { std::string text; int pieces = 0; int max = 0; bool stopped = false; };

void on_piece(const char* response, const GenieDialog_SentenceCode_t, const void* user) {
    auto* a = const_cast<Answer*>(static_cast<const Answer*>(user));
    if (response) a->text += response;
    if (++a->pieces >= a->max && !a->stopped && p_GenieDialog_signal) { a->stopped = true; p_GenieDialog_signal(dlg, GENIE_DIALOG_ACTION_ABORT); }
}
}  // namespace

extern "C" {
JNIEXPORT jstring JNICALL Java_com_solidsketchapp_app_ai_SsGenie_nLog(JNIEnv* env, jclass) {
    std::lock_guard<std::mutex> g(logmu); std::string r = "genie log lines seen: " + std::to_string(ss_log_keep.total()) + "\n" + ss_log_keep.dump();
    return env->NewStringUTF(r.c_str());
}

JNIEXPORT jboolean JNICALL Java_com_solidsketchapp_app_ai_SsGenie_load(JNIEnv* env, jclass, jstring json) {
    std::lock_guard<std::mutex> g(mu);
    release();
    { std::lock_guard<std::mutex> lg(logmu); ss_log_keep.clear(); }
    if (!open_lib()) { note("dlopen/dlsym: " + err); return JNI_FALSE; }
    // owner 2026-12-11 12:33 UTC: each Genie call checked and logged on its own, so the file names the call that returns -1
    std::string j = jstr(env, json);
    note("call 1 GenieLog_create (level VERBOSE, the highest): " + std::string(logh ? "already made" : (p_GenieLog_create ? "making it" : "not in libGenie.so")));
    if (!logh && p_GenieLog_create) { Genie_Status_t ls = p_GenieLog_create(nullptr, on_log, GENIE_LOG_LEVEL_VERBOSE, &logh);
        note("call 1 GenieLog_create status " + std::to_string((int) ls)); if (ls != GENIE_STATUS_SUCCESS) logh = nullptr; }
    // owner 2026-12-11 14:16 UTC: Genie writes why it fails only to stderr, which Android drops; catch it in the log
    std::vector<std::string> errl;
    SsStderrTap tap([&errl](const std::string& l) { std::lock_guard<std::mutex> lg(logmu); ss_log_keep.add(1, "STDERR " + l); errl.push_back(l); });
    note(std::string("stderr capture ") + (tap.active() ? "on" : "could not start"));
    long t = now_ms();
    Genie_Status_t s = p_GenieDialogConfig_createFromJson(j.c_str(), &cfg);
    note("call 2 GenieDialogConfig_createFromJson (" + std::to_string(j.size()) + " chars) status " + std::to_string((int) s) + " in " + std::to_string(now_ms() - t) + " ms");
    if (s != GENIE_STATUS_SUCCESS) { err = "GenieDialogConfig_createFromJson " + std::to_string(s); cfg = nullptr; return JNI_FALSE; }
    if (logh && p_GenieDialogConfig_bindLogger) { Genie_Status_t bs = p_GenieDialogConfig_bindLogger(cfg, logh); note("call 3 GenieDialogConfig_bindLogger status " + std::to_string((int) bs)); }
    else note("call 3 GenieDialogConfig_bindLogger: skipped (" + std::string(logh ? "not in libGenie.so" : "no logger") + ")");
    t = now_ms();
    s = p_GenieDialog_create(cfg, &dlg);
    tap.stop();
    note("call 4 GenieDialog_create status " + std::to_string((int) s) + " in " + std::to_string(now_ms() - t) + " ms");
    note("Genie stderr lines: " + std::to_string(errl.size()) + (errl.empty() ? "" : ", last: " + errl.back()));
    if (s != GENIE_STATUS_SUCCESS) { err = "GenieDialog_create " + std::to_string(s) + (errl.empty() ? "" : ": " + errl.back()); dlg = nullptr; release(); return JNI_FALSE; }
    LOGI("dialog created"); err.clear(); return JNI_TRUE;
}

JNIEXPORT jboolean JNICALL Java_com_solidsketchapp_app_ai_SsGenie_nReset(JNIEnv*, jclass) {
    std::lock_guard<std::mutex> g(mu);
    if (!dlg) { err = "no dialog"; return JNI_FALSE; }
    Genie_Status_t s = p_GenieDialog_reset(dlg);
    if (s != GENIE_STATUS_SUCCESS) { err = "GenieDialog_reset " + std::to_string(s); return JNI_FALSE; }
    return JNI_TRUE;
}

JNIEXPORT jboolean JNICALL Java_com_solidsketchapp_app_ai_SsGenie_nApplyLora(JNIEnv* env, jclass, jstring name) {
    std::lock_guard<std::mutex> g(mu);
    if (!dlg) { err = "no dialog"; return JNI_FALSE; }
    std::string n = jstr(env, name);
    struct timespec a{}, b{}; clock_gettime(CLOCK_MONOTONIC, &a);
    Genie_Status_t s = p_GenieDialog_applyLora(dlg, "primary", n.c_str());
    clock_gettime(CLOCK_MONOTONIC, &b);
    last_apply_us = (long) ((b.tv_sec - a.tv_sec) * 1000000L + (b.tv_nsec - a.tv_nsec) / 1000);
    LOGI("applyLora %s: status %d, %ld us", n.c_str(), (int) s, last_apply_us);
    if (s != GENIE_STATUS_SUCCESS) { err = "GenieDialog_applyLora " + n + " " + std::to_string(s); return JNI_FALSE; }
    return JNI_TRUE;
}

JNIEXPORT jstring JNICALL Java_com_solidsketchapp_app_ai_SsGenie_nQuery(JNIEnv* env, jclass, jstring prompt, jint maxTokens) {
    std::lock_guard<std::mutex> g(mu);
    if (!dlg) { err = "no dialog"; return nullptr; }
    std::string p = jstr(env, prompt);
    Answer a; a.max = maxTokens > 0 ? maxTokens : 200;
    struct timespec t0{}, t1{}; clock_gettime(CLOCK_MONOTONIC, &t0);
    Genie_Status_t s = p_GenieDialog_query(dlg, p.c_str(), GENIE_DIALOG_SENTENCE_COMPLETE, on_piece, &a);
    clock_gettime(CLOCK_MONOTONIC, &t1);
    last_query_ms = (long) ((t1.tv_sec - t0.tv_sec) * 1000L + (t1.tv_nsec - t0.tv_nsec) / 1000000L); last_pieces = a.pieces;
    LOGI("query %zu chars: status %d, %d pieces, %ld ms", p.size(), (int) s, a.pieces, last_query_ms);
    if (s != GENIE_STATUS_SUCCESS && !(a.stopped && !a.text.empty())) { err = "GenieDialog_query " + std::to_string(s); return nullptr; }
    return env->NewStringUTF(a.text.c_str());
}

// {last applyLora us, last query ms, pieces (tokens) of the last answer}: the owner reads them in the chat (no adb)
JNIEXPORT jlongArray JNICALL Java_com_solidsketchapp_app_ai_SsGenie_nStats(JNIEnv* env, jclass) {
    std::lock_guard<std::mutex> g(mu);
    jlong v[3] = {last_apply_us, last_query_ms, last_pieces};
    jlongArray r = env->NewLongArray(3); env->SetLongArrayRegion(r, 0, 3, v); return r;
}

JNIEXPORT jstring JNICALL Java_com_solidsketchapp_app_ai_SsGenie_nLastError(JNIEnv* env, jclass) {
    std::lock_guard<std::mutex> g(mu); return env->NewStringUTF(err.c_str());
}

JNIEXPORT void JNICALL Java_com_solidsketchapp_app_ai_SsGenie_free(JNIEnv*, jclass) {
    std::lock_guard<std::mutex> g(mu); release();
}
}
