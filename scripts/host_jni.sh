#!/usr/bin/env bash
# Builds build/host/jni/libsscore_jni.so: the app's JNI glue + sscore for this Linux PC, so JVM tests (AiPartsTest, the
# ai_loop harness) call the SAME geometry code as the APK (SsNative / SsMove). No OCCT (fillet/STEP are not used by the AI).
# Needs: bash scripts/fetch_deps.sh, a JDK (JAVA_HOME or javac on PATH), clang++. Safe to run again (builds into .tmp).
set -euo pipefail
cd "$(dirname "$0")/.."
[ "$(uname -s)" = Linux ] || { echo "Linux only (the cloud sessions / CI)"; exit 1; }
for d in cgal boost manifold clipper2; do [ -f third_party/$d/.done ] || { echo "run: bash scripts/fetch_deps.sh"; exit 1; }; done
JH=${JAVA_HOME:-$(dirname "$(dirname "$(readlink -f "$(command -v javac)")")")}
OUT=build/host/jni; mkdir -p $OUT/stub/android build/host/jni-obj logs
printf '#pragma once\n#include <cstdio>\n#define ANDROID_LOG_INFO 4\n#define ANDROID_LOG_WARN 5\n#define ANDROID_LOG_ERROR 6\n#define ANDROID_LOG_DEBUG 3\n#define __android_log_print(p,t,...) (std::fprintf(stderr,__VA_ARGS__),std::fprintf(stderr,"\\n"),0)\n' > $OUT/stub/android/log.h
MF_DEFS=(-DMANIFOLD_PAR=-1 -DMANIFOLD_NO_IOSTREAM -DMANIFOLD_NO_FILESYSTEM)
INC=(-Isscore/include -Isscore/src -I$OUT/stub -I"$JH/include" -I"$JH/include/linux" -isystem third_party/cgal/include
     -isystem third_party/clipper2/include -isystem third_party/boost -isystem third_party/manifold/include)
SRC=(sscore/src/*.cpp third_party/manifold/src/*.cpp third_party/manifold/src/cross_section/cross_section.cpp third_party/clipper2/src/*.cpp
     app/src/main/cpp/sscore_jni.cpp app/src/main/cpp/sscore_view_jni.cpp app/src/main/cpp/sscore_sketch_jni.cpp
     app/src/main/cpp/sscore_faces_jni.cpp app/src/main/cpp/sscore_file_jni.cpp app/src/main/cpp/sscore_sky_jni.cpp app/src/main/cpp/sscore_clay_jni.cpp)
OBJS=()
pids=()
for s in "${SRC[@]}"; do
  o=build/host/jni-obj/$(echo "$s" | tr '/' '_' ).o
  OBJS+=("$o")
  if [ ! -f "$o" ] || [ "$s" -nt "$o" ] || [ -n "$(find sscore/include sscore/src -newer "$o" \( -name '*.h' -o -name '*.hpp' -o -name '*.inc' \) | head -1)" ]; then
    ( clang++ -std=c++17 -O2 -fPIC -w -DCGAL_DISABLE_GMP=1 "${MF_DEFS[@]}" "${INC[@]}" -c "$s" -o "$o.tmp" >> logs/host_jni.log 2>&1 && mv "$o.tmp" "$o" ) &
    pids+=($!)
    while [ "$(jobs -rp | wc -l)" -ge "${JOBS:-3}" ]; do sleep 1; done
  fi
done
for p in "${pids[@]}"; do wait "$p" || { tail -30 logs/host_jni.log; echo "PROBLEM: compile failed"; exit 1; }; done
clang++ -shared -o $OUT/libsscore_jni.so.tmp "${OBJS[@]}" -lz && mv $OUT/libsscore_jni.so.tmp $OUT/libsscore_jni.so
echo "OK $OUT/libsscore_jni.so"
