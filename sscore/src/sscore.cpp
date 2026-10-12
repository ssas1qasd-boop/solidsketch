#include "sscore.h"

#include <cstdio>
#include <numeric>
#include <stdexcept>
#include <string>
#include <vector>

#define SSCORE_VERSION "0.1.0"

#if defined(__aarch64__)
#define SSCORE_ARCH "arm64-v8a"
#elif defined(__x86_64__)
#define SSCORE_ARCH "x86_64"
#elif defined(__arm__)
#define SSCORE_ARCH "armeabi-v7a"
#elif defined(__i386__)
#define SSCORE_ARCH "x86"
#else
#define SSCORE_ARCH "unknown"
#endif

extern "C" const char *sscore_version(void) { return SSCORE_VERSION; }

extern "C" int sscore_build_info(char *buf, int size) {
    std::string info = "sscore " SSCORE_VERSION " | " SSCORE_ARCH;
#if defined(__clang__)
    info += " | clang " + std::to_string(__clang_major__) + "." + std::to_string(__clang_minor__);
#endif
    info += " | C++" + std::to_string(__cplusplus / 100 % 100);
    if (buf && size > 0) std::snprintf(buf, static_cast<size_t>(size), "%s", info.c_str());
    return static_cast<int>(info.size());
}

extern "C" int sscore_selftest(void) {
    std::vector<int> v(100);
    std::iota(v.begin(), v.end(), 1);
    if (std::accumulate(v.begin(), v.end(), 0) != 5050) return 1;
    try {
        throw std::runtime_error("probe");
    } catch (const std::exception &e) {
        if (std::string(e.what()) != "probe") return 2;
    }
    return 0;
}
