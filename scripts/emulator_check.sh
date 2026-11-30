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
sleep 60  # let the system finish starting (runs 6-9: ANRs while it was still busy)
log "emulator: $(adb shell getprop ro.product.model | tr -d '\r'), Android $(adb shell getprop ro.build.version.release | tr -d '\r'), abi $(adb shell getprop ro.product.cpu.abi | tr -d '\r')"
adb shell settings put global window_animation_scale 0; adb shell settings put global transition_animation_scale 0; adb shell settings put global animator_duration_scale 0
adb shell input keyevent 82 || true

log "install $APK ($(stat -c %s "$APK") bytes)"
adb install -r -g "$APK" > "$OUT/install.txt" 2>&1 || { log "PROBLEM: install failed: $(tail -2 "$OUT/install.txt")"; exit 1; }

adb root > /dev/null 2>&1 || true  # run 7: an ANR killed the app; root lets the script pull /data/anr (before logcat: adbd restarts)
sleep 3; adb wait-for-device
adb logcat -c
adb logcat -v time > "$OUT/logcat.txt" 2>&1 &
LOGCAT=$!
# screen recording in 170 s pieces (screenrecord stops at 180 s)
# no system "isn't responding" dialogs over the screenshots (a slow emulator makes the launcher ANR)
# runs 6 and 7: with hide_error_dialogs 1 the system KILLS the app on an ANR (the slow software GPU makes one now and then);
# with 0 it shows "isn't responding" and the script closes that dialog (= Wait), so the app keeps going
adb shell settings put global hide_error_dialogs 0 || true
# the marker must exist before the loop starts, or the loop ends at once (run 4 had no video for that reason)
touch "$OUT/.recording"
( n=1; while [ -f "$OUT/.recording" ]; do adb shell screenrecord --bit-rate 4000000 --time-limit 170 /sdcard/ss-rec-$(printf %02d $n).mp4 >> "$OUT/screenrecord.txt" 2>&1; n=$((n+1)); done ) &

adb shell am start -W -n $PKG/.EditorActivity > "$OUT/start.txt" 2>&1
sleep 8
# the golden model into the app's own files (run-as works on a debug build)
adb shell run-as $PKG mkdir -p files
adb shell "run-as $PKG sh -c 'cat > files/crankshaft.ss'" < tests/models/crankshaft.ss
adb shell "run-as $PKG sh -c 'cat > files/crankshaft-27steps.ss'" < tests/models/crankshaft-27steps.ss  # M9-D: the app's own file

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
  if [ -n "${DEAD:-}" ]; then LAST_LINE="(skipped: the app is not running)"; LAST_RES=fail; LAST_DT=0; echo fail; return; fi
  for i in $(seq 1 $WAIT); do
    line=$(grep "SSTEST" "$OUT/logcat.txt" | sed -n "$((before + 1)),\$p" | grep "SSTEST.*: $c " | tail -1)
    [ -n "$line" ] && break; sleep 1
    [ $((i % 10)) = 0 ] && adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS > /dev/null 2>&1
    # the app died: stop waiting (run 6 lost hours waiting 300 s on every command); every later command is skipped
    if [ $((i % 15)) = 0 ] && [ -z "$(adb shell pidof $PKG | tr -d '\r')" ]; then DEAD=1; log "PROBLEM: the app is not running"; break; fi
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
  local tag; tag=$(printf "%02d-%s" $N "$(echo "$label" | tr ' /' '__' | tr -cd 'A-Za-z0-9._+-')")  # no ':' etc. (artifact names)
  for v in front side iso; do cmd "$label" view $v > /dev/null; cmd fit fit > /dev/null; shot "$tag-$v"; done  # fit every view, or a new small body is off screen (run 5)
  printf '| %d | %s | %s | %.1f | %s |\n' $N "$label" "$res" "$dt" "$(echo "$line" | sed 's/.*SSTEST[^:]*: //; s/|/·/g' | cut -c1-400)" >> "$OUT/steps.md"
  log "  -> $res in ${dt}s"
}

