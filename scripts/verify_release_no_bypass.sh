#!/usr/bin/env bash
# Proves the release APK has no license bypass, no engine benchmark and no native editor (milestone 10 checklist; run
# before every release).
# The bypass lives only in app/src/debug/.../LicenseBypass.java; release compiles the stub in app/src/release/.
# Check: the bypass markers are in the debug APK's code (so the check works) and absent from the release APK's code,
# and the release stub's install() is the one compiled in.
# Usage: scripts/verify_release_no_bypass.sh [--no-build]      Log: logs/verify_release_no_bypass.log
set -u
cd "$(dirname "$0")/.."
mkdir -p logs
exec > >(tee logs/verify_release_no_bypass.log) 2>&1

if [ "${1:-}" != "--no-build" ]; then
  echo "== building debug and release"
  bash scripts/gradlew.sh assembleDebug assembleRelease > logs/verify_release_build.log 2>&1 \
    || { echo "PROBLEM: build failed, see logs/verify_release_build.log"; exit 1; }
fi

DEBUG_APK=app/build/outputs/apk/debug/solidsketch_v27-debug.apk
RELEASE_APK=$(ls app/build/outputs/apk/release/*.apk 2>/dev/null | head -1)
[ -f "$DEBUG_APK" ] && [ -n "$RELEASE_APK" ] || { echo "PROBLEM: APKs not found"; exit 1; }

tmp=$(mktemp -d)
unzip -q -o "$DEBUG_APK" 'classes*.dex' -d "$tmp/debug"
unzip -q -o "$RELEASE_APK" 'classes*.dex' -d "$tmp/release"

# strings that exist only in the debug LicenseBypass
MARKERS=("__ssDebugLicenseBypass" "DEBUG-BYPASS-NOT-A-KEY" "api.lemonsqueezy.com/v1/licenses/")
fail=0
for m in "${MARKERS[@]}"; do
  d=$(cat "$tmp"/debug/*.dex | grep -a -c -F "$m")
  r=$(cat "$tmp"/release/*.dex | grep -a -c -F "$m")
  printf '%-40s debug=%s release=%s\n' "$m" "$d" "$r"
  [ "$d" -gt 0 ] || { echo "PROBLEM: marker missing from debug APK, the check itself is broken"; fail=1; }
  [ "$r" -eq 0 ] || { echo "PROBLEM: license bypass code found in the RELEASE APK"; fail=1; }
done
# the release stub must be compiled in (a class LicenseBypass without the bypass)
cat "$tmp"/release/*.dex | grep -a -q -F 'Lcom/solidsketchapp/app/LicenseBypass;' \
  || { echo "PROBLEM: release LicenseBypass stub not found"; fail=1; }
grep -q 'static boolean install(WebView web) { return false; }' app/src/release/java/com/solidsketchapp/app/LicenseBypass.java \
  || { echo "PROBLEM: release stub install() no longer returns false"; fail=1; }

# Milestone 4 engine benchmark: debug only. Its classes, its native functions and its manifest entries must be in the
# debug APK (so the check works) and absent from the release APK.
echo "== benchmark (debug only)"
BENCH_DEX=("Lcom/solidsketchapp/app/BenchmarkActivity;" "Lcom/solidsketchapp/app/BenchService;" "Lcom/solidsketchapp/app/SsBench;")
for m in "${BENCH_DEX[@]}"; do
  d=$(cat "$tmp"/debug/*.dex | grep -a -c -F "$m")
  r=$(cat "$tmp"/release/*.dex | grep -a -c -F "$m")
  printf '%-40s debug=%s release=%s\n' "$m" "$d" "$r"
  [ "$d" -gt 0 ] || { echo "PROBLEM: $m missing from debug APK, the check itself is broken"; fail=1; }
  [ "$r" -eq 0 ] || { echo "PROBLEM: benchmark code found in the RELEASE APK"; fail=1; }
done
for abi in arm64-v8a x86_64; do
  unzip -q -o "$DEBUG_APK" "lib/$abi/libsscore_jni.so" -d "$tmp/debug"
  unzip -q -o "$RELEASE_APK" "lib/$abi/libsscore_jni.so" -d "$tmp/release"
  for m in sscore_bench_run Java_com_solidsketchapp_app_SsBench_run; do
    d=$(grep -a -c -F "$m" "$tmp/debug/lib/$abi/libsscore_jni.so")
    r=$(grep -a -c -F "$m" "$tmp/release/lib/$abi/libsscore_jni.so")
    printf '%-40s debug=%s release=%s (%s)\n' "$m" "$d" "$r" "$abi"
    [ "$d" -gt 0 ] || { echo "PROBLEM: $m missing from debug $abi library, the check itself is broken"; fail=1; }
    [ "$r" -eq 0 ] || { echo "PROBLEM: native benchmark code found in the RELEASE $abi library"; fail=1; }
  done
done
AAPT2=$(ls "${ANDROID_HOME:-${LOCALAPPDATA:-$HOME}/Android/Sdk}"/build-tools/*/aapt2.exe "$(sed -n "s/^sdk.dir=//p" local.properties 2>/dev/null)"/build-tools/*/aapt2 2>/dev/null | tail -1)  # Windows PC, or the Linux cloud SDK
if [ -n "$AAPT2" ]; then
  d=$("$AAPT2" dump xmltree --file AndroidManifest.xml "$DEBUG_APK" | grep -c -E 'BenchmarkActivity|BenchService')
  r=$("$AAPT2" dump xmltree --file AndroidManifest.xml "$RELEASE_APK" | grep -c -E 'BenchmarkActivity|BenchService')
  printf '%-40s debug=%s release=%s\n' "manifest BenchmarkActivity/BenchService" "$d" "$r"
  [ "$d" -gt 0 ] || { echo "PROBLEM: benchmark missing from debug manifest, the check itself is broken"; fail=1; }
  [ "$r" -eq 0 ] || { echo "PROBLEM: benchmark declared in the RELEASE manifest"; fail=1; }
else
  echo "PROBLEM: aapt2 not found, manifest not checked"; fail=1
fi
# AI-0 (owner 2026-11-24): the NPU/LLM code and libraries are debug-only
for lib in liblitertlm_jni.so libLiteRtDispatch_Qualcomm.so libQnnHtp.so libQnnSystem.so; do
  d=$(unzip -l "$DEBUG_APK" | grep -c "lib/arm64-v8a/$lib")
  r=$(unzip -l "$RELEASE_APK" | grep -c "/$lib")
  printf '%-45s debug=%s release=%s\n' "AI library $lib" "$d" "$r"
  [ "$d" -gt 0 ] || { echo "PROBLEM: $lib missing from the debug APK, the check itself is broken"; fail=1; }
  [ "$r" -eq 0 ] || { echo "PROBLEM: AI library $lib found in the RELEASE APK"; fail=1; }
done
r=$(unzip -l "$RELEASE_APK" | grep -c "assets/model/\|assets/npu/")
printf '%-45s release=%s\n' "AI model / NPU assets" "$r"
[ "$r" -eq 0 ] || { echo "PROBLEM: AI model or NPU assets found in the RELEASE APK"; fail=1; }
if [ -n "$AAPT2" ]; then
  r=$("$AAPT2" dump xmltree --file AndroidManifest.xml "$RELEASE_APK" | grep -c 'AiService\|MANAGE_EXTERNAL_STORAGE')
  [ "$r" -eq 0 ] || { echo "PROBLEM: AI service or all-files permission in the RELEASE manifest"; fail=1; }
fi
grep -q 'static void addButton(Activity activity, LinearLayout row) {}' app/src/release/java/com/solidsketchapp/app/BenchmarkLauncher.java \
  || { echo "PROBLEM: release BenchmarkLauncher stub no longer empty"; fail=1; }

# Milestone 5 native editor (owner decision D2): debug only, and so is Jetpack Compose. The release APK stays the web
# build with its license gate.
echo "== native editor and Compose (debug only)"
EDITOR_DEX=("Lcom/solidsketchapp/app/EditorActivity;" "Lcom/solidsketchapp/app/EditorRenderer;" "Lcom/solidsketchapp/app/SsView;" \
            "Lcom/solidsketchapp/app/SsSketch;" "Lcom/solidsketchapp/app/SketchTools;" "Lcom/solidsketchapp/app/Extruder;" \
            "Landroidx/compose/ui/platform/ComposeView;" "Landroidx/compose/material3/")
for m in "${EDITOR_DEX[@]}"; do
  d=$(cat "$tmp"/debug/*.dex | grep -a -c -F "$m")
  r=$(cat "$tmp"/release/*.dex | grep -a -c -F "$m")
  printf '%-45s debug=%s release=%s\n' "$m" "$d" "$r"
  [ "$d" -gt 0 ] || { echo "PROBLEM: $m missing from debug APK, the check itself is broken"; fail=1; }
  [ "$r" -eq 0 ] || { echo "PROBLEM: editor or Compose code found in the RELEASE APK"; fail=1; }
done
for abi in arm64-v8a x86_64; do
  for m in Java_com_solidsketchapp_app_SsView_ Java_com_solidsketchapp_app_SsSketch_ Java_com_solidsketchapp_app_SsFaces_ Java_com_solidsketchapp_app_SsMove_ Java_com_solidsketchapp_app_SsFile_; do
    d=$(grep -a -c -F "$m" "$tmp/debug/lib/$abi/libsscore_jni.so")
    r=$(grep -a -c -F "$m" "$tmp/release/lib/$abi/libsscore_jni.so")
    printf '%-45s debug=%s release=%s (%s)\n' "$m" "$d" "$r" "$abi"
    [ "$d" -gt 0 ] || { echo "PROBLEM: $m missing from debug $abi library, the check itself is broken"; fail=1; }
    [ "$r" -eq 0 ] || { echo "PROBLEM: editor native glue found in the RELEASE $abi library"; fail=1; }
  done
done
if [ -n "$AAPT2" ]; then
  d=$("$AAPT2" dump xmltree --file AndroidManifest.xml "$DEBUG_APK" | grep -c 'EditorActivity')
  r=$("$AAPT2" dump xmltree --file AndroidManifest.xml "$RELEASE_APK" | grep -c 'EditorActivity')
  printf '%-45s debug=%s release=%s\n' "manifest EditorActivity" "$d" "$r"
  [ "$d" -gt 0 ] || { echo "PROBLEM: editor missing from debug manifest, the check itself is broken"; fail=1; }
  [ "$r" -eq 0 ] || { echo "PROBLEM: editor declared in the RELEASE manifest"; fail=1; }
fi
grep -q 'static void addButton(Activity activity, LinearLayout row) {}' app/src/release/java/com/solidsketchapp/app/EditorLauncher.java \
  || { echo "PROBLEM: release EditorLauncher stub no longer empty"; fail=1; }
rm -rf "$tmp"

echo "release APK: $RELEASE_APK"
[ $fail = 0 ] && echo "OK: release APK has no license bypass, no benchmark, no native editor and no AI" || echo "PROBLEM: see above"
exit $fail
