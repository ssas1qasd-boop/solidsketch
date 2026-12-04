#!/usr/bin/env bash
# Builds and runs the sscore geometry tests on this PC (same sources and flags as the Android build: C++17, -O2,
# CGAL_DISABLE_GMP=1, Manifold without TBB). Needs: bash scripts/fetch_deps.sh and bash scripts/fetch_host_toolchain.sh
# Usage: scripts/host_tests.sh [timeout_seconds=30] [case_index...]     Log: logs/host_tests.log
#        scripts/host_tests.sh --bench [timeout_seconds=120]            Log: logs/host_bench.log (Markdown table)
set -euo pipefail
cd "$(dirname "$0")/.."
# Windows PC: the portable llvm-mingw clang; Linux (cloud sessions): the system clang++, linked without -static
ZLIB=()   # step 7.1: the golden .ss files are gzipped; read where the host has zlib (else that check is not run)
if [ "$(uname -s)" = Linux ]; then
  CXX=clang++; STATIC=()
  [ -f /usr/include/zlib.h ] && ZLIB=(-DSS_HAVE_ZLIB -lz)
else
  CXX=third_party/llvm-mingw/bin/clang++.exe; STATIC=(-static)
  [ -f third_party/llvm-mingw/.done ] || { echo "run: bash scripts/fetch_host_toolchain.sh"; exit 1; }
fi
for d in cgal boost manifold clipper2; do [ -f third_party/$d/.done ] || { echo "run: bash scripts/fetch_deps.sh"; exit 1; }; done
mkdir -p build/host/manifold logs

# Manifold: compiled once per source into cached objects (third_party does not change between runs)
MF_DEFS=(-DMANIFOLD_PAR=-1 -DMANIFOLD_NO_IOSTREAM -DMANIFOLD_NO_FILESYSTEM)   # no TBB, no OBJ file I/O
MF_FLAGS=(-std=c++17 -O2 "${MF_DEFS[@]}" -Ithird_party/manifold/include -Ithird_party/clipper2/include)
MF_OBJS=()
# M10 Fix 2: Manifold with CrossSection, and Clipper2 (the same copy as the APK)
for src in third_party/manifold/src/*.cpp third_party/manifold/src/cross_section/cross_section.cpp third_party/clipper2/src/*.cpp; do
  obj=build/host/manifold/$(basename "${src%.cpp}").o
  if [ ! -f "$obj" ] || [ "$src" -nt "$obj" ]; then
    echo "compiling $src"
    "$CXX" "${MF_FLAGS[@]}" -c "$src" -o "$obj.tmp" || { echo "PROBLEM: $src does not compile"; exit 1; }
    mv "$obj.tmp" "$obj"
  fi
  MF_OBJS+=("$obj")
done

if [ "${1:-}" = "--bench" ]; then
  shift; MAIN=tests/host/run_bench.cpp; OUT=build/host/sscore_bench.exe; LOG=logs/host_bench.log
else
  MAIN=tests/host/run_tests.cpp; OUT=build/host/sscore_tests.exe; LOG=logs/host_tests.log
fi
SRC=(sscore/src/*.cpp "$MAIN")
newest=$(ls -t "${SRC[@]}" sscore/include/*.h sscore/src/*.hpp sscore/src/*.inc "${MF_OBJS[@]}" | head -1)  # M10: .inc and sscore_sky.h too; a patched Manifold object relinks
if [ ! -f "$OUT" ] || [ "$newest" -nt "$OUT" ]; then
  echo "compiling (CGAL takes a minute)..."
  "$CXX" -std=c++17 -O2 -DCGAL_DISABLE_GMP=1 -DSS_HOST_TESTS "${MF_DEFS[@]}" -Isscore/include -isystem third_party/cgal/include -isystem third_party/clipper2/include \
    -isystem third_party/boost -isystem third_party/manifold/include \
    "${SRC[@]}" "${MF_OBJS[@]}" "${ZLIB[@]}" -o "$OUT.tmp.exe" "${STATIC[@]}" > logs/host_tests_build.log 2>&1 \
    || { tail -30 logs/host_tests_build.log; exit 1; }
  mv "$OUT.tmp.exe" "$OUT"
fi
"$OUT" "$@" 2>&1 | tee "$LOG"
