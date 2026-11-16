#!/usr/bin/env bash
# Step 8.1 gate on this machine: mesh -> B-rep -> mesh on the corpus (tests/host/run_occt_tests.cpp).
# Needs: scripts/fetch_deps.sh, scripts/build_occt.sh (source) and scripts/build_occt_host.sh (host OCCT libraries).
# Usage: bash scripts/host_tests_occt.sh            Log: logs/host_occt.log (the Markdown table)
set -euo pipefail
cd "$(dirname "$0")/.."
for d in cgal boost manifold occt-host; do [ -f third_party/$d/.done ] || { echo "missing third_party/$d (see the header of this script)"; exit 1; }; done
ZLIB=(); [ -f /usr/include/zlib.h ] && ZLIB=(-DSS_HAVE_ZLIB -lz)
MF_DEFS=(-DMANIFOLD_PAR=-1 -DMANIFOLD_NO_IOSTREAM -DMANIFOLD_NO_FILESYSTEM)
MF_OBJS=(build/host/manifold/*.o)
[ -f "${MF_OBJS[0]}" ] || { echo "run scripts/host_tests.sh once first (it builds the Manifold objects)"; exit 1; }
O=third_party/occt-host
LIBS=(); for l in $O/lib/libTK*.so; do n=$(basename $l .so); LIBS+=(-l${n#lib}); done
OUT=build/host/sscore_occt_tests.exe
mkdir -p build/host logs
SRC=(sscore/src/*.cpp sscore/src/occt/brep.cpp tests/host/run_occt_tests.cpp)
newest=$(ls -t "${SRC[@]}" sscore/include/*.h sscore/src/*.hpp | head -1)
if [ ! -f "$OUT" ] || [ "$newest" -nt "$OUT" ]; then
  echo "compiling..."
  clang++ -std=c++17 -O2 -DCGAL_DISABLE_GMP=1 -DSS_HOST_TESTS "${MF_DEFS[@]}" -Isscore/include -isystem third_party/cgal/include \
    -isystem third_party/boost -isystem third_party/manifold/include -isystem $O/include/opencascade \
    "${SRC[@]}" "${MF_OBJS[@]}" "${ZLIB[@]}" -L$O/lib "${LIBS[@]}" -Wl,-rpath,$PWD/$O/lib -o "$OUT.tmp" > logs/host_occt_build.log 2>&1 \
    || { tail -40 logs/host_occt_build.log; exit 1; }
  mv "$OUT.tmp" "$OUT"
fi
"$OUT" "$@" 2>&1 | tee logs/host_occt.log
