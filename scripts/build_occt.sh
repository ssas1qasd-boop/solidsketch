#!/usr/bin/env bash
# Milestone 8.0: OpenCASCADE (OCCT) V7_9_3 as SHARED libraries for Android (LGPL-2.1 + OCCT exception: dynamic linking,
# unchanged sources, see docs/LICENSES.md). Only the toolkits the app needs: modeling (fillet, chamfer, shell, booleans,
# meshing) + STEP (TKDE, TKXSBase, TKDESTEP and what they pull in). No visualization, no Draw, no FreeType/TBB/RapidJSON.
# Safe to rerun: the source clone and every ABI build go through a temp dir; third_party/occt/.done and
# $SS_OCC_PREFIX/<tag>-ndk30/<abi>/.done are written last. A dir without .done is deleted and redone.
# Usage: bash scripts/build_occt.sh [abi ...]      default: arm64-v8a (development; the emulator CI builds x86_64)
# Fix 3 (owner 2026-11-29): built once per version and ABI into ONE shared prefix for every worktree and agent:
#   $SS_OCC_PREFIX/<tag>-ndk30/<abi>   (SS_OCC_PREFIX default: ~/.cache/solidsketch/occt; Gradle and CMake read the same)
# A lock (<prefix>/.lock) keeps a second build out; an agent only uses a finished one (.done), it never builds OCC.
# Log: logs/build_occt.log
set -euo pipefail
cd "$(dirname "$0")/.."
TP=$PWD/third_party; mkdir -p "$TP" logs
exec > >(tee -a logs/build_occt.log) 2>&1
echo "== build_occt $(date -u +%FT%TZ)"
TAG=V7_9_3; COMMIT=a016080bf6738d6aeae020badee4e888ad1540a5
SDK=${ANDROID_SDK_ROOT:-$HOME/android-sdk}
[ -f "$SDK/.done" ] || SDK=$(sed -n 's/^sdk.dir=//p' local.properties)
NDK=$SDK/ndk/30.0.16248370
CMAKE=$(ls -d "$SDK"/cmake/4.1.2*/bin/cmake 2>/dev/null | head -1); CMAKE=${CMAKE:-cmake}
NINJA=$(ls "$SDK"/cmake/4.1.2*/bin/ninja 2>/dev/null | head -1)
ABIS=("$@"); [ ${#ABIS[@]} -gt 0 ] || ABIS=(arm64-v8a)
PREFIX=${SS_OCC_PREFIX:-$HOME/.cache/solidsketch/occt}/$TAG-ndk30
mkdir -p "$PREFIX"
mkdir "$PREFIX/.lock" 2>/dev/null || { echo "another OCC build holds $PREFIX/.lock (remove it if no build runs)"; exit 1; }
trap 'rmdir "$PREFIX/.lock"' EXIT

if [ ! -f "$TP/occt/.done" ]; then
  rm -rf "$TP/occt" "$TP/occt.tmp"
  GIT_LFS_SKIP_SMUDGE=1 git clone --depth 1 --branch $TAG https://github.com/Open-Cascade-SAS/occt "$TP/occt.tmp"
  [ "$(git -C "$TP/occt.tmp" rev-parse HEAD)" = "$COMMIT" ] || { echo "COMMIT MISMATCH"; rm -rf "$TP/occt.tmp"; exit 1; }
  rm -rf "$TP/occt.tmp/.git"
  mv "$TP/occt.tmp" "$TP/occt"
  printf 'tag=%s\ncommit=%s\ndate=%s\n' $TAG $COMMIT "$(date -u +%FT%TZ)" > "$TP/occt/.done"
fi

# the toolkits we want; dependencies (TKService, TKV3d, TKXCAF, TKCAF ...) are added by OCCT itself
for ABI in "${ABIS[@]}"; do
  OUT=$PREFIX/$ABI
  if [ -f "$OUT/.done" ]; then echo "done already: $ABI"; continue; fi
  rm -rf "$OUT" "$OUT.tmp"; mkdir -p "$OUT.tmp"
  B=$TP/occt-build/$ABI; rm -rf "$B"; mkdir -p "$B"
  "$CMAKE" -S "$TP/occt" -B "$B" ${NINJA:+-G Ninja -DCMAKE_MAKE_PROGRAM=$NINJA} \
    -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" -DANDROID_ABI=$ABI -DANDROID_PLATFORM=android-24 \
    -DANDROID_STL=c++_shared -DCMAKE_BUILD_TYPE=Release \
    "-DCMAKE_CXX_FLAGS_RELEASE=-Os -DNDEBUG -ffunction-sections -fdata-sections" \
    "-DCMAKE_C_FLAGS_RELEASE=-Os -DNDEBUG -ffunction-sections -fdata-sections" \
    "-DCMAKE_SHARED_LINKER_FLAGS=-Wl,--gc-sections" \
    -DBUILD_LIBRARY_TYPE=Shared -DCMAKE_INSTALL_PREFIX="$OUT.tmp" \
    -DBUILD_MODULE_FoundationClasses=ON -DBUILD_MODULE_ModelingData=ON -DBUILD_MODULE_ModelingAlgorithms=ON \
    -DBUILD_MODULE_Visualization=OFF -DBUILD_MODULE_ApplicationFramework=OFF -DBUILD_MODULE_DataExchange=OFF \
    -DBUILD_MODULE_DETools=OFF -DBUILD_MODULE_Draw=OFF \
    "-DBUILD_ADDITIONAL_TOOLKITS=TKDE TKXSBase TKDESTEP" \
    -DUSE_FREETYPE=OFF -DUSE_TBB=OFF -DUSE_RAPIDJSON=OFF -DUSE_DRACO=OFF -DUSE_FREEIMAGE=OFF -DUSE_FFMPEG=OFF \
    -DUSE_TK=OFF -DUSE_TCL=OFF -DUSE_VTK=OFF -DUSE_OPENVR=OFF -DUSE_EGL=OFF -DUSE_GLES2=OFF -DUSE_XLIB=OFF \
    -DBUILD_DOC_Overview=OFF -DBUILD_SAMPLES_QT=OFF
  "$CMAKE" --build "$B" -j"$(nproc)"
  "$CMAKE" --install "$B"
  # strip the installed libraries (keep the unstripped sizes in the size report)
  mkdir -p "$OUT.tmp/lib-unstripped"
  STRIP=$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip
  for f in "$OUT.tmp"/lib/*.so; do cp "$f" "$OUT.tmp/lib-unstripped/"; "$STRIP" --strip-unneeded "$f"; done
  mv "$OUT.tmp" "$OUT"
  printf 'tag=%s\ncommit=%s\nabi=%s\nndk=30.0.16248370\ndate=%s\n' $TAG $COMMIT $ABI "$(date -u +%FT%TZ)" > "$OUT/.done"
  rm -rf "$B"
  echo "OK: $ABI $(du -sh "$OUT/lib" | cut -f1)"
done
