#!/usr/bin/env bash
# Proves the release APK has no license bypass (milestone 10 checklist item; run before every release).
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

DEBUG_APK=app/build/outputs/apk/debug/solidsketch_v25-debug.apk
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
rm -rf "$tmp"

echo "release APK: $RELEASE_APK"
[ $fail = 0 ] && echo "OK: release APK has no license bypass" || echo "PROBLEM: see above"
exit $fail
