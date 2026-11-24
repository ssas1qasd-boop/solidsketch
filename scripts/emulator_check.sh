#!/usr/bin/env bash
# Owner 2026-11-23: the emulator check. Needs a running emulator (adb sees exactly one device) and a debug APK built for
# x86_64 (bash scripts/gradlew.sh assembleDebug -Pabis=x86_64). Never runs against a phone: it refuses a device that is not
# an emulator. Drives the native editor through debug-only adb broadcasts (EmulatorHooks.kt; no key, no secret), takes a
# screenshot after every step from Front, Side and the isometric view, records the screen, keeps logcat, and reports
# crashes and ANRs. Steps: docs/M8-PARITY.md section 8 and docs/M9-CHECK.md.
# Usage: bash scripts/emulator_check.sh [apk] [out-dir]      Result: <out>/summary.md, <out>/shots/*.png, <out>/*.mp4
set -uo pipefail
cd "$(dirname "$0")/.."
APK=${1:-app/build/outputs/apk/debug/solidsketch_v27-debug.apk}
OUT=${2:-emulator-out}
PKG=com.solidsketchapp.app
mkdir -p "$OUT/shots"
log() { echo "[$(date -u +%T)] $*" | tee -a "$OUT/run.log"; }

adb wait-for-device
[ "$(adb shell getprop ro.kernel.qemu | tr -d '\r')" = 1 ] || [ "$(adb shell getprop ro.boot.qemu | tr -d '\r')" = 1 ] || { log "PROBLEM: the device is not an emulator; this script never runs on a phone"; exit 2; }
for i in $(seq 1 120); do [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = 1 ] && break; sleep 5; done
log "emulator: $(adb shell getprop ro.product.model | tr -d '\r'), Android $(adb shell getprop ro.build.version.release | tr -d '\r'), abi $(adb shell getprop ro.product.cpu.abi | tr -d '\r')"
adb shell settings put global window_animation_scale 0; adb shell settings put global transition_animation_scale 0; adb shell settings put global animator_duration_scale 0
adb shell input keyevent 82 || true

log "install $APK ($(stat -c %s "$APK") bytes)"
adb install -r -g "$APK" > "$OUT/install.txt" 2>&1 || { log "PROBLEM: install failed: $(tail -2 "$OUT/install.txt")"; exit 1; }

adb logcat -c
adb logcat -v time > "$OUT/logcat.txt" 2>&1 &
LOGCAT=$!
# screen recording in 170 s pieces (screenrecord stops at 180 s)
# no system "isn't responding" dialogs over the screenshots (a slow emulator makes the launcher ANR)
adb shell settings put global hide_error_dialogs 1 || true
# the marker must exist before the loop starts, or the loop ends at once (run 4 had no video for that reason)
touch "$OUT/.recording"
( n=1; while [ -f "$OUT/.recording" ]; do adb shell screenrecord --bit-rate 4000000 --time-limit 170 /sdcard/ss-rec-$(printf %02d $n).mp4 >> "$OUT/screenrecord.txt" 2>&1; n=$((n+1)); done ) &

adb shell am start -W -n $PKG/.EditorActivity > "$OUT/start.txt" 2>&1
sleep 8
# the golden model into the app's own files (run-as works on a debug build)
adb shell run-as $PKG mkdir -p files
adb shell "run-as $PKG sh -c 'cat > files/crankshaft.ss'" < tests/models/crankshaft.ss

