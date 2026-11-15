#!/usr/bin/env bash
# Milestone 8: OCCT V7_9_3 built for THIS machine (Linux, shared libs) so the host geometry tests can call it.
# Same sources as the Android build (third_party/occt, from scripts/build_occt.sh). Modeling toolkits only at first;
# pass "step" to add the STEP toolkits (step 8.5). Safe to rerun: temp dir, third_party/occt-host/.done last.
# Usage: bash scripts/build_occt_host.sh [step]        Log: logs/build_occt_host.log
set -euo pipefail
cd "$(dirname "$0")/.."
exec > >(tee -a logs/build_occt_host.log) 2>&1
echo "== build_occt_host $(date -u +%FT%TZ) $*"
TP=$PWD/third_party; OUT=$TP/occt-host
[ -f "$TP/occt/.done" ] || { echo "run: bash scripts/build_occt.sh first (it fetches the source)"; exit 1; }
WANT=modeling; [ "${1:-}" = step ] && WANT=step
if [ -f "$OUT/.done" ] && grep -q "^want=$WANT" "$OUT/.done"; then echo "done already"; exit 0; fi
rm -rf "$OUT" "$OUT.tmp"; mkdir -p "$OUT.tmp"
B=$TP/occt-build/host; rm -rf "$B"; mkdir -p "$B"
EXTRA=""; [ $WANT = step ] && EXTRA="TKDE TKXSBase TKDESTEP"
cmake -S "$TP/occt" -B "$B" -DCMAKE_BUILD_TYPE=Release -DCMAKE_C_COMPILER=clang -DCMAKE_CXX_COMPILER=clang++ \
  "-DCMAKE_CXX_FLAGS_RELEASE=-O1 -DNDEBUG" "-DCMAKE_C_FLAGS_RELEASE=-O1 -DNDEBUG" \
  -DBUILD_LIBRARY_TYPE=Shared -DCMAKE_INSTALL_PREFIX="$OUT.tmp" \
  -DBUILD_MODULE_FoundationClasses=ON -DBUILD_MODULE_ModelingData=ON -DBUILD_MODULE_ModelingAlgorithms=ON \
  -DBUILD_MODULE_Visualization=OFF -DBUILD_MODULE_ApplicationFramework=OFF -DBUILD_MODULE_DataExchange=OFF \
  -DBUILD_MODULE_DETools=OFF -DBUILD_MODULE_Draw=OFF "-DBUILD_ADDITIONAL_TOOLKITS=$EXTRA" \
  -DUSE_FREETYPE=OFF -DUSE_TBB=OFF -DUSE_RAPIDJSON=OFF -DUSE_DRACO=OFF -DUSE_FREEIMAGE=OFF -DUSE_FFMPEG=OFF \
  -DUSE_TK=OFF -DUSE_TCL=OFF -DUSE_VTK=OFF -DUSE_XLIB=OFF -DUSE_OPENGL=OFF -DBUILD_DOC_Overview=OFF
cmake --build "$B" -j"$(nproc)"
cmake --install "$B"
mv "$OUT.tmp" "$OUT"
printf 'want=%s\ncommit=a016080bf6738d6aeae020badee4e888ad1540a5\ndate=%s\n' $WANT "$(date -u +%FT%TZ)" > "$OUT/.done"
rm -rf "$B"; echo "OK: host OCCT $WANT"
