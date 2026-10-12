#!/usr/bin/env bash
# Builds and runs the sscore geometry tests on this PC (same sources and flags as the Android build: C++17, -O2,
# CGAL_DISABLE_GMP=1). Needs: bash scripts/fetch_deps.sh and bash scripts/fetch_host_toolchain.sh
# Usage: scripts/host_tests.sh [timeout_seconds=30] [case_index...]     Log: logs/host_tests.log
set -euo pipefail
cd "$(dirname "$0")/.."
CXX=third_party/llvm-mingw/bin/clang++.exe
[ -f third_party/llvm-mingw/.done ] || { echo "run: bash scripts/fetch_host_toolchain.sh"; exit 1; }
[ -f third_party/cgal/.done ] && [ -f third_party/boost/.done ] || { echo "run: bash scripts/fetch_deps.sh"; exit 1; }
mkdir -p build/host logs
OUT=build/host/sscore_tests.exe
SRC=(sscore/src/*.cpp tests/host/run_tests.cpp)
newest=$(ls -t "${SRC[@]}" sscore/include/sscore.h sscore/src/*.hpp | head -1)
if [ ! -f "$OUT" ] || [ "$newest" -nt "$OUT" ]; then
  echo "compiling (CGAL takes a minute)..."
  "$CXX" -std=c++17 -O2 -DCGAL_DISABLE_GMP=1 -Isscore/include -isystem third_party/cgal/include -isystem third_party/boost \
    "${SRC[@]}" -o "$OUT.tmp.exe" -static 2>&1 | tee logs/host_tests_build.log
  mv "$OUT.tmp.exe" "$OUT"
fi
"$OUT" "$@" 2>&1 | tee logs/host_tests.log