# One shot while a job runs (the busy pill with Cancel), [2] seconds from now
MIDPIDS=()
midshot() { ( sleep "$2"; adb exec-out screencap -p > "$OUT/shots/$1.png" ) & MIDPIDS+=($!); }
# A step with one iso view only (the cancel steps: the model must look as before)
quick() {
  local label=$1; shift
  N=$((N + 1))
  log "step $N: $label ($*)"
  cmd "$label" "$@" > /dev/null
  local res=$LAST_RES line=$LAST_LINE dt=$LAST_DT
  printf '| %d | %s | %s | %.1f | %s |\n' $N "$label" "$res" "$dt" "$(echo "$line" | sed 's/.*SSTEST[^:]*: //; s/|/·/g' | cut -c1-400)" >> "$OUT/steps.md"
  log "  -> $res in ${dt}s"
}
# PLAN (scripts/emulator_plan, one word): m8 = the M8 part 1 checks (STEP warning, Cancel; no crankshaft STEP, owner 2026-11-24);
# full = every step, the crankshaft STEP included (the final run of a milestone)
PLAN=${PLAN:-$(cat scripts/emulator_plan 2>/dev/null || echo full)}
STEP_FILES="box-shell.step"
log "plan: $PLAN"
shot 00-start
step "Open crankshaft.ss" open crankshaft.ss
cmd fit fit > /dev/null
if [ "$PLAN" = m9 ]; then  # M9 final (owner 2026-11-24): everything once, the crankshaft STEP included
  STEP_FILES="box-shell.step crankshaft.step"
  step "Fillet 2.5" fillet 2.5
  step "Chamfer 1" chamfer 1
  WAIT=900; step "Export STEP (crankshaft)" step crankshaft.step; WAIT=300
  cmd cancel-next cancel-next 4000 > /dev/null
  quick "Shell 2 (crankshaft), Cancel after 4 s" shell 2
  quick "  model unchanged after Cancel" cancel-check
  cmd only-first only-first > /dev/null
  step "Box 40x30x20 (new body)" box 40 30 20
  cmd only-last only-last > /dev/null
  step "Shell 2 (top open)" shell 2
  WAIT=900; step "Export STEP (box)" step box-shell.step; WAIT=300
  step "Pattern (X, 3 copies)" pattern
  step "History edit Pattern to 5 and Rebuild" edit-step
  step "Material Gold" material
  step "Split (X, middle)" split
  cmd show-all show-all > /dev/null
  step "Sweep (square, L path, Round 4)" sweep
  step "Loft (square 10 to square 20)" loft
  step "Arc (3 points)" arc
  step "Trim" trim
  quick "STEP warning (over 5,000 triangles)" step-warn
  adb exec-out screencap -p > "$OUT/shots/40-step-warning.png"
  quick "STEP warning Cancel" step-warn-cancel
  cmd ui-close ui-close > /dev/null
  step "Open crankshaft-27steps.ss (written by the app, M9-D)" open crankshaft-27steps.ss
  ui() { local name=$1; shift; for c in "$@"; do cmd "$name" $c > /dev/null; done; sleep 2; adb exec-out screencap -p > "$OUT/shots/apk-$name.png"; cmd ui-close ui-close > /dev/null; }
  ui menu ui-menu
  ui history ui-history
  ui body-panel ui-body "ui-fold 1"
  ui face-more ui-face "ui-fold 1"
  ui sketch-panel ui-line "ui-fold 1"
  ui sketch-folded ui-line "ui-fold 0"
elif [ "$PLAN" = m9mid ]; then
  STEP_FILES=""  # M9 mid-work check: the high items (owner 2026-11-24), no crankshaft STEP
  cmd only-first only-first > /dev/null
  step "Box 40x30x20 (new body)" box 40 30 20
  cmd only-last only-last > /dev/null
  step "Pattern (X, 3 copies)" pattern
  step "History: edit Pattern to 5 + Rebuild" edit-step
  step "Material Gold" material
  cmd show-all show-all > /dev/null
  step "Sweep (square, L path, Round 4)" sweep
  step "Loft (square 10 to square 20)" loft
  step "Arc (3 points)" arc
  step "Trim" trim
  cmd ui-close ui-close > /dev/null
  ui() { local name=$1; shift; for c in "$@"; do cmd "$name" $c > /dev/null; done; sleep 2; adb exec-out screencap -p > "$OUT/shots/apk-$name.png"; cmd ui-close ui-close > /dev/null; }
  ui history ui-history
  ui body-panel ui-body "ui-fold 1"
  ui sketch-panel ui-line "ui-fold 1"
