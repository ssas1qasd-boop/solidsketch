#!/usr/bin/env bash
# Step 8.5: STEP export on this machine: write, read back, compare (tests/host/run_step_tests.cpp).
# Needs: scripts/fetch_deps.sh, scripts/build_occt.sh (source), scripts/build_occt_host.sh step (host OCCT with the STEP
# toolkits), and scripts/host_tests.sh run once (it builds the Manifold objects).
# Usage: bash scripts/host_tests_step.sh            Log: logs/host_step.log (the Markdown table)
set -euo pipefail
cd "$(dirname "$0")/.."
for d in cgal boost manifold occt-host; do [ -f third_party/$d/.done ] || { echo "missing third_party/$d (see the header of this script)"; exit 1; }; done
grep -q '^want=step' third_party/occt-host/.done || { echo "host OCCT has no STEP toolkits: bash scripts/build_occt_host.sh step"; exit 1; }
ZLIB=(); [ -f /usr/include/zlib.h ] && ZLIB=(-DSS_HAVE_ZLIB -lz)
MF_DEFS=(-DMANIFOLD_PAR=-1 -DMANIFOLD_NO_IOSTREAM -DMANIFOLD_NO_FILESYSTEM)
MF_OBJS=(build/host/manifold/*.o)
[ -f "${MF_OBJS[0]}" ] || { echo "run scripts/host_tests.sh once first (it builds the Manifold objects)"; exit 1; }
O=third_party/occt-host
LIBS=(); for l in $O/lib/libTK*.so; do n=$(basename $l .so); LIBS+=(-l${n#lib}); done
OUT=build/host/sscore_step_tests.exe
mkdir -p build/host/ss logs
FLAGS=(-std=c++17 -O2 -DCGAL_DISABLE_GMP=1 -DSS_HOST_TESTS "${MF_DEFS[@]}" -Isscore/include -isystem third_party/cgal/include
       -isystem third_party/boost -isystem third_party/manifold/include)
# sscore objects are shared with host_tests_occt.sh (same cache, same rules)
SS_OBJS=()
hdr=$(ls -t sscore/include/sscore.h sscore/src/*.hpp | head -1)
for src in sscore/src/*.cpp; do
  obj=build/host/ss/$(basename "${src%.cpp}").o
  if [ ! -f "$obj" ] || [ "$src" -nt "$obj" ] || [ "$hdr" -nt "$obj" ]; then
    echo "compiling $src"
    clang++ "${FLAGS[@]}" -w -c "$src" -o "$obj.tmp" || { echo "PROBLEM: $src"; exit 1; }
    mv "$obj.tmp" "$obj"
  fi
  SS_OBJS+=("$obj")
done
OCC=(-isystem $O/include/opencascade)
for src in sscore/src/occt/brep.cpp sscore/src/occt/step.cpp tests/host/run_step_tests.cpp; do
  obj=build/host/ss/occt_$(basename "${src%.cpp}").o
  if [ ! -f "$obj" ] || [ "$src" -nt "$obj" ] || [ sscore/include/ss_brep.h -nt "$obj" ] || [ sscore/include/ss_step.h -nt "$obj" ] \
     || [ sscore/src/occt/brep_internal.hpp -nt "$obj" ]; then
    echo "compiling $src"
    clang++ "${FLAGS[@]}" "${OCC[@]}" -Isscore/src/occt "${ZLIB[@]:0:1}" -c "$src" -o "$obj.tmp" > logs/host_step_build.log 2>&1 || { head -40 logs/host_step_build.log; exit 1; }
    mv "$obj.tmp" "$obj"
  fi
  SS_OBJS+=("$obj")
done
clang++ "${SS_OBJS[@]}" "${MF_OBJS[@]}" "${ZLIB[@]:1}" -L$O/lib "${LIBS[@]}" -Wl,-rpath,$PWD/$O/lib -o "$OUT.tmp" && mv "$OUT.tmp" "$OUT"
"$OUT" "$@" 2>&1 | tee logs/host_step.log