shot() {
  adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS > /dev/null 2>&1 || true
  sleep 1
  adb exec-out screencap -p > "$OUT/shots/$1.png"
}
WAIT=300  # seconds a command may take; the STEP exports get more
echo "| # | Step | Result | Time (s) | Detail |" > "$OUT/steps.md"
echo "|---|---|---|---|---|" >> "$OUT/steps.md"
N=0
# cmd <label> <command> [args...]: broadcast, wait for its SSTEST line ($WAIT s at most), record it
cmd() {
  local label=$1 c=$2; shift 2
  local before; before=$(grep -c "SSTEST" "$OUT/logcat.txt" || true)
  local t0; t0=$(date +%s.%N)
  adb shell am broadcast -a $PKG.TEST -p $PKG --es cmd "$c" --es args "'$*'" > /dev/null
  local line=""
  for i in $(seq 1 $WAIT); do
    line=$(grep "SSTEST" "$OUT/logcat.txt" | sed -n "$((before + 1)),\$p" | grep "SSTEST.*: $c " | tail -1)
    [ -n "$line" ] && break; sleep 1
  done
  local dt; dt=$(awk -v a="$t0" -v b="$(date +%s.%N)" 'BEGIN{printf "%.1f", b-a}')
  [ -n "$line" ] || line="(no answer in $WAIT s)"
  local res=fail; echo "$line" | grep -q ": $c ok " && res=ok
  echo "$line" >> "$OUT/sstest.txt"
  echo "$res"
  LAST_LINE=$line; LAST_RES=$res; LAST_DT=$dt
}
# step <label> <command> [args...]: one scenario step, then Front, Side and isometric screenshots
step() {
  local label=$1; shift
  N=$((N + 1))
  log "step $N: $label ($*)"
  cmd "$label" "$@" > /dev/null
  local res=$LAST_RES line=$LAST_LINE dt=$LAST_DT
  local tag; tag=$(printf "%02d-%s" $N "$(echo "$label" | tr ' /' '__')")
  for v in front side iso; do cmd "$label" view $v > /dev/null; cmd fit fit > /dev/null; shot "$tag-$v"; done  # fit every view, or a new small body is off screen (run 5)
  printf '| %d | %s | %s | %.1f | %s |\n' $N "$label" "$res" "$dt" "$(echo "$line" | sed 's/.*SSTEST[^:]*: //; s/|/·/g' | cut -c1-400)" >> "$OUT/steps.md"
  log "  -> $res in ${dt}s"
}

shot 00-start
step "Open crankshaft.ss" open crankshaft.ss
cmd fit fit > /dev/null
step "Fillet 2.5" fillet 2.5
step "Chamfer 1" chamfer 1
# STEP of the crankshaft before the box exists (one body visible); exports get 15 min on the slow emulator
WAIT=900; step "Export STEP (crankshaft)" step crankshaft.step; WAIT=300
step "Box 40x30x20 (new body)" box 40 30 20
cmd only-last only-last > /dev/null
step "Shell 2 (top open)" shell 2
WAIT=900; step "Export STEP (box)" step box-shell.step; WAIT=300
cmd show-all show-all > /dev/null

rm -f "$OUT/.recording"
sleep 3
adb shell pkill -INT screenrecord || true
sleep 4
kill $LOGCAT 2>/dev/null || true
for f in $(adb shell ls /sdcard/ | tr -d '\r' | grep '^ss-rec-.*\.mp4$'); do adb pull /sdcard/$f "$OUT/$f" > /dev/null 2>&1; done
for f in box-shell.step crankshaft.step; do adb shell "run-as $PKG cat files/$f" > "$OUT/$f" 2>/dev/null; done

CRASH=$(grep -E "FATAL EXCEPTION|ANR in $PKG|Fatal signal" "$OUT/logcat.txt" | head -5)
ALIVE=$(adb shell pidof $PKG | tr -d '\r')
{
  echo "# Emulator check $(date -u +%FT%TZ)"
  echo
  echo "APK: $APK ($(stat -c %s "$APK") bytes) · $(head -1 "$OUT/run.log" | sed 's/^\[[^]]*\] //')"
  echo
  cat "$OUT/steps.md"
  echo
  echo "Crash / ANR: ${CRASH:-none}"
  echo "App still running at the end: ${ALIVE:-NO}"
  for f in box-shell.step crankshaft.step; do echo "STEP $f: $(stat -c %s "$OUT/$f" 2>/dev/null || echo 0) bytes, starts with: $(head -c 13 "$OUT/$f" 2>/dev/null)"; done
} > "$OUT/summary.md"
cat "$OUT/summary.md"
STEP_OK=1; for f in box-shell.step crankshaft.step; do [ "$(stat -c %s "$OUT/$f" 2>/dev/null || echo 0)" -gt 1000 ] || STEP_OK=0; done
VIDEO=$(ls "$OUT"/ss-rec-*.mp4 2>/dev/null | wc -l); echo "Video pieces: $VIDEO" | tee -a "$OUT/summary.md"
[ -z "$CRASH" ] && [ -n "$ALIVE" ] && [ $STEP_OK = 1 ] && ! grep -q "| fail |" "$OUT/steps.md"