elif [ "$PLAN" = ai0 ] || [ "$PLAN" = k0 ] || [ "$PLAN" = k1 ] || [ "$PLAN" = k2 ]; then  # k0 (M10 K0): the ai0 checks of the base (ai0c) + Sky on / off
   # AI-0 (owner 2026-11-24): the app opens and the AI panel does not crash without the model
  STEP_FILES=""
  quick "AI panel opens" ui-ai; sleep 2; adb exec-out screencap -p > "$OUT/shots/ai-panel.png"
  WAIT=120; quick "AI service state without the model (no crash)" ai-state; WAIT=300
  sleep 2; adb exec-out screencap -p > "$OUT/shots/ai-panel-state.png"
  quick "AI diagnostics shown (libraries, paths, log)" ai-diag
  quick "AI library set PR #407 (the :ai process restarts)" ai-set pr407
  WAIT=120; quick "  state with PR #407 set (no crash)" ai-state; WAIT=300
  quick "  diagnostics with PR #407 set" ai-diag
  sleep 2; adb exec-out screencap -p > "$OUT/shots/ai-panel-pr407.png"
  quick "AI library set back to Maven" ai-set maven
  WAIT=120; quick "  state with Maven set (no crash)" ai-state; WAIT=300
  cmd ui-close ui-close > /dev/null
  step "AI tool createBox 40x30x20 (one undo step)" ai-box 40 30 20
  step "Undo the AI box" undo
  [ -n "$(adb shell pidof $PKG | tr -d '\r')" ] && log "app still running: OK" || log "PROBLEM: the app is not running"
  adb shell pidof $PKG:ai > /dev/null && log ":ai process running" || log ":ai process not running (no model: expected only if it was never bound)"
  if [ "$PLAN" = k0 ] || [ "$PLAN" = k1 ] || [ "$PLAN" = k2 ]; then  # Sky on: bare 3D view with axes + triad; orbit; Sky off: the normal UI back
    cmd view view iso > /dev/null; cmd fit fit > /dev/null
    quick "Sky mode on (menus hidden)" sky on; sleep 2; adb exec-out screencap -p > "$OUT/shots/k0-sky-on.png"
    quick "  orbit with Sky on" sky orbit 160 40; sleep 1; adb exec-out screencap -p > "$OUT/shots/k0-sky-orbit.png"
    quick "  orbit again" sky orbit -60 90; sleep 1; adb exec-out screencap -p > "$OUT/shots/k0-sky-orbit2.png"
    if [ "$PLAN" = k1 ] || [ "$PLAN" = k2 ]; then  # M10 K1: the prototype's own finger sequences (2 fingers: anchor + writer), then typed letters
      for f in tests/sky/golden/traces/*.json; do adb shell "run-as $PKG sh -c 'cat > files/$(basename "$f")'" < "$f"; done
      cmd ui-close ui-close > /dev/null; cmd view view iso > /dev/null; cmd fit fit > /dev/null
      WAIT=200; quick "Sky K1 replay: H H T F R Ex P L M V Q written with two fingers" sky replay replay_k1.json; WAIT=300
      adb exec-out screencap -p > "$OUT/shots/k1-after-replay.png"
      for k in L C O S B D W Y G N U A I Z; do WAIT=60; quick "  trace $k" sky replay $k.json; done; WAIT=300
      quick "  typed letter H (help)" sky key H; sleep 1; adb exec-out screencap -p > "$OUT/shots/k1-help.png"
      quick "  typed letter H (help off)" sky key H
      quick "  typed letter F" sky key F
    fi
    if [ "$PLAN" = k2 ]; then  # M10 K2 (no-bake Sky layer): Twist end to end as video 04, undo / redo, Z then A, the 20-step model test
      cmd sky sky off > /dev/null; cmd ui-close ui-close > /dev/null
      quick "K2 column 10 x 10 x 60 (Rectangle + Extrude: keeps its Extrude direction)" box 10 10 60
      cmd only-last only-last > /dev/null; cmd sky sky on > /dev/null; cmd view view iso > /dev/null; cmd fit fit > /dev/null; sleep 1
      adb exec-out screencap -p > "$OUT/shots/k2-0-column.png"
      WAIT=120; quick "K2 Twist: hold at 0.3, two circles around the top end (video 04 gesture, two fingers)" sky twist 2; WAIT=300
      sleep 2; adb exec-out screencap -p > "$OUT/shots/k2-1-twisted-iso.png"
      for v in front top side; do cmd view view $v > /dev/null; cmd fit fit > /dev/null; sleep 1; adb exec-out screencap -p > "$OUT/shots/k2-1-twisted-$v.png"; done
      cmd view view iso > /dev/null; cmd fit fit > /dev/null
      quick "  Sky state of the body (base + ops)" sky state
      quick "  Undo (one step: Sky: Twist)" undo; sleep 1; adb exec-out screencap -p > "$OUT/shots/k2-2-undo.png"
      quick "  state after Undo (no ops)" sky state
      quick "  Redo" sky redo; sleep 1; adb exec-out screencap -p > "$OUT/shots/k2-3-redo.png"
      quick "  state after Redo" sky state
      WAIT=120; quick "  Twist again, half a turn back (continues from its total)" sky twist -0.5; WAIT=300
      sleep 2; adb exec-out screencap -p > "$OUT/shots/k2-4-retwisted.png"
      quick "  Z then A: the axis to the next direction" sky axis; sleep 2; adb exec-out screencap -p > "$OUT/shots/k2-5-axis.png"
      quick "  Undo the axis" undo
      WAIT=400; quick "K2 model test: 20 mixed Sky / normal steps, undo 19 + redo 19, early op after a later fillet, save + reload" sky stress; WAIT=300
      sleep 1; adb exec-out screencap -p > "$OUT/shots/k2-6-stress.png"
    fi
    quick "Sky mode off (UI back)" sky off; sleep 2; adb exec-out screencap -p > "$OUT/shots/k0-sky-off.png"
    [ -n "$(adb shell pidof $PKG | tr -d '\r')" ] && log "app still running after Sky: OK" || log "PROBLEM: the app is not running"
  fi
elif [ "$PLAN" = k4 ]; then  # ---- M10 K4 (agent B): Round, Shell, Hole (Q), Emboss (I) as videos 09, 10, 17, 18 ----
  STEP_FILES=""
  quick "K4 column 10 x 10 x 60 (Rectangle + Extrude)" box 10 10 60
  cmd only-last only-last > /dev/null; cmd sky sky on > /dev/null; cmd view view iso > /dev/null; cmd fit fit > /dev/null; sleep 1
  adb exec-out screencap -p > "$OUT/shots/k4-0-column.png"
  WAIT=120; quick "K4 Round: double-tap the side, drag right 130 dp (video 09)" sky k4 round; WAIT=300
  sleep 2; adb exec-out screencap -p > "$OUT/shots/k4-1-round.png"
  quick "  Undo (one step: Sky: Round)" undo; sleep 1; adb exec-out screencap -p > "$OUT/shots/k4-1-round-undo.png"
  quick "  state after Undo" sky k4 state
  quick "  Redo" sky redo; quick "  state after Redo" sky k4 state
  WAIT=120; quick "  Round again, drag left 60 dp (edits the same op: sharper)" sky k4 round -60; WAIT=300
  sleep 2; adb exec-out screencap -p > "$OUT/shots/k4-2-round-less.png"
  WAIT=120; quick "K4 Shell: double-tap the top end, drag down 60 dp (video 10)" sky k4 shell; WAIT=300
  sleep 2; adb exec-out screencap -p > "$OUT/shots/k4-3-shell.png"
  cmd view view top > /dev/null; cmd fit fit > /dev/null; sleep 1; adb exec-out screencap -p > "$OUT/shots/k4-3-shell-top.png"
  cmd view view iso > /dev/null; cmd fit fit > /dev/null
  quick "  pick: inner wall refused (flash), outside face maps to the base" sky k4 pick
  sleep 1; adb exec-out screencap -p > "$OUT/shots/k4-4-pick-flash.png"
  WAIT=120; quick "K4 Hole: write Q, drag down (video 17)" sky k4 hole; WAIT=300
  sleep 2; adb exec-out screencap -p > "$OUT/shots/k4-5-hole.png"
  cmd view view top > /dev/null; cmd fit fit > /dev/null; sleep 1; adb exec-out screencap -p > "$OUT/shots/k4-5-hole-top.png"
  WAIT=120; quick "K4 Emboss: write I, draw a sine on the top face, write L (video 18)" sky k4 emboss; WAIT=300
  sleep 2; adb exec-out screencap -p > "$OUT/shots/k4-6-emboss-top.png"
  cmd view view iso > /dev/null; cmd fit fit > /dev/null; sleep 1; adb exec-out screencap -p > "$OUT/shots/k4-6-emboss-iso.png"
  quick "  state: four slicer ops" sky k4 state
  for k in 1 2 3 4; do quick "  Undo $k" undo; done
  quick "  state after 4 undos (round only)" sky k4 state
  for k in 1 2 3 4; do quick "  Redo $k" sky redo; done
  quick "  state after 4 redos" sky k4 state
  WAIT=400; quick "K2 model test still passes with K4 in the build" sky stress; WAIT=300
  quick "Sky mode off (UI back)" sky off; sleep 2; adb exec-out screencap -p > "$OUT/shots/k4-7-sky-off.png"
  [ -n "$(adb shell pidof $PKG | tr -d '\r')" ] && log "app still running after K4: OK" || log "PROBLEM: the app is not running"
  # ---- end K4 ----
elif [ "$PLAN" = m9a ]; then  # M9-A
  STEP_FILES=""  # M9-A: the APK side of docs/M9-GAPS.md, one shot per panel (no geometry work)
  ui() { local name=$1; shift; for c in "$@"; do cmd "$name" $c > /dev/null; done; sleep 2; adb exec-out screencap -p > "$OUT/shots/apk-$name.png"; cmd ui-close ui-close > /dev/null; }
  ui menu ui-menu
  ui history ui-history
  ui body-panel ui-body "ui-fold 1"
  ui face-more ui-face "ui-fold 1"
  ui sketch-panel ui-line "ui-fold 1"
  ui sketch-folded ui-line "ui-fold 0"
elif [ "$PLAN" = m8 ]; then
  cmd cancel-next cancel-next 6000 > /dev/null
  midshot 04-fillet-busy-cancel 4
  quick "Fillet 2.5, Cancel after 6 s" fillet 2.5
  quick "  model unchanged after Cancel" cancel-check; shot 05-after-fillet-cancel
  cmd cancel-next cancel-next 4000 > /dev/null
  midshot 06-shell-busy-cancel 3
  quick "Shell 2 (crankshaft), Cancel after 4 s" shell 2
  quick "  model unchanged after Cancel" cancel-check; shot 07-after-shell-cancel
  cmd cancel-next cancel-next 8000 > /dev/null
  midshot 08-step-busy-cancel 5
  WAIT=900; quick "Export STEP (crankshaft), Cancel after 8 s" step crank-cancel.step; WAIT=300
  quick "  no file, model unchanged after Cancel" cancel-check crank-cancel.step
  step "Box 40x30x20 (new body)" box 40 30 20
  cmd only-last only-last > /dev/null
  step "Shell 2 (top open)" shell 2
  WAIT=900; step "Export STEP (box)" step box-shell.step; WAIT=300
  cmd show-all show-all > /dev/null
  quick "STEP warning (crankshaft, over 5,000 triangles)" step-warn
  adb exec-out screencap -p > "$OUT/shots/02-step-warning.png"
  quick "STEP warning: Cancel" step-warn-cancel
else
  STEP_FILES="box-shell.step crankshaft.step"
  step "Fillet 2.5" fillet 2.5
  step "Chamfer 1" chamfer 1
  WAIT=900; step "Export STEP (crankshaft)" step crankshaft.step; WAIT=300
  step "Box 40x30x20 (new body)" box 40 30 20
  cmd only-last only-last > /dev/null
  step "Shell 2 (top open)" shell 2
  WAIT=900; step "Export STEP (box)" step box-shell.step; WAIT=300
  cmd show-all show-all > /dev/null
fi
for p in "${MIDPIDS[@]}"; do wait "$p"; done  # the mid-job shots only (not the recorder or logcat)

rm -f "$OUT/.recording"
sleep 3
adb shell pkill -INT screenrecord || true
sleep 4
kill $LOGCAT 2>/dev/null || true
for f in $(adb shell ls /sdcard/ | tr -d '\r' | grep '^ss-rec-.*\.mp4$'); do adb pull /sdcard/$f "$OUT/$f" > /dev/null 2>&1; done
for f in $STEP_FILES; do adb shell "run-as $PKG cat files/$f" > "$OUT/$f" 2>/dev/null; done

mkdir -p "$OUT/anr"; adb pull /data/anr "$OUT/anr" > /dev/null 2>&1 || true
for f in $(ls "$OUT"/anr/anr/* "$OUT"/anr/* 2>/dev/null | grep -v "/anr$"); do [ -f "$f" ] && { log "ANR trace $f (main thread):"; grep -A40 '^"main"' "$f" | head -45 | tee -a "$OUT/run.log"; }; done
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
  echo; echo "Timings (SSTIME, M8 gap 2):"; grep -o "SSTIME.*" "$OUT/logcat.txt" | sed 's/^SSTIME[^:]*: /- /' | head -40
  for f in $STEP_FILES; do echo "STEP $f: $(stat -c %s "$OUT/$f" 2>/dev/null || echo 0) bytes, starts with: $(head -c 13 "$OUT/$f" 2>/dev/null)"; done
} > "$OUT/summary.md"
cat "$OUT/summary.md"
STEP_OK=1; for f in $STEP_FILES; do [ "$(stat -c %s "$OUT/$f" 2>/dev/null || echo 0)" -gt 1000 ] || STEP_OK=0; done
VIDEO=$(ls "$OUT"/ss-rec-*.mp4 2>/dev/null | wc -l); echo "Video pieces: $VIDEO" | tee -a "$OUT/summary.md"
[ -z "$CRASH" ] && [ -n "$ALIVE" ] && [ $STEP_OK = 1 ] && ! grep -q "| fail |" "$OUT/steps.md"
