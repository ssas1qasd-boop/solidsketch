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
if [ -n "${SPLITS:-}" ]; then   # owner decision PIPELINE 40b9be1a: base APK + model split APKs
  log "install-multiple + splits: $SPLITS"
  adb install-multiple --no-incremental -r -g "$APK" $SPLITS > "$OUT/install.txt" 2>&1 || { log "PROBLEM: install-multiple failed: $(tail -2 "$OUT/install.txt")"; exit 1; }
  log "installed: $(tail -1 "$OUT/install.txt"); $(adb shell pm path $PKG 2>/dev/null | tr -d '\r' | tr '\n' ' ')"
else
adb install -r -g "$APK" > "$OUT/install.txt" 2>&1 || { log "PROBLEM: install failed: $(tail -2 "$OUT/install.txt")"; exit 1; }
fi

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
# the next piece starts 5 s before the last one ends, so that nothing is missing between them
( n=1; while [ -f "$OUT/.recording" ]; do echo "$n $(date +%T.%3N) $(adb shell date +%T.%3N | tr -d '\r')" >> "$OUT/rec-start.txt"; adb shell screenrecord --bit-rate 4000000 --time-limit 170 /sdcard/ss-rec-$(printf %02d $n).mp4 < /dev/null >> "$OUT/screenrecord.txt" 2>&1 & p=$!; for _ in $(seq 165); do sleep 1; kill -0 $p 2>/dev/null || break; done; n=$((n+1)); done; wait ) &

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
[ "$PLAN" = craft ] || step "Open crankshaft.ss" open crankshaft.ss  # craft: an empty screen from its first frame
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
elif [ "$PLAN" = chat ]; then  # ---- AI chat (owner 2026-12-03): the phone's screen, 3-button and gesture navigation ----
  STEP_FILES=""
  adb shell settings put secure show_ime_with_hard_keyboard 1  # the soft keyboard shows like on the phone
  adb shell "run-as $PKG sh -c 'cat > files/ai-wedge.stl'" < tests/models/ai-wedge.stl
  adb shell wm size 1080x2340; adb shell wm density 420; sleep 2
  adb shell pkill -INT screenrecord || true; sleep 3  # a new recording piece at the phone's size
  log "navigation overlays: $(adb shell cmd overlay list | grep -i navbar | tr -d '\r' | tr '\n' ' ')"
  # the app from the launcher icon (MainActivity): straight into the editor, no launcher buttons, no self-test, no banner
  adb shell am force-stop $PKG; sleep 2
  adb shell monkey -p $PKG -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1; sleep 10
  FOCUS=$(adb shell dumpsys window | grep -m1 mCurrentFocus | tr -d '\r'); log "after the launcher icon: $FOCUS"
  adb exec-out screencap -p > "$OUT/shots/chat-00-start-from-icon.png"
  N=$((N + 1)); echo "$FOCUS" | grep -q EditorActivity && r=ok || r=fail
  printf '| %d | %s | %s | 0 | %s |\n' $N "App icon opens the editor directly" $r "$(echo "$FOCUS" | sed 's/|/·/g')" >> "$OUT/steps.md"
  quick "open the crankshaft" open crankshaft.ss
  cmd ui-close ui-close > /dev/null; cmd view view iso > /dev/null; cmd fit fit > /dev/null
  sh_() { sleep "${2:-2}"; adb exec-out screencap -p > "$OUT/shots/chat-$1.png"; }
  quick "chat before the model is ready (Send disabled, model line)" ai-chat open; sh_ 01-not-ready
  cmd ai-chat ai-chat close > /dev/null
  # the third task is one the test model cannot do: that agent must end with a cross, not a tick (owner 2026-12-03)
  AR=$(printf '%s' "٣ وكلاء: لوح قاعدة بمسمارين؛ تلات كور في صف؛ ارسم وردة" | base64 -w0)
  # geo <label>: the bodies the last send left, by kind (Sphere / Cylinder / Box), against the expected counts
  geo() { local l=$1 sp=$2 cy=$3 bx=$4; local g; g=$(echo "$LAST_LINE" | sed 's/.*bodies: //')
    local ns nc nb; ns=$(echo "$g" | grep -o 'Sphere [0-9]* 30x30x30' | wc -l); nc=$(echo "$g" | grep -o 'Cylinder [0-9]* 10x10x30' | wc -l); nb=$(echo "$g" | grep -o 'Box [0-9]* 100x80x8' | wc -l)
    N=$((N + 1)); [ "$ns" = "$sp" ] && [ "$nc" = "$cy" ] && [ "$nb" = "$bx" ] && r=ok || r=fail
    printf '| %d | %s | %s | 0 | spheres d30: %s (want %s) · pins d10 h30: %s (want %s) · plates 100x80x8: %s (want %s) |\n' $N "$l" $r $ns $sp $nc $cy $nb $bx >> "$OUT/steps.md"; }
  for nav in threebutton gestural; do
    adb shell cmd overlay enable-exclusive --category com.android.internal.systemui.navbar.$nav; sleep 4
    log "navigation: $nav"
    # a navigation-mode change is a configuration change: the editor is made again, so the model and the test model again
    quick "[$nav] open the crankshaft" open crankshaft.ss
    cmd ui-close ui-close > /dev/null; cmd view view iso > /dev/null; cmd fit fit > /dev/null
    quick "[$nav] scripted model (the emulator has no NPU; 2.5 s per answer, so the agents can be seen at work)" ai-fake 2500
    quick "[$nav] chat open, keyboard closed" ai-chat open; sh_ $nav-1-kb-closed
    quick "[$nav] tap the text box: keyboard open" ai-focus; sh_ $nav-2-kb-open
    # typed in pieces: one long "input text" lost its last letters on run 47026790132
    for w in "2%sagents:%s" "a%splate%swith%stwo%spins\;%s" "three%sspheres%s" "in%sa%srow"; do adb shell input text "$w"; sleep 1; done; sh_ $nav-3-typed-en
    quick "[$nav] + menu open" ai-plus; sh_ $nav-4-plus-menu
    quick "[$nav] + menu closed" ai-plus close
    quick "[$nav] wedge.stl attached (chip)" ai-attach ai-wedge.stl; sh_ $nav-5-attached
    midshot chat-$nav-6-split 5; midshot chat-$nav-7-agents 10; midshot chat-$nav-8-agents 15
    ( sleep 9; echo "$nav en $(adb shell dumpsys input_method | grep -m1 -o 'mInputShown=[a-z]*')" >> "$OUT/ime.txt" ) & MIDPIDS+=($!)
    WAIT=240; quick "[$nav] Send (English): plan, agents, summary (TEST model, not Gemma)" ai-send-wait DONE,DONE; WAIT=300
    geo "[$nav] English result: 3 spheres in a row, a plate with 2 pins" 3 2 1
    for p in "${MIDPIDS[@]}"; do wait "$p"; done; MIDPIDS=()
    sh_ $nav-9-summary 3
    quick "[$nav] tap the text box again" ai-focus
    quick "[$nav] Arabic typed (right to left)" ai-type "$AR"; sh_ $nav-10-typed-ar
    midshot chat-$nav-11-agents-ar 10
    ( sleep 9; echo "$nav ar $(adb shell dumpsys input_method | grep -m1 -o 'mInputShown=[a-z]*')" >> "$OUT/ime.txt" ) & MIDPIDS+=($!)
    WAIT=240; quick "[$nav] Send (Arabic, 3 tasks): plate + pins and spheres done, the rose a cross (TEST model, not Gemma)" ai-send-wait DONE,DONE,FAILED; WAIT=300
    geo "[$nav] after the Arabic request: 3 more spheres, one more plate with 2 pins, nothing for the rose" 6 4 2
    for p in "${MIDPIDS[@]}"; do wait "$p"; done; MIDPIDS=()
    sh_ $nav-12-summary-ar 3
    cmd ai-chat ai-chat close > /dev/null; sh_ $nav-13-button-strip 1
  done
  # the keyboard is closed while the agents work (the chat is closed then)
  for k in "threebutton en" "threebutton ar" "gestural en" "gestural ar"; do
    l=$(grep "^$k " "$OUT/ime.txt" 2>/dev/null); N=$((N + 1)); echo "$l" | grep -q "mInputShown=false" && r=ok || r=fail
    printf '| %d | %s | %s | 0 | %s |\n' $N "keyboard closed while the agents work ($k)" $r "${l:-no dumpsys line}" >> "$OUT/steps.md"
  done
  adb shell wm size reset; adb shell wm density reset
  [ -n "$(adb shell pidof $PKG | tr -d '\r')" ] && log "app still running after chat: OK" || log "PROBLEM: the app is not running"
elif [ "$PLAN" = cmd ]; then  # ---- point 10 (owner 2026-12-03): the command dictionary, direct commands without the model ----
  STEP_FILES=""
  cmd ui-close ui-close > /dev/null; cmd view view iso > /dev/null
  quick "scripted model (only the vague request reaches it; the emulator has no NPU)" ai-fake 1500
  quick "chat open" ai-chat open
  say() { local label=$1 text=$2 path=$3 shotname=$4
    WAIT=260; quick "$label" ai-say "$(printf '%s' "$text" | base64 -w0)" "$path"; WAIT=300
    sleep 2; adb exec-out screencap -p > "$OUT/shots/$shotname.png"; }
  say "where? (question -> listBodies, direct)" "where?" direct cmd-01-where
  say "delete last (direct): the crankshaft goes" "delete last" direct cmd-02-delete-last
  say "three English commands (; and then): cylinder, box, rotate last" \
    "cylinder d 50 h 40 at x -100 y 0 z 40; box w 20 d 60 h 100 at x 70 y -30 z 0 then rotate last about y by 90" direct cmd-03-three-en
  say "Arabic, two commands (ثم): a sphere, then union all" "كرة قطر ٣٠ عند x 0 y 0 z 50 ثم ادمج الكل" direct cmd-04-ar-sphere-union-all
  cmd ai-chat ai-chat close > /dev/null; cmd fit fit > /dev/null; sleep 2; adb exec-out screencap -p > "$OUT/shots/cmd-05-union-view.png"
  quick "Undo: the Arabic message was one undo step (3 bodies again)" undo
  cmd fit fit > /dev/null; sleep 2; adb exec-out screencap -p > "$OUT/shots/cmd-06-after-undo.png"
  quick "chat open" ai-chat open
  say "list bodies after Undo (3: Cylinder, Box, Sphere)" "list bodies" direct cmd-06b-list-after-undo
  say "Arabic question: فين؟ (direct)" "فين؟" direct cmd-07-where-ar
  say "a command with a missing value: told, not guessed" "box w 20 d 60" bad cmd-08-missing-h
  say "a vague request goes to the model (TEST model here)" "make a phone stand" model cmd-09-vague-to-model
elif [ "$PLAN" = spot-chat-lora ]; then  # ---- stage 5: LoRA per role, the run-time swap cost (llama.cpp on the runner CPU) ----
  STEP_FILES=""
  timeout 3000 bash tools/train/stage5/lora_bench.sh unsloth/functiongemma-270m-it fg270m 2>&1 | grep -E "^LORA" | cut -c1-1500
  timeout 3600 bash tools/train/stage5/lora_bench.sh unsloth/gemma-3-1b-it g3-1b 2>&1 | grep -E "^LORA" | cut -c1-1500
elif [ "${PLAN#spot-chat-worker}" != "$PLAN" ]; then  # spot-chat-worker[-g3]: [-g3] = Gemma 3 1B only  # ---- stage 5 worker-model baseline (docs/ai/STAGE5.md section 4), untrained, CPU ----
  # On the runner's CPU through LiteRT-LM (the emulator's real-model runs use the same runner CPU through adb reverse):
  # FunctionGemma 270M and Gemma 3 1B on the frozen worker test set, with the coordinator's tool definitions; then
  # parallelism: one engine with 4 conversations vs 4 engine copies. Lines BENCH ... in the job log.
  STEP_FILES=""
  W=build/s5w; mkdir -p "$W"; python3 tools/train/stage5/specs.py test "$W" | tee -a "$OUT/run.log"
  fetch() {   # <name> <hf repo> <file pattern>: the first matching .litertlm of the repo, or why not
    local name=$1 repo=$2 pat=$3 f
    local auth=(); [ -n "${HF_TOKEN:-}" ] && auth=(-H "Authorization: Bearer $HF_TOKEN")   # never echoed
    f=$(curl -s "${auth[@]}" "https://huggingface.co/api/models/$repo" | python3 -I -c 'import json,sys,re; d=json.load(sys.stdin); print(d.get("gated"), "|", " ".join(s["rfilename"] for s in d.get("siblings",[]) if s["rfilename"].endswith(".litertlm")))' 2>/dev/null)
    echo "MODEL $name $repo: gated/files: $f"
    local file; file=$(echo "${f#*|}" | tr ' ' '\n' | grep -E "$pat" | head -1)
    [ -n "$file" ] || { echo "MODEL $name: no .litertlm matching $pat"; return 1; }
    local code; code=$(curl -sSL --retry 3 "${auth[@]}" -o "$W/$name.litertlm" -w '%{http_code}' "https://huggingface.co/$repo/resolve/main/$file")
    if [ "$code" = 200 ] && [ "$(stat -c %s "$W/$name.litertlm")" -gt 1000000 ]; then echo "MODEL $name: $file $(stat -c %s "$W/$name.litertlm") bytes"
    else echo "MODEL $name: download refused, HTTP $code: $(head -c 300 "$W/$name.litertlm" | tr -d '\n')"; rm -f "$W/$name.litertlm"
      # the token's own view (no secret printed): who it is and whether it may read gated repos
      [ -n "${HF_TOKEN:-}" ] && curl -s "${auth[@]}" https://huggingface.co/api/whoami-v2 | python3 -I -c 'import json,sys; d=json.load(sys.stdin); a=d.get("auth",{}).get("accessToken",{}); print("MODEL token: role", a.get("role"), "| fine-grained scopes", [s.get("permissions") for s in (a.get("fineGrained") or {}).get("scoped",[])][:3], "| global", (a.get("fineGrained") or {}).get("global"))' 2>/dev/null
      return 1; fi
  }
  [ "$PLAN" = spot-chat-worker-g3 ] || fetch fg270m soniqo/FunctionGemma-270M-LiteRT-LM '^model\.litertlm$' || true
  echo "MODEL token: $([ -n "${HF_TOKEN:-}" ] && echo set || echo none)"
  # the CPU int4 build with the 4,096-token window (the sm8750 NPU build, for the phone, is Gemma3-1B-IT_q4_ekv1280_sm8750.litertlm)
  fetch g3-1b litert-community/Gemma3-1B-IT '^Gemma3-1B-IT_multi-prefill-seq_q4_ekv4096\.litertlm$|^gemma3-1b-it-int4\.litertlm$' || true
  for m in fg270m g3-1b; do
    [ -s "$W/$m.litertlm" ] || continue
    [ "$PLAN" = spot-chat-worker-g3 ] && [ $m = fg270m ] && continue
    N=200; [ $m = g3-1b ] && N=100   # Gemma 3 1B under the grammar: about 25 s a task on this CPU (run 47749519029 timed out at 200)
    timeout 9000 python3 -I tools/train/stage5/worker_bench.py --model "$W/$m.litertlm" --name "$m" --tasks "$W/worker_test.jsonl" --out "$OUT/bench-$m-grammar" --grammar --par 4 --n $N --every $((200 / N)) 2>&1 | grep -E "BENCH|Error|error|tokens" | head -20
    timeout 2400 python3 -I tools/train/stage5/worker_bench.py --model "$W/$m.litertlm" --name "$m" --tasks "$W/worker_test.jsonl" --out "$OUT/bench-$m-free" --n 50 --par 4 2>&1 | grep -E "BENCH|Error|error" | head -12
    timeout 2400 python3 -I tools/train/stage5/worker_bench.py --model "$W/$m.litertlm" --name "$m" --tasks "$W/worker_test.jsonl" --out "$OUT/bench-$m-full" --n 30 --par 4 --grammar --full-system 2>&1 | grep -E "BENCH|Error|error" | head -8
  done
elif [ "${PLAN#llama-host-e2b}" != "$PLAN" ]; then  # ---- setup B on llama-server on the runner (the emulator CPU prefills ~1 token/s) ----
  # llama-host-e2b-<gguf run id>: our stage 2 GGUF + 4 role adapters served by llama-server on this runner, the app's own team
  # code on the emulator (ai-llama-remote, adb reverse 8766), all 4 seats (chat = plan, worker, retry, judge adapters).
  # Cases: the 6 emulator team cases + 10 of the frozen team test (5 EN, 5 AR, part / then kinds), 1 try per step.
  STEP_FILES=""
  adb shell wm size 540x1170; adb shell wm density 210; sleep 2
  shot64() { base64 -w 2000 < "$OUT/shots/team-$1.png" | sed "s/^/SHOT64 $1 /" || true; }
  tshot() { sleep "${2:-2}"; adb exec-out screencap -p > "$OUT/shots/team-$1.png"; shot64 "$1"; }
  RID=${PLAN#llama-host-e2b-}; G=build/gguf-e2b; mkdir -p "$G"; gh run download "$RID" -n gguf-stage2 -D "$G" 2>&1 | tail -1
  LC=build/llama-full; [ -d "$LC/tools" ] || { git clone -q --filter=blob:none https://github.com/ggml-org/llama.cpp.git "$LC" && git -C "$LC" checkout -q "$(sed -n 's/^commit=//p' third_party/llama.cpp/.done)"; }
  cmake -S "$LC" -B "$LC/b" -DCMAKE_BUILD_TYPE=Release -DLLAMA_CURL=OFF -DLLAMA_OPENSSL=OFF -DGGML_NATIVE=ON > /dev/null 2>&1 && cmake --build "$LC/b" --target llama-server -j 4 > "$OUT/llama-build.log" 2>&1 || log "PROBLEM: llama-server build: $(tail -3 "$OUT/llama-build.log")"
  nohup "$LC/b/bin/llama-server" -m "$G/base.gguf" --lora "$G/lora-worker.gguf" --lora "$G/lora-retry.gguf" --lora "$G/lora-judge.gguf" --lora "$G/lora-plan.gguf" \
    --lora-init-without-apply -c 16384 -np 1 --threads 3 --port 8766 --host 127.0.0.1 > "$OUT/llama-server.log" 2>&1 & LSP=$!
  for i in $(seq 1 120); do curl -s localhost:8766/health | grep -q ok && break; sleep 5; done
  log "llama-server: $(curl -s localhost:8766/health) rss $(($(grep VmRSS /proc/$LSP/status | awk '{print $2}') / 1024)) MB"
  adb reverse tcp:8766 tcp:8766
  quick "seats on llama-server (stage 2 GGUF + 4 role adapters), chat = plan adapter" ai-llama-remote http://127.0.0.1:8766 1 gemma4 all
  quick "chat open" ai-chat open
  python3 -I - "$OUT/cases.txt" <<'PY'
import json, sys
c = [json.loads(l)["prompt"] for l in open("tools/train/stage5/emulator_cases.jsonl")]
sys.path.insert(0, "tools/train/stage5"); import specs
t = [s for s in specs.team_test_set() if s["kind"] in ("part", "then")]
en = [s["request"].split(": ", 1)[1] for s in t if s["lang"] == "en"][:5]; ar = [s["request"].split(": ", 1)[1] for s in t if s["lang"] == "ar"][:5]
open(sys.argv[1], "w").write("\n".join(c + en + ar) + "\n")
PY
  k=0
  while IFS= read -r q <&3; do   # fd 3: adb shell reads stdin and ate the other cases (run 47814166066)
    k=$((k + 1)); cmd clear clear-all > /dev/null
    WAIT=1500; quick "B case $k: $q" ai-team-say "$(printf '%s' "team: $q" | base64 -w0)" DONE 1400; WAIT=300
    echo "LLAMALINE case $k $LAST_RES ${LAST_DT}s $(echo "$LAST_LINE" | sed 's/.*SSTEST[^:]*: //' | cut -c1-1800)"
    [ $k -le 3 ] || [ $k = 7 ] || [ $k = 12 ] && tshot host-$k-result
    cmd team-cancel ai-team-cancel > /dev/null
    echo "LLAMAMEM case $k server rss $(($(grep VmRSS /proc/$LSP/status 2>/dev/null | awk '{print $2}') / 1024)) MB, app $(adb shell dumpsys meminfo $PKG | grep -m1 'TOTAL PSS' | tr -s ' ')"
  done 3< "$OUT/cases.txt"
  grep -E "prompt eval time|eval time" "$OUT/llama-server.log" | tail -6 | sed 's/^/LLAMASPEED /'
  kill $LSP 2>/dev/null; adb shell wm size reset; adb shell wm density reset
elif [ "${PLAN#llama-e2b}" != "$PLAN" ]; then  # ---- stage 5 setup B: OUR stage 2 model (GGUF) + 4 role adapters, all 4 seats ----
  # llama-e2b-<run id>: the gguf-stage2 artifact of that train-stage2-gguf run. Seats (AiTeam): chat / liaison = plan adapter,
  # worker (try 1) = worker adapter, worker try 2+ = retry adapter, reviewer = judge adapter. Adapters UNTRAINED until the
  # GPU run; then the trained ones. Real model, in the app (libss_llama.so), no coordinator server.
  STEP_FILES=""
  adb shell wm size 540x1170; adb shell wm density 210; sleep 2
  shot64() { base64 -w 2000 < "$OUT/shots/team-$1.png" | sed "s/^/SHOT64 $1 /" || true; }
  tshot() { sleep "${2:-2}"; adb exec-out screencap -p > "$OUT/shots/team-$1.png"; shot64 "$1"; }
  RID=${PLAN#llama-e2b-}; G=build/gguf-e2b; mkdir -p "$G"
  gh run download "$RID" -n gguf-stage2 -D "$G" 2>&1 | tail -1; log "gguf: $(ls -l $G | tr '\n' ' ' | tr -s ' ')"
  adb shell run-as $PKG mkdir -p files/llama
  for f in base lora-worker lora-retry lora-judge lora-plan; do
    adb push "$G/$f.gguf" /data/local/tmp/$f.gguf > /dev/null && adb shell "run-as $PKG cp /data/local/tmp/$f.gguf files/llama/$f.gguf" && adb shell rm /data/local/tmp/$f.gguf
  done
  log "on the device: $(adb shell run-as $PKG ls -l files/llama | tr '\n' ' ' | tr -s ' ')"
  adb shell dumpsys meminfo $PKG | grep -E "TOTAL PSS" | head -1 | sed 's/^/LLAMAMEM before /'
  WAIT=900; quick "stage 2 model GGUF + 4 role adapters through llama.cpp, all 4 seats (debug switch ai-llama ... all), 1 try per step" ai-llama llama 1 gemma4 all; WAIT=300
  echo "LLAMALINE load $LAST_RES $(echo "$LAST_LINE" | sed 's/.*SSTEST[^:]*: //' | cut -c1-600)"
  adb shell dumpsys meminfo $PKG | grep -E "TOTAL PSS" | head -1 | sed 's/^/LLAMAMEM loaded /'
  WAIT=2400; quick "llama speed: short prompt, then the worker's system prompt" ai-llama-bench 32 gemma4; WAIT=300
  echo "LLAMALINE bench $LAST_RES ${LAST_DT}s $(echo "$LAST_LINE" | sed 's/.*SSTEST[^:]*: //' | cut -c1-700)"
  grep -E "SsLlama" "$OUT/logcat.txt" | tail -25 | sed 's/^/LLAMALOG /' | cut -c1-200
  cmd clear clear-all > /dev/null; cmd ui-close ui-close > /dev/null; cmd view view iso > /dev/null
  quick "chat open" ai-chat open
  k=0
  while IFS= read -r line <&3; do
    k=$((k + 1)); q=$(echo "$line" | python3 -I -c 'import json,sys; print(json.loads(sys.stdin.read())["prompt"])')
    cmd clear clear-all > /dev/null
    ( sleep 90; tshot e2b-$k-working 0 ) & MIDPIDS+=($!)
    WAIT=2400; quick "B case $k: $q" ai-team-say "$(printf '%s' "team: $q" | base64 -w0)" DONE 2300; WAIT=300
    echo "LLAMALINE case $k $LAST_RES ${LAST_DT}s $(echo "$LAST_LINE" | sed 's/.*SSTEST[^:]*: //' | cut -c1-2200)"
    tshot e2b-$k-result; cmd team-cancel ai-team-cancel > /dev/null
    adb shell dumpsys meminfo $PKG | grep -E "TOTAL PSS" | head -1 | sed "s/^/LLAMAMEM case $k /"
  done 3< <(sed -n '1p;3p;6p' tools/train/stage5/emulator_cases.jsonl)   # EN flange + copy, the same in Arabic, extrude + copy (exact)
  grep -E "SsLlama" "$OUT/logcat.txt" | tail -30 | sed 's/^/LLAMALOG /' | cut -c1-300
  adb shell wm size reset; adb shell wm density reset
elif [ "$PLAN" = genie-check ]; then  # ---- NPU LoRA runtime wiring (owner 2026-12-07): Genie JNI on the emulator ----
  # x86_64 has no NPU and no libGenie.so (arm64 only): this checks the debug APK has libss_genie.so (built against the
  # SDK's own GenieDialog.h), that it loads, and that ai-genie fails cleanly with the dlopen reason. The NPU itself: phone only.
  STEP_FILES=""
  log "APK: $(unzip -l "$APK" | grep -E 'libss_genie|libGenie' | awk '{print $1, $4}' | tr '\n' ' ')"
  adb shell run-as $PKG mkdir -p files/genie
  echo '{"dialog":{"engine":{"model":{"binary":{"ctx-bins":["m.bin"]}}}}}' > "$OUT/genie_config.json"
  adb push "$OUT/genie_config.json" /data/local/tmp/genie_config.json > /dev/null && adb shell "run-as $PKG cp /data/local/tmp/genie_config.json files/genie/genie_config.json"
  quick "Genie seats (ai-genie genie 1 all): expected on x86_64 = not loaded, dlopen libGenie.so" ai-genie genie 1 all
  echo "GENIELINE $LAST_RES $(echo "$LAST_LINE" | sed 's/.*SSTEST[^:]*: //' | cut -c1-400)"
elif [ "$PLAN" = spot-chat-llama ]; then  # ---- stage 5 LoRA per role in the app: workers on llama.cpp, liaison on the coordinator ----
  # REAL models: the coordinator = the Gemma 4 E2B CPU server on the runner (adb reverse); the workers = Gemma 3 1B GGUF
  # in the app (libss_llama.so) with 4 role adapters (UNTRAINED until stage 5's adapters exist), swapped per conversation.
  STEP_FILES=""
  adb shell wm size 540x1170; adb shell wm density 210; sleep 2
  shot64() { base64 -w 2000 < "$OUT/shots/team-$1.png" | sed "s/^/SHOT64 $1 /" || true; }
  tshot() { sleep "${2:-2}"; adb exec-out screencap -p > "$OUT/shots/team-$1.png"; shot64 "$1"; }
  G=build/gguf-g3; log "gguf: $(timeout 2400 bash tools/train/stage5/make_gguf.sh unsloth/gemma-3-1b-it $G q8_0 2>&1 | tail -6 | tr '\n' ' ')"
  adb shell run-as $PKG mkdir -p files/llama
  for f in base lora-worker lora-retry lora-judge lora-plan; do
    adb push "$G/$f.gguf" /data/local/tmp/$f.gguf > /dev/null && adb shell "run-as $PKG cp /data/local/tmp/$f.gguf files/llama/$f.gguf" && adb shell rm /data/local/tmp/$f.gguf
  done
  log "on the device: $(adb shell run-as $PKG ls -l files/llama | tr '\n' ' ' | tr -s ' ')"
  adb reverse tcp:8765 tcp:8765
  quick "coordinator: the real Gemma 4 E2B (CPU build) on the runner" ai-remote http://127.0.0.1:8765
  WAIT=600; quick "workers: Gemma 3 1B GGUF + 4 role adapters through llama.cpp (debug switch ai-llama), 1 try per step" ai-llama llama 1 gemma3; WAIT=300
  echo "LLAMALINE load $LAST_RES $(echo "$LAST_LINE" | sed 's/.*SSTEST[^:]*: //' | cut -c1-600)"
  WAIT=1800; quick "llama speed: short prompt, then the worker's system prompt" ai-llama-bench 32; WAIT=300
  echo "LLAMALINE bench $LAST_RES ${LAST_DT}s $(echo "$LAST_LINE" | sed 's/.*SSTEST[^:]*: //' | cut -c1-700)"
  grep -E "SsLlama" "$OUT/logcat.txt" | tail -25 | sed 's/^/LLAMALOG /' | cut -c1-200
  cmd clear clear-all > /dev/null; cmd ui-close ui-close > /dev/null; cmd view view iso > /dev/null
  quick "chat open" ai-chat open
  ( sleep 120; tshot l2-working 0 ) & MIDPIDS+=($!)
  WAIT=2700; quick "team: flange (worker = 1B + worker adapter, judge = 1B + judge adapter), then copy" ai-team-say "$(printf '%s' "team: make a flange 80 mm diameter 10 mm thick with 4 holes of 8 mm on a 60 mm circle, then copy it once" | base64 -w0)" DONE 2600; WAIT=300
  echo "LLAMALINE team $LAST_RES ${LAST_DT}s $(echo "$LAST_LINE" | sed 's/.*SSTEST[^:]*: //' | cut -c1-2500)"
  tshot l3-result
  cmd team-cancel ai-team-cancel > /dev/null
  grep -E "SsLlama" "$OUT/logcat.txt" | tail -20 | sed 's/^/LLAMALOG /' | cut -c1-300
  adb shell dumpsys meminfo $PKG | grep -E "TOTAL PSS|TOTAL RSS|Native Heap" | head -3 | sed 's/^/LLAMAMEM /'
  cmd ai-chat ai-chat close > /dev/null; cmd fit fit > /dev/null; tshot l4-view
  adb shell wm size reset; adb shell wm density reset
elif [ "$PLAN" = spot-chat-team ]; then  # ---- AI team with the REAL Gemma 4 E2B CPU build (owner 2026-12-06) ----
  # The name starts with spot-chat so emulator.yml starts the model server on the runner (model= the stage export, e.g.
  # solidsketch-model-final); the app talks to it through adb reverse (ai-remote), as the spot-chat plans do.
  STEP_FILES=""
  adb shell wm size 540x1170; adb shell wm density 210; sleep 2
  shot64() { base64 -w 2000 < "$OUT/shots/team-$1.png" | sed "s/^/SHOT64 $1 /" || true; }
  tshot() { sleep "${2:-2}"; adb exec-out screencap -p > "$OUT/shots/team-$1.png"; shot64 "$1"; }
  T=1800  # seconds a team request may take on the CPU model
  tsay() { local label=$1 text=$2 want=$3 shotname=$4 b
    if [ "$text" = "-" ]; then b=-; else b=$(printf '%s' "$text" | base64 -w0); fi
    WAIT=$((T + 60)); quick "$label" ai-team-say "$b" "$want" $T; WAIT=300
    echo "TEAMLINE $shotname $LAST_RES ${LAST_DT}s $(echo "$LAST_LINE" | sed 's/.*SSTEST[^:]*: //' | cut -c1-2500)"
    tshot "$shotname"; }
  # after a case: a run still going or waiting on the user is cancelled, so it cannot block the next case
  tclean() { cmd team-cancel ai-team-cancel > /dev/null; }
  adb reverse tcp:8765 tcp:8765
  quick "the real Gemma 4 E2B (CPU build) on the runner" ai-remote http://127.0.0.1:8765
  cmd clear clear-all > /dev/null; cmd ui-close ui-close > /dev/null; cmd view view iso > /dev/null
  quick "chat open" ai-chat open
  tsay "1 dictionary path with the real model loaded" "team: extrude a 40x20 rectangle 10 mm, then copy it twice" DONE 1-extrude-copy
  tclean; cmd clear clear-all > /dev/null
  # control: the same flange in the normal chat (one agent, no team), to compare the team's worker with the chat agent
  for q in "make a flange 80 mm diameter 10 mm thick with 4 holes of 8 mm on a 60 mm circle" "اعمل فلانشة قطرها 80 مم وسمكها 10 مم فيها 4 خروم قطر 8 مم على دايرة 60 مم"; do
    WAIT=960; quick "0 control, normal chat: $q" ai-say "$(printf '%s' "$q" | base64 -w0)" model 900; WAIT=300
    echo "TEAMLINE 0-control $LAST_RES ${LAST_DT}s $(echo "$LAST_LINE" | sed 's/.*SSTEST[^:]*: //' | cut -c1-1500)"
    tshot 0-control-$(printf '%s' "$q" | head -c 4 | od -An -tx1 | tr -d ' \n'); cmd clear clear-all > /dev/null
  done
  tsay "2 flange (worker = Gemma), then copy (exact)" "team: make a flange 80 mm diameter 10 mm thick with 4 holes of 8 mm on a 60 mm circle, then copy it once" DONE 2-flange-copy
  tsay "4a save case 2 as a skill with holes=4" "save this as skill flange with parameters holes=4" none 4a-saved
  tclean; cmd clear clear-all > /dev/null
  # 3 + 5: the Arabic request, and "فين وصلنا" while it runs
  tsay "3 Arabic flange + copy (start)" "فريق: اعمل فلانشة قطرها 80 مم وسمكها 10 مم فيها 4 خروم قطر 8 مم على دايرة 60 مم، وبعدين انسخها مرة واحدة" none 3a-started
  sleep 25
  tsay "5 فين وصلنا (mid-run)" "فين وصلنا" none 5-status-midrun
  tsay "3 Arabic flange + copy (end)" - DONE 3-arabic-done
  tclean; cmd clear clear-all > /dev/null
  tsay "4b the skill again with holes=6" "run skill flange holes=6" DONE 4b-skill-holes6
  tclean; cmd clear clear-all > /dev/null
  tsay "6 one sentence, no 'then' (the liaison's model plans it)" "team: make a flange 80 mm diameter 10 mm thick with 4 holes of 8 mm on a 60 mm circle and a copy of it next to it" DONE 6-planner
  tclean; cmd ai-chat ai-chat close > /dev/null; cmd fit fit > /dev/null; tshot 7-final-view
  adb shell wm size reset; adb shell wm density reset
  # the model's turns (what it planned and answered), short
  python3 -I - "${AI_LOOP_LOG:-logs/ai_loop_turns.jsonl}" <<'PY' || true
import json, sys
for l in open(sys.argv[1], encoding="utf-8"):
    try: r = json.loads(l)
    except Exception: continue
    if "answer" in r: print("TURN", r.get("id"), int(r.get("ms", 0)), "ms |", r["sent"][-160:].replace("\n", " "), "=>", r["answer"][:400].replace("\n", " "))
PY
  [ -n "$(adb shell pidof $PKG | tr -d '\r')" ] && log "app still running after team: OK" || log "PROBLEM: the app is not running"
elif [ "$PLAN" = spot-chat-skillcalls ]; then  # ---- owner 2026-12-08 ~14:40: does the CURRENT model emit load_skill? (7 requests, real Gemma CPU build, no training) ----
  STEP_FILES=""
  adb reverse tcp:8765 tcp:8765
  quick "the real Gemma 4 E2B (CPU build) on the runner" ai-remote http://127.0.0.1:8765
  cmd clear clear-all > /dev/null; cmd ui-close ui-close > /dev/null; cmd view view iso > /dev/null
  quick "chat open" ai-chat open
  n=0
  for q in "make a bushing 30 mm outer diameter, 20 mm bore, 25 mm long" "make a stepped shaft: 20 mm diameter 40 mm long, then 30 mm diameter 30 mm long, then 16 mm diameter 20 mm long" "make an L bracket 60 x 40 mm legs, 5 mm thick, 30 mm wide" "make a plate 100 x 60 x 8 mm with 4 holes of 6 mm diameter near the corners" "how do I make a chamfer on an edge?" "make a box 20 x 30 x 10 mm" "delete last"; do
    n=$((n+1)); WAIT=960; quick "$n: $q" ai-say "$(printf '%s' "$q" | base64 -w0)" model 900; WAIT=300
    echo "SKILLCASE $n $LAST_RES ${LAST_DT}s $q"
    cmd clear clear-all > /dev/null
  done
  cp "${AI_LOOP_LOG:-logs/ai_loop_turns.jsonl}" "$OUT/ai-turns.txt" 2>/dev/null || true
  python3 -I - "${AI_LOOP_LOG:-logs/ai_loop_turns.jsonl}" <<'PY' || true
import json, sys
for l in open(sys.argv[1], encoding="utf-8"):
    try: r = json.loads(l)
    except Exception: continue
    if "answer" in r: print("TURN", r.get("id"), int(r.get("ms", 0)), "ms |", r["sent"][-200:].replace("\n", " "), "=>", r["answer"][:500].replace("\n", " "))
PY
elif [ "${PLAN#spot-}" != "$PLAN" ]; then  # ---- AI plan Phase 1 spot check (owner 2026-12-04, round 2 rules) ----
  # spot-replay-<k>of<n>: shard k of every sample in tests/ai/spot/replay.txt, its calls.jsonl on the editor's own AI host
  # (no model). spot-chat-<family>-<k>of<n>: shard k of that family's samples in chat.txt, the PDF in the chat with the real
  # Gemma 4 E2B CPU build on the runner (adb reverse). ai-measure after each; scripts/spot_compare.py compares with truth.json.
  # If the app stops, its crash is saved (crash-<id>.txt), the app is started again and the run goes on (round 1 lost 9).
  STEP_FILES=""
  SH=${PLAN##*-}; K=${SH%of*}; NS=${SH#*of}
  case $PLAN in spot-replay-*) MODE=R; LIST=tests/ai/spot/replay.txt; FAM="";; *) MODE=C; LIST=tests/ai/spot/chat.txt; FAM=${PLAN#spot-chat-}; FAM=${FAM%-*};; esac
  F=tests/ai/spot/files
  remote() { [ $MODE = C ] && { adb reverse tcp:8765 tcp:8765; quick "the real Gemma 4 E2B (CPU build) on the runner" ai-remote http://127.0.0.1:8765; }; true; }
  remote
  idx=0
  for id in $(cat $LIST); do
    fam=${id%-*}
    [ -n "$FAM" ] && [ "$fam" != "$FAM" ] && continue
    idx=$((idx + 1)); [ $(( (idx - 1) % NS + 1 )) = "$K" ] || continue
    if [ $MODE = R ]; then
      adb shell "run-as $PKG sh -c 'cat > files/$id.calls.jsonl'" < $F/$id.calls.jsonl
      cmd clear clear-all > /dev/null
      WAIT=600; quick "R $id replay" ai-replay $id.calls.jsonl; WAIT=300
      quick "R $id measure" ai-measure
      adb shell "run-as $PKG rm -f files/$id.calls.jsonl"
    else
      adb shell "run-as $PKG sh -c 'cat > files/$id.pdf'" < $F/$id.pdf
      cmd clear clear-all > /dev/null; cmd view view iso > /dev/null
      cmd chat ai-chat open > /dev/null; sleep 1
      quick "C $id attach" ai-attach $id.pdf
      WAIT=900; quick "C $id chat" ai-say "$(printf 'Model the part in the attached drawing.' | base64 -w0)" model 840; WAIT=300
      quick "C $id measure" ai-measure
      cmd chat ai-chat close > /dev/null; cmd fit fit > /dev/null; sleep 1; shot "spot-$id"
    fi
    if [ -n "${DEAD:-}" ]; then
      log "PROBLEM: the app stopped at $id; crash saved, starting it again"
      adb logcat -d -b crash > "$OUT/crash-$id.txt" 2>&1 || true
      echo "| - | APP STOPPED at $id | fail | 0 | see crash-$id.txt |" >> "$OUT/steps.md"
      DEAD=""; adb shell am start -W -n $PKG/.EditorActivity > /dev/null 2>&1; sleep 8; remote
    fi
  done
  [ $MODE = C ] && cp "${AI_LOOP_LOG:-logs/ai_loop_turns.jsonl}" "$OUT/ai-turns.txt" 2>/dev/null || true
elif [ "$PLAN" = bolt ]; then  # ---- SKILLS-LOOP (owner 2026-12-03): the bolt drawing in the chat, 3 runs, REAL Gemma ----
  # The model: gemma-4-E2B-it.litertlm (CPU build, same repo as the phone's sm8750 NPU file) served by the workflow on this
  # runner (tools/ai_loop/gemma_server.py), reached through adb reverse; the app's own agents, grammar, skills and geometry.
  STEP_FILES=""
  adb reverse tcp:8765 tcp:8765
  adb shell "run-as $PKG sh -c 'cat > files/Bolt_M12_drawing.pdf'" < tests/ai/bolt/Bolt_M12_drawing.pdf
  quick "the real Gemma 4 E2B (CPU build) on the runner" ai-remote http://127.0.0.1:8765
  for r in 1 2 3; do
    cmd clear clear-all > /dev/null; cmd view view iso > /dev/null
    cmd chat ai-chat open > /dev/null; sleep 2
    quick "run $r: attach Bolt_M12_drawing.pdf" ai-attach Bolt_M12_drawing.pdf; shot bolt-$r-1-attached
    WAIT=1500; quick "run $r: 'Model the part in the attached drawing.'" ai-say "$(printf 'Model the part in the attached drawing.' | base64 -w0)" model 1400; WAIT=300
    sleep 3; shot bolt-$r-2-chat
    quick "run $r: measure (want 2 bodies: bolt 21.94 x 19 x 88 z -8..80 vol 10789.5; nut 21.94 x 19 x 7 z 40..47 vol 1464.6)" ai-measure
    cmd chat ai-chat close > /dev/null
    for v in front side iso; do cmd v view $v > /dev/null; cmd fit fit > /dev/null; sleep 2; shot bolt-$r-3-$v; done
  done
  cp "${AI_LOOP_LOG:-logs/ai_loop_turns.jsonl}" "$OUT/ai-turns.txt" 2>/dev/null || echo "no server log" > "$OUT/ai-turns.txt"
elif [ "$PLAN" = team ]; then  # ---- AI team (owner 2026-12-06, docs/ai/IN-APP-AGENTS.md): liaison / worker / reviewer, skills ----
  STEP_FILES=""
  # the phone's layout (411 dp wide, as 1080x2340 at 420 dpi) at half the pixels, so each shot fits in the job log
  adb shell wm size 540x1170; adb shell wm density 210; sleep 2
  cmd ui-close ui-close > /dev/null; cmd view view iso > /dev/null
  quick "scripted model (TEST model, not Gemma; only the rose step reaches it; 2.5 s per answer)" ai-fake 2500
  quick "chat open" ai-chat open
  # each shot also goes into the job log as a small JPEG (SHOT64 <name> <base64>), so the run can be looked at where the
  # artifact storage cannot be reached
  # (lines of 2000 characters: one very long line stopped the run, 47680947979)
  shot64() { base64 -w 2000 < "$OUT/shots/team-$1.png" | sed "s/^/SHOT64 $1 /" || true; }
  tshot() { sleep "${2:-2}"; adb exec-out screencap -p > "$OUT/shots/team-$1.png"; shot64 "$1"; }
  tsay() { local label=$1 text=$2 want=$3 shotname=$4
    WAIT=300; quick "$label" ai-team-say "$(printf '%s' "$text" | base64 -w0)" "$want" 240; WAIT=300
    tshot "$shotname"; }
  tsay "a normal command stays normal (no team): delete last (the crankshaft goes)" "delete last" none 01-normal
  tsay "interval for the next run, set in the chat (Arabic)" "تقرير كل 5 دقايق" none 02-interval
  tsay "team: extrude a 40x20 rectangle 10 mm, then copy it twice (2 checked steps, 3 bodies)" "team: extrude a 40x20 rectangle 10 mm, then copy it twice" DONE 03-extrude-copy
  cmd ai-chat ai-chat close > /dev/null; cmd view view iso > /dev/null; cmd fit fit > /dev/null; tshot 04-bodies
  quick "chat open" ai-chat open
  tsay "save as skill with a parameter (Arabic)" "احفظ الخطوات دي باسم بلوك مستطيل بمتغيرات w=40" none 05-saved
  tsay "skills list (the Skills panel opens)" "skills" none 06-skills
  tsay "run the skill with w=60 (2 more checked steps)" "شغّل skill بلوك مستطيل w=60" DONE 07-skill-run
  ( sleep 3; tshot 08a-while-working 0 ) & MIDPIDS+=($!)  # the task list while the worker tries the rose
  tsay "team with a step the TEST model cannot do: 3 tries, then it waits for the user" "team: box 30 x 30 x 10, then draw a rose" WAITING_USER 08-failed
  tsay "where are we? (Arabic, status now)" "فين وصلنا" none 09-status
  tsay "skip the failed step: the run ends" "skip" DONE 10-skipped
  cmd ai-chat ai-chat close > /dev/null; cmd fit fit > /dev/null; tshot 11-final
  quick "Undo: the last team step only (the box goes)" undo
  cmd fit fit > /dev/null; tshot 12-after-undo
  quick "chat open" ai-chat open
  tsay "four dictionary steps in one team request (four checked undo steps)" "team: box 20 x 20 x 20; box 25 x 25 x 25; box 30 x 30 x 30; box 35 x 35 x 35" DONE 13-four-boxes
  adb shell wm size reset; adb shell wm density reset
  [ -n "$(adb shell pidof $PKG | tr -d '\r')" ] && log "app still running after team: OK" || log "PROBLEM: the app is not running"
elif [ "$PLAN" = ag ]; then  # ---- AI agents (owner 2026-12-02): the chat splits a request into 3 agents (scripted model) ----
  # the user guide's run: the crankshaft (opened above), "3 agents: ...", the result from front / top / 3D, one Undo, the
  # same request again with agent 3 cancelled. The traces (ai-run-1.json, ai-undo.json, ai-run-2.json) come back with the run.
  STEP_FILES="ai-run-1.json ai-undo.json ai-run-2.json"
  cmd ui-close ui-close > /dev/null; cmd view view iso > /dev/null
  WAIT=300; quick "AI agents: '3 agents: a base plate with two pins; hollow the cube; three spheres in a row'" ai-agents 1100 run1 ai-run-1.json
  sleep 3; adb exec-out screencap -p > "$OUT/shots/ag-done.png"
  cmd ui-close ui-close > /dev/null; cmd ai-chat ai-chat close > /dev/null
  for v in front top iso; do log "guide view $v"; cmd view view $v > /dev/null; sleep 3; adb exec-out screencap -p > "$OUT/shots/ag-view-$v.png"; done
  quick "  one Undo takes back the last finished agent only (one step)" ai-undo1; sleep 3; adb exec-out screencap -p > "$OUT/shots/ag-undo1.png"
  cmd ui-close ui-close > /dev/null
  WAIT=300; quick "AI agents again, agent 3 cancelled (long press) 9 s after the split: its work taken back" ai-agents 1100 cancel3 ai-run-2.json
  sleep 9; adb exec-out screencap -p > "$OUT/shots/ag-cancel-done.png"  # the chat's summary of run 2 is on the recording
  [ -n "$(adb shell pidof $PKG | tr -d '\r')" ] && log "app still running after ag: OK" || log "PROBLEM: the app is not running"
elif [ "$PLAN" = npu-audio ]; then  # ---- owner 2026-12-07: "tf_lite_audio_encoder_hw not found" on the S25 Ultra ----
  # The app's own load path (AiService, CPU backend on the emulator only) with a model that has NO audio and NO vision
  # encoder (FunctionGemma 270M CPU build, public): the engine must get no encoder backend and the conversation must start.
  STEP_FILES=""
  M=build/npu-audio; mkdir -p "$M"
  curl -fsSL --retry 3 -o "$M/m.litertlm" https://huggingface.co/soniqo/FunctionGemma-270M-LiteRT-LM/resolve/main/model.litertlm || log "PROBLEM: model download"
  log "test model: $(stat -c %s "$M/m.litertlm" 2>/dev/null) bytes (no audio, no vision)"
  adb push "$M/m.litertlm" /sdcard/Download/gemma-4-E2B-it_qualcomm_sm8750.litertlm > /dev/null && log "pushed as the Download model"
  adb shell appops set $PKG MANAGE_EXTERNAL_STORAGE allow
  adb shell am force-stop $PKG; sleep 2; adb shell am start -W -n $PKG/.EditorActivity > /dev/null; sleep 10
  quick "AI panel opens (the model loads in the :ai process)" ui-ai
  for i in $(seq 1 20); do WAIT=120; cmd ai-state ai-state > /dev/null; WAIT=300; echo "$LAST_LINE" | grep -qE "state=(copying|loading|idle) " || break; done
  WAIT=120; quick "model state: ready (no encoder backend for a model without encoders)" ai-state; WAIT=300
  echo "NPUAUDIO $LAST_LINE" | cut -c1-800
  adb exec-out screencap -p > "$OUT/shots/npu-audio-state.png"
  grep -E "SsAi.*(loading|encoders|NPU load failed|model input)" "$OUT/logcat.txt" | tail -6 | sed 's/^/NPUAUDIO log: /'
  N=$((N + 1)); echo "$LAST_LINE" | grep -q "state=ready" && r=ok || r=fail
  printf '| %d | %s | %s | 0 | %s |\n' $N "no-audio model: conversation created" $r "$(echo "$LAST_LINE" | cut -c1-300 | tr '|' '·')" >> "$OUT/steps.md"
elif [ "$PLAN" = apk-model ]; then  # ---- owner 2026-12-06 13:10 Cairo: the big APK with a stage model inside ----
  # the parts are joined + sha256-checked on the first start (5 GB: minutes); the emulator has no NPU, so the load then
  # fails (expected); pass = install OK, unpack + sha256 OK ("checked" in the model line), no crash
  STEP_FILES=""
  quick "AI panel opens (starts the model unpack)" ui-ai; sleep 2; adb exec-out screencap -p > "$OUT/shots/apk-ai-panel.png"
  for i in $(seq 1 30); do  # no table row while it still copies / loads (60 s per poll in the app)
    WAIT=120; cmd ai-state ai-state > /dev/null; WAIT=300
    echo "$LAST_LINE" | grep -qE "state=(copying|loading|idle) " || break
  done
  WAIT=120; quick "model state after unpack (NPU load fails on the emulator: expected)" ai-state; WAIT=300
  adb exec-out screencap -p > "$OUT/shots/apk-ai-state.png"
  quick "AI diagnostics (model line)" ai-diag
  # the loader route must match the bundle format (owner's phone 2026-12-08: LiteRT-LM was handed genie.tar): a Genie bundle
  # is never opened by the LiteRT-LM loader (no "not a LiteRT-LM model"), and /genie's own unpack + sha256 runs here
  if echo "$LAST_LINE" | grep -q "Genie bundle"; then
    # the libraries the /genie route needs must be in the APK (phone ABI): libGenie.so (QAIRT) and libss_genie.so (our JNI)
    for L in libGenie.so libss_genie.so libQnnHtpNetRunExtensions.so; do
      if [ -z "${APKLIST:-}" ]; then APKLIST=$(unzip -Z1 "$1" 2>/dev/null || true); fi  # a list first: grep -q on a pipe + pipefail = false negative
      if printf '%s\n' "$APKLIST" | grep -qx "lib/arm64-v8a/$L"; then log "APK has lib/arm64-v8a/$L: OK"
      else N=$((N + 1)); printf '| %d | Genie bundle but %s missing in the APK | fail | 0 | the /genie route cannot load |\n' $N $L >> "$OUT/steps.md"; fi
    done
    if echo "$LAST_LINE" | grep -q "is not a LiteRT-LM model"; then N=$((N + 1)); printf '| %d | loader route (Genie bundle) | fail | 0 | LiteRT-LM got the bundle |\n' $N >> "$OUT/steps.md"
    else log "loader route: Genie bundle -> /genie, LiteRT-LM not used: OK"; fi
    # the Genie model loads BY ITSELF (owner 2026-12-09): the AI panel (ui-ai) started it; wait for its end state
    for i in $(seq 1 90); do
      WAIT=120; cmd ai-diag ai-diag > /dev/null; WAIT=300
      echo "$LAST_LINE" | grep -qE "state (failed|ready)" && break
      sleep 15
    done
    echo "GENIE_DIAG $(echo "$LAST_LINE" | sed 's/.*SSTEST[^:]*: //' | cut -c1-1800)" | tee -a "$OUT/run.log"
    for need in "route: Genie bundle" "step 1 ok" "step 2 ok" "step 3a bundle files: all present"; do
      if echo "$LAST_LINE" | grep -q "$need"; then log "genie auto-load: '$need' OK"
      else N=$((N + 1)); printf '| %d | genie auto-load step | fail | 0 | missing: %s |\n' $N "$need" >> "$OUT/steps.md"; fi
    done
    # the NPU load itself fails on the emulator (no libGenie for x86_64): the diagnostics must NAME that step
    if echo "$LAST_LINE" | grep -q "FAILED at step 3"; then log "genie auto-load: the failing step is named (step 3, NPU runtime): OK"
    elif echo "$LAST_LINE" | grep -q "state ready"; then log "genie auto-load: ready"
    else N=$((N + 1)); printf '| %d | genie diagnostics name the failing step | fail | 0 | no "FAILED at step" line |\n' $N >> "$OUT/steps.md"; fi
    adb exec-out screencap -p > "$OUT/shots/apk-genie-state.png"
    # stage 5 (agent 4): does a BASE-ONLY update keep the model splits? Same base + one extra asset, re-signed with the same key, installed
    # as a partial install (-p = keep the installed splits). Result in $OUT/base-only-update.txt (evidence, not a gate: not a step failure)
    if [ -n "${SPLITS:-}" ]; then
      BU="$OUT/base-only-update.txt"; : > "$BU"; BTD=$(ls -d "${ANDROID_SDK_ROOT:-$ANDROID_HOME}"/build-tools/* | sort -V | tail -1); KSF=${SS_DEBUG_KEYSTORE:-$HOME/.android/debug.keystore}; [ -f "$KSF" ] || KSF=$PWD/.ss-debug.keystore  # the emulator runner does not pass the env and clears ~/.android
      B2=$OUT/base2.apk; cp "$1" "$B2.in"
      python3 -I -c "import zipfile,sys; z=zipfile.ZipFile(sys.argv[1],'a'); z.writestr('assets/ss-base-update-probe.txt','base-only update probe'); z.close()" "$B2.in" \
        && "$BTD/zipalign" -f -p 4 "$B2.in" "$B2.al" \
        && "$BTD/apksigner" sign --ks "$KSF" --ks-key-alias androiddebugkey --ks-pass pass:android --key-pass pass:android --v4-signing-enabled false --in "$B2.al" --out "$B2" 2>> "$BU" || echo "could not build base2" >> "$BU"
      rm -f "$B2.in" "$B2.al" "$B2.idsig"
      { echo "before: $(adb shell pm path $PKG | tr -d '\r' | sed 's|.*/||' | tr '\n' ' ')"
        echo "base cert: $(bash scripts/print_apk_cert.sh "$1")"; echo "base2 cert: $(bash scripts/print_apk_cert.sh "$B2")"
        echo "--- pm clear first (the emulator disk is too small for 5.5 GB splits + the 5.5 GB unpacked copy + a staged update: INSUFFICIENT_STORAGE, run 48243261708)"
        adb shell pm clear $PKG | tr -d '\r'; adb shell df /data | tail -1 | tr -d '\r'
        echo "--- adb install-multiple -r -p $PKG base2.apk (base only, same versionCode)"
        adb install-multiple --no-incremental -r -p $PKG "$B2" 2>&1 | tail -3
        echo "after: $(adb shell pm path $PKG | tr -d '\r' | sed 's|.*/||' | tr '\n' ' ')"
        echo "versionCode installed: $(adb shell dumpsys package $PKG | grep -m1 versionCode | tr -d '\r')"
        echo "splits registered: $(adb shell dumpsys package $PKG | grep -m1 -i 'splits=' | tr -d '\r')"; } >> "$BU" 2>&1
      # the unpacked copy is gone (pm clear): the AI panel unpacks again from the asset parts, which live in the SPLITS = proof they survived
      adb shell am start -W -n $PKG/.EditorActivity > /dev/null 2>&1; sleep 15   # pm clear stopped the app
      quick "AI panel after the base-only update (re-unpacks the model from the splits)" ui-ai; sleep 2
      for i in $(seq 1 90); do WAIT=120; cmd ai-diag ai-diag > /dev/null; WAIT=300; echo "$LAST_LINE" | grep -qE "state (failed|ready)" && break; sleep 15; done
      WAIT=120; cmd ai-diag ai-diag > /dev/null; WAIT=300
      echo "ai-diag after the base-only update: $(echo "$LAST_LINE" | sed 's/.*SSTEST[^:]*: //' | cut -c1-500)" >> "$BU"
      adb shell "run-as $PKG ls -l files/model" >> "$BU" 2>&1 || true
      cat "$BU" | tee -a "$OUT/run.log"
    fi
  elif echo "$LAST_LINE" | grep -q "in the APK.*checked"; then log "model unpacked and sha256 checked: OK"
  else N=$((N + 1)); printf '| %d | model unpacked + sha256 checked | fail | 0 | %s |\n' $N "$(echo "$LAST_LINE" | cut -c1-300 | tr '|' '·')" >> "$OUT/steps.md"; fi
  adb shell "run-as $PKG ls -l files/model" >> "$OUT/run.log" 2>&1 || true
elif [ "$PLAN" = ai0 ] || [ "$PLAN" = ai1 ] || [ "$PLAN" = k0 ] || [ "$PLAN" = k1 ] || [ "$PLAN" = k2 ]; then  # k0 (M10 K0): the ai0 checks of the base (ai0c) + Sky on / off
   # AI-0 (owner 2026-11-24): the app opens and the AI panel does not crash without the model
  STEP_FILES=""
  quick "AI panel opens" ui-ai; sleep 2; adb exec-out screencap -p > "$OUT/shots/ai-panel.png"
  WAIT=120; quick "AI service state (fake model in the APK: unpacked + sha256; the NPU load then fails, no crash)" ai-state; WAIT=300
  sleep 2; adb exec-out screencap -p > "$OUT/shots/ai-panel-state.png"
  quick "AI diagnostics shown (libraries, paths, log)" ai-diag
  quick "AI library set PR #407 (the :ai process restarts)" ai-set pr407
  WAIT=120; quick "  state with PR #407 set (no crash)" ai-state; WAIT=300
  quick "  diagnostics with PR #407 set" ai-diag
  sleep 2; adb exec-out screencap -p > "$OUT/shots/ai-panel-pr407.png"
  quick "AI library set back to Maven" ai-set maven
  WAIT=120; quick "  state with Maven set (no crash)" ai-state; WAIT=300
  cmd ui-close ui-close > /dev/null
  cmd only-first only-first > /dev/null
  WAIT=180; step "AI-1 AgentLoop on real geometry (box, cylinder, subtract, list, rotate, move, shell, list)" ai-script; WAIT=300
  step "Undo the whole AI-1 request (one step)" undo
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
      for k in L C O S B D W Y G N U A I Z; do WAIT=60; quick "  trace $k" sky replay $k.json; case $k in S|G) sleep 2; adb shell input keyevent 4; sleep 1;; esac; done; WAIT=300  # S = Save, G = Open: close the system picker they open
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
      quick "The Sky label shows the build's versionName" sky label
      # owner 2026-12-01 bug 3 (rec2): a twist of about -1005 deg flashed, then the body was drawn straight again
      cmd sky sky off > /dev/null; cmd ui-close ui-close > /dev/null
      quick "Bug 3: a new column 10 x 10 x 60" box 10 10 60
      cmd only-last only-last > /dev/null; cmd sky sky on > /dev/null; cmd view view iso > /dev/null; cmd fit fit > /dev/null; sleep 1
      WAIT=180; quick "Bug 3: Twist -2.8 turns (about -1005 deg, as rec2), the hold finger lifted 2.5 s after the circling one" sky twist -2.8 2500; WAIT=300
      sleep 3; adb exec-out screencap -p > "$OUT/shots/bug3-twist-1005.png"
      quick "Bug 3: the body draws its twisted (shown) mesh, not the straight base" sky state
      # rec2 had a thin body touching the column's base: a still hold on a body in contact starts Push to cut (0.45 s),
      # and the circling finger began on the top face (the K3 path)
      quick "Bug 3b: A with a thin body T touching its base" sky d touching
      cmd view view iso > /dev/null; cmd fit fit > /dev/null; sleep 1
      WAIT=180; quick "Bug 3b: Twist A -2.8 turns from its top face 0.3 s after the hold, the hold lifted 2.5 s after the result" sky twist -2.8 2500 Sky_A top; WAIT=300
      sleep 3; adb exec-out screencap -p > "$OUT/shots/bug3b-twist-contact.png"
      quick "Bug 3b: A keeps its twist and draws it" sky state Sky_A twisted
      # bug 3c: a final Twist that fails is not dropped: the largest tenth of it that passes stays, the flash says so
      cmd sky sky off > /dev/null; cmd ui-close ui-close > /dev/null
      quick "Bug 3c: a new column 10 x 10 x 60" box 10 10 60
      cmd only-last only-last > /dev/null; cmd sky sky on > /dev/null; cmd view view iso > /dev/null; cmd fit fit > /dev/null; sleep 1
      quick "Bug 3c: (test) a final Twist over 90 deg fails" sky twistfail 90
      WAIT=180; quick "Bug 3c: Twist -1 turn: 90 deg or less is kept, with a message" sky twist -1 300; WAIT=300
      sleep 1; adb exec-out screencap -p > "$OUT/shots/bug3c-kept.png"
      quick "Bug 3c: the body keeps a twist and draws it" sky state - twisted
      quick "  (test) failures off" sky twistfail off
      # K9 video 01: on an empty scene, B written with two fingers (anchor + writer) = a box
      quick "K9 01: N (an empty scene)" sky key N; cmd view view iso > /dev/null
      WAIT=60; quick "K9 01 B written with two fingers: a box" sky replay B.json; WAIT=300; sleep 1; adb exec-out screencap -p > "$OUT/shots/k9-01-box.png"
      quick "  one body, drawn" sky state
      quick "  the box is on screen (B fits the view)" onscreen
    fi
    quick "Sky mode off (UI back)" sky off; sleep 2; adb exec-out screencap -p > "$OUT/shots/k0-sky-off.png"
    [ -n "$(adb shell pidof $PKG | tr -d '\r')" ] && log "app still running after Sky: OK" || log "PROBLEM: the app is not running"
  fi
# ---- M10 K7 / K8 (agent D): the body tools with real fingers (sky/SkyDTests.kt), videos 35 to 45 ----
elif [ "$PLAN" = k7 ] || [ "$PLAN" = k8 ]; then
  STEP_FILES=""
  cmd ui-close ui-close > /dev/null
  dshot() { sleep 1; adb exec-out screencap -p > "$OUT/shots/$1.png"; }
  quick "Sky mode on" sky on
  quick "K7 setup: A 20 x 16 x 30, B 8 x 8 x 10 beside it" sky d setup
  cmd view view iso > /dev/null; cmd fit fit > /dev/null; dshot k7-0-setup
  WAIT=200
  quick "K7 Move (M then V): lift B 5 mm, free on its level, along X into A: stops and sticks (video 45)" sky d move; dshot k7-1-move-stuck
  quick "  state" sky d state
  quick "K7 contact: up the face, past the corner onto the next side, past the top end onto the top (video 35)" sky d slide; dshot k7-2-on-top
  quick "  Undo (Move)" undo; quick "  Undo (Move)" undo; quick "  Undo (Move)" undo; dshot k7-3-undo-side
  quick "  state after 3 undos (back on the +X side; stuck record re-checked)" sky d state
  quick "K9 under: B slides down the side past A's bottom end, under A (video 36)" sky d under; dshot k7-3b-under
  quick "  Undo (under)" undo
  quick "K7 Delete: hold B, write X with a second finger, Undo brings it back (video 40)" sky d delete; dshot k7-4-delete-undo
  quick "K7 Lock: double-tap A and hold 0.9 s; a Move drag is refused; the same again unlocks (video 42)" sky d lock; dshot k7-5-lock
  quick "K7 Group: hold A, quick-tap B; a Move drag on A moves both (video 44)" sky d group; dshot k7-6-group
  quick "  Group off (the same tap again)" sky d ungroup
  if [ "$PLAN" = k8 ]; then
    quick "K8 setup again" sky d setup; cmd view view iso > /dev/null; cmd fit fit > /dev/null
    quick "  B into A's +X side (Move)" sky d move
    quick "K8 Push to cut: hold B still 0.45 s, push it in 4 mm, let go (video 37)" sky d cut; dshot k8-1-cut
    cmd view view front > /dev/null; cmd fit fit > /dev/null; dshot k8-1-cut-front; cmd view view iso > /dev/null; cmd fit fit > /dev/null
    quick "K8 Hinge: hold A, drag B up its swing (video 38)" sky d hinge; dshot k8-2-hinge
    quick "  Undo the hinge" undo
    quick "K8 Bridge: B apart, hold A + a finger on B (video 39)" sky d setup; cmd fit fit > /dev/null
    quick "  bridge" sky d bridge; dshot k8-3-bridge
    quick "K8 Follow path: hold B, one long stroke on empty space (video 41)" sky d path; dshot k8-4-path
    quick "  Undo the path" undo
    quick "K8 Section view: anchor + a straight line across A (video 43)" sky d section; dshot k8-5-section-on
    cmd view view front > /dev/null; dshot k8-5-section-front; cmd view view iso > /dev/null; cmd fit fit > /dev/null
    quick "  the same line again: off" sky d section off; dshot k8-6-section-off
  fi
  WAIT=300
  quick "Sky mode off (UI back)" sky off; dshot k7-9-sky-off
  [ -n "$(adb shell pidof $PKG | tr -d '\r')" ] && log "app still running after K7/K8: OK" || log "PROBLEM: the app is not running"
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
  WAIT=120; quick "K4 Emboss: write I, draw a sine on the top face, write F (video 18)" sky k4 emboss; WAIT=300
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
elif [ "$PLAN" = k3 ]; then  # M10 K3 (agent A, sky-a): the other deformers, each video's gesture with two / three real fingers
  STEP_FILES=""
  k3col() {  # a new 10 x 10 x 60 column alone on screen, Sky on, iso view
    cmd sky sky off > /dev/null; cmd ui-close ui-close > /dev/null
    quick "$1: a new column 10 x 10 x 60" box 10 10 60
    cmd only-last only-last > /dev/null; cmd sky sky on > /dev/null; cmd view view iso > /dev/null; cmd fit fit > /dev/null; sleep 1
  }
  k3shot() { sleep 2; adb exec-out screencap -p > "$OUT/shots/k3-$1-iso.png"; cmd view view front > /dev/null; cmd fit fit > /dev/null; sleep 1
    adb exec-out screencap -p > "$OUT/shots/k3-$1-front.png"; cmd view view iso > /dev/null; cmd fit fit > /dev/null; sleep 1; }
  cmd view view iso > /dev/null; cmd fit fit > /dev/null
  quick "Sky mode on" sky on
  k3col "02 Spin"; adb exec-out screencap -p > "$OUT/shots/k3-00-column.png"
  WAIT=120; quick "K3 02 Spin: anchor on empty space, one circle round the body with the writer finger" sky k3 spin; WAIT=300; k3shot 02-spin
  k3col "03 Bulge / Bend"
  WAIT=120; quick "K3 03 Bulge: both ends pinned, the side dragged right (three fingers)" sky k3 bulge; WAIT=300; k3shot 03a-bulge
  WAIT=120; quick "K3 03 Bend: the bottom pinned, the side dragged left (two fingers)" sky k3 bend; WAIT=300; k3shot 03b-bend
  quick "  state (two Push ops)" sky state
  k3col "05 Neck"
  WAIT=120; quick "K3 05 Neck: two fingers both sides at 0.5 pinch in" sky k3 neck; WAIT=300; k3shot 05a-neck
  WAIT=120; quick "K3 05 Belly: two fingers both sides at 0.75 spread" sky k3 belly; WAIT=300; k3shot 05b-belly
  k3col "06 Bend from a point"
  WAIT=120; quick "K3 06 Bend from a point: hold at 0.35, grab the top end, drag sideways" sky k3 bendpt; WAIT=300; k3shot 06-bendpt
  k3col "07 Taper"
  WAIT=120; quick "K3 07 Taper: hold at 0.3, two fingers on the top face pinch" sky k3 taper; WAIT=300; k3shot 07-taper
  quick "  Undo (one step: Sky: Taper)" undo; sleep 1; adb exec-out screencap -p > "$OUT/shots/k3-07-undo.png"
  quick "  state after Undo (no ops)" sky state
  quick "  Redo" sky redo; sleep 1
  quick "  state after Redo (the taper back)" sky state
  k3col "08 Stretch"
  WAIT=120; quick "K3 08 Stretch: one finger on each end, the top dragged up" sky k3 stretch; WAIT=300; k3shot 08-stretch
  k3col "19 Wave"
  quick "K3 19 V (Wave tool)" sky key V
  WAIT=120; quick "K3 19 Wave: the zigzag of video 19" sky k3 wave; WAIT=300; k3shot 19-wave
  quick "K3 14 T = Top view" sky key T; sleep 2; adb exec-out screencap -p > "$OUT/shots/k3-14-top.png"
  quick "  state of the waved column" sky state
  quick "Sky mode off (UI back)" sky off; sleep 2; adb exec-out screencap -p > "$OUT/shots/k3-off.png"
  [ -n "$(adb shell pidof $PKG | tr -d '\r')" ] && log "app still running after K3: OK" || log "PROBLEM: the app is not running"
elif [ "$PLAN" = k5 ]; then  # M10 K5 (agent A, sky-a): body commands, each video's gesture with real fingers (letters typed)
  STEP_FILES=""
  k5col() {  # a new 10 x 10 x 60 column alone on screen, Sky on, iso view
    cmd sky sky off > /dev/null; cmd ui-close ui-close > /dev/null
    quick "$1: a new column 10 x 10 x 60" box 10 10 60
    cmd only-last only-last > /dev/null; cmd sky sky on > /dev/null; cmd view view iso > /dev/null; cmd fit fit > /dev/null; sleep 1
  }
  k5shot() { sleep 2; adb exec-out screencap -p > "$OUT/shots/k5-$1.png"; cmd fit fit > /dev/null; sleep 1; adb exec-out screencap -p > "$OUT/shots/k5-$1-fit.png"; }
  cmd view view iso > /dev/null; cmd fit fit > /dev/null
  quick "Sky mode on" sky on
  k5col "13 Copy"
  quick "K5 13 C (Copy)" sky key C
  WAIT=120; quick "K5 13 Copy: touch the body, drag the copy out" sky k3 copy; WAIT=300; k5shot 13-copy
  k5col "11 Array"
  WAIT=120; quick "K5 11 Array: three fingers on empty space swipe together" sky k3 array; WAIT=300; k5shot 11-array
  k5col "15 Mirror"
  quick "K5 15 M" sky key M; quick "  then R (Mirror, plane)" sky key R
  WAIT=120; quick "K5 15 Mirror: a line on the ground beside the body" sky k3 mirror; WAIT=300; k5shot 15-mirror
  WAIT=120; quick "K5 15 the twin is live: Twist the original" sky twist 1; WAIT=300; k5shot 15-mirror-twist
  quick "  state: the original holds twist + mirror, drawn twice" sky state
  k5col "16 Polar array"
  quick "K5 16 A (Polar array)" sky key A
  WAIT=120; quick "K5 16 Polar array: hold the centre, sweep a full circle" sky k3 polar; WAIT=300; k5shot 16-polar
  k5col "12 Slice"
  WAIT=120; quick "K5 12 Slice: a fast swipe across the body" sky k3 slice; WAIT=300; k5shot 12-slice
  quick "K5 20 D (Measure)" sky key D
  WAIT=120; quick "K5 20 Measure: tap the ground, then the body's side" sky k3 measure; WAIT=300; adb exec-out screencap -p > "$OUT/shots/k5-20-measure.png"
  WAIT=120; quick "K5 21 Undo: two-finger tap (the slice taken back)" sky k3 undo2; WAIT=300; k5shot 21a-undo
  WAIT=120; quick "K5 21 Redo: three-finger tap (the slice again)" sky k3 redo3; WAIT=300; k5shot 21b-redo
  quick "K5 F (Fit)" sky key F; sleep 1; adb exec-out screencap -p > "$OUT/shots/k5-fit.png"
  quick "K5 H (Help)" sky key H; sleep 1; adb exec-out screencap -p > "$OUT/shots/k5-help.png"; quick "  H again (help off)" sky key H
  k5col "Z Reset"
  WAIT=120; quick "  a Taper to reset" sky k3 taper; WAIT=300
  quick "K5 Z (Reset after 1.5 s)" sky key Z; sleep 3; adb exec-out screencap -p > "$OUT/shots/k5-reset.png"
  quick "  state after Reset (no ops)" sky state
  quick "Sky mode off (UI back)" sky off; sleep 2; adb exec-out screencap -p > "$OUT/shots/k5-off.png"
  [ -n "$(adb shell pidof $PKG | tr -d '\r')" ] && log "app still running after K5: OK" || log "PROBLEM: the app is not running"
elif [ "$PLAN" = k6 ]; then  # ---- M10 K6 (agent C): the Sky sketch commands, videos 22-34, letters and gestures with real fingers ----
  STEP_FILES=""
  for f in tests/sky/golden/traces/*.json; do adb shell "run-as $PKG sh -c 'cat > files/$(basename "$f")'" < "$f"; done
  for f in tests/sky/golden/k6/*.json; do adb shell "run-as $PKG sh -c 'cat > files/k6_$(basename "$f")'" < "$f"; done
  k6shot() { sleep 1; adb exec-out screencap -p > "$OUT/shots/k6-$1.png"; }
  F() { cmd fit fit > /dev/null; }  # the whole result in the shot
  NEW() { quick "  N typed (a big body may lie under the writing corner)" sky key N; }
  L() { WAIT=60; quick "  letter $1 (two fingers: anchor + writer)" sky replay $1.json; WAIT=300; }
  cmd ui-close ui-close > /dev/null
  quick "Sky mode on" sky on
  L N; L B; cmd view view iso > /dev/null; cmd fit fit > /dev/null; k6shot 00-box
  quick "  state after B (column 10 x 10 x 60, axis Z)" sky k6 state
  L N; k6shot 00-new
  WAIT=200; quick "K6 golden: the HTML's 12 solids rebuilt natively from its state" sky k6 golden; WAIT=300
  # 22 Rectangle, 23 Extrude (then Twist on it: a Sky body)
  L R; quick "22 rectangle: drag 0,0 -> 20,24 mm" sky k6 drag 0 0 20 24; k6shot 22-rect
  L Ex; quick "23 extrude: drag up 140 dp" sky k6 lift 140; F; k6shot 23-extrude
  WAIT=120; quick "23 Twist on the new body (it takes every Sky tool)" sky twist 1; WAIT=300; F; k6shot 23-twisted
  quick "  undo the twist" undo; quick "  undo the extrude" undo; k6shot 23-undone
  # 24 Revolve, 25 Helical
  NEW; L R; quick "24 rectangle 0,0 -> 20,24" sky k6 drag 0 0 20 24
  L L; quick "24 axis line beside it: -10,-10 -> 40,-10" sky k6 drag -10 -10 40 -10; k6shot 24-axis
  WAIT=120; quick "24 revolve: hold the axis, one circle" sky k6 revolve 10 1; WAIT=300; F; k6shot 24-revolve
  NEW; L R; quick "25 rectangle 0,0 -> 20,24" sky k6 drag 0 0 20 24
  L L; quick "25 axis line" sky k6 drag -10 -10 40 -10
  WAIT=120; quick "25 helical: circles 2.5 turns while the pin slides 70 mm" sky k6 revolve 10 2.5 70; WAIT=300; F; k6shot 25-helical
  # 26 2D copy, 27 2D mirror
  NEW; L R; quick "26 rectangle 0,0 -> 20,24" sky k6 drag 0 0 20 24
  L C; quick "26 copy: drag from the rectangle to the right" sky k6 drag 10 12 50 12; k6shot 26-copy
  L M; L L; quick "27 mirror line beside them" sky k6 drag -10 -20 -10 60; F; k6shot 27-mirror
  # 28 Sweep
  NEW; quick "28 view as video 28: centred on 10,5, camera distance 88 mm (under the HTML 90: 1 mm grid snap)" sky k6 zoomdist 88 10 5
  L R; quick "28 small rectangle 0,0 -> 3,3 (video 28's)" sky k6 drag 0 0 3 3
  L W; L L; quick "28 sweep path: video 28's own wave (26 points, tests/sky/golden/k6/v28_sweep.json)" sky k6 path -10.00 -14.99 -8.01 -17.61 -6.00 -19.95 -4.00 -21.73 -1.99 -22.78 -0.00 -22.96 2.00 -22.27 4.00 -20.79 6.01 -18.66 7.99 -16.13 10.00 -13.48 12.00 -10.99 14.01 -8.95 16.00 -7.56 18.00 -7.01 20.00 -7.33 22.00 -8.49 24.00 -10.37 26.00 -12.76 28.00 -15.40 30.00 -18.00 32.00 -20.25 34.00 -21.94 36.00 -22.86 38.00 -22.92 40.00 -22.09; F; k6shot 28-sweep
  quick "28 the swept body is like video 28 (HTML solid: volume 2 %, box 1 mm)" sky k6 like v28_sweep 2 1
  # 29 Loft
  NEW; L R; quick "29 rectangle 0,0 -> 10,11 (video 29's)" sky k6 drag 0 0 10 11
  L C; quick "29 copy 20 mm along +Y (video 29's)" sky k6 drag 5 5.5 5 25.5
  L Y; quick "29 loft: drag up to 15 mm (video 29's)" sky k6 liftmm 15; F; k6shot 29-loft
  quick "29 the loft is like video 29 (HTML solid: volume 2 %, box 0.5 mm)" sky k6 like v29_loft 2 0.5
  # 31 Circle, 32 Polyline, 33 Hexagon, 34 Square, each extruded
  NEW; L O; quick "31 circle: centre 10,10, radius to 22,10" sky k6 drag 10 10 22 10; k6shot 31-circle
  L Ex; quick "31 extrude" sky k6 lift 120; F; k6shot 31-extruded
  NEW; L PL; quick "32 polyline: 5 taps, then the first again" sky k6 taps 0 0 30 0 30 15 15 8 0 22 0 0; k6shot 32-polyline
  L Ex; quick "32 extrude" sky k6 lift 120; F; k6shot 32-extruded
  NEW; L 6; quick "33 hexagon: centre 10,10, corner 22,14" sky k6 drag 10 10 22 14; k6shot 33-hexagon
  L Ex; quick "33 extrude" sky k6 lift 120; F; k6shot 33-extruded
  NEW; L 4; quick "34 square: centre 10,10, corner 20,20" sky k6 drag 10 10 20 20; k6shot 34-square
  L Ex; quick "34 extrude" sky k6 lift 120; F; k6shot 34-extruded
  # 30 Save, Open, STL: the letters open Android's pickers (closed again), the files through the same writers
  L S; k6shot 30-save-picker; adb shell input keyevent 4; sleep 1
  L G; k6shot 30-open-picker; adb shell input keyevent 4; sleep 1
  WAIT=60; quick "  letter P (STL after 2 s)" sky replay P.json; WAIT=300; sleep 2; k6shot 30-stl-picker; adb shell input keyevent 4; sleep 1
  quick "30 save the square as sky-k6.ss" sky k6 save sky-k6.ss
  NEW; quick "30 open sky-k6.ss" sky k6 open sky-k6.ss; F; k6shot 30-opened
  quick "30 STL bytes of the model" sky k6 stl
  quick "Sky mode off" sky off; k6shot 99-off
  [ -n "$(adb shell pidof $PKG | tr -d '\r')" ] && log "app still running after K6: OK" || log "PROBLEM: the app is not running"
  # ---- end M10 K6 ----
elif [ "$PLAN" = ovl ]; then  # ---- owner 2026-12-01: the 36 Sky overlays + markers A, B, C, shot during each gesture ----
  STEP_FILES=""
  for f in tests/sky/golden/traces/*.json; do adb shell "run-as $PKG sh -c 'cat > files/$(basename "$f")'" < "$f"; done
  ms() { for t in 0.3 0.6 0.9 1.2 1.5 1.8 2.2 2.6 3.0 3.5; do midshot "ovl-$1-$t" $t; done; }  # 10 shots during the next step
  msl() { for t in 0.5 1.5 2.5 3.5 4.5 5.5 6.5 7.5 8.5 9.5; do midshot "ovl-$1-$t" $t; done; }  # the K7 / K8 tests take longer
  after() { sleep 1; adb exec-out screencap -p > "$OUT/shots/ovl-$1-after.png"; }
  col() { cmd sky sky off > /dev/null; cmd ui-close ui-close > /dev/null; quick "$1: a new column 10 x 10 x 60" box 10 10 60
    cmd only-last only-last > /dev/null; cmd sky sky on > /dev/null; cmd view view iso > /dev/null; cmd fit fit > /dev/null; sleep 1; }
  L() { WAIT=60; quick "  letter $1" sky replay $1.json; WAIT=300; }
  cmd view view iso > /dev/null; cmd fit fit > /dev/null
  quick "Sky mode on" sky on
  col "A rings"; after A-rings
  ms 03-hint; WAIT=60; quick "03 hint + C: one finger held on the body" sky hold 0.5 2500; WAIT=300
  col "01"; ms 01-twist; WAIT=120; quick "01 Twist" sky twist 2; WAIT=300
  col "02"; ms 02-spin; WAIT=120; quick "02 Spin" sky k3 spin; WAIT=300
  col "04"; ms 04-bulge; WAIT=120; quick "04 Bulge (B: pinned ends)" sky k3 bulge; WAIT=300
  col "05"; ms 05-neck; WAIT=120; quick "05 Neck" sky k3 neck; WAIT=300
  col "06"; ms 06-bendpt; WAIT=120; quick "06 Bend from a point" sky k3 bendpt; WAIT=300
  col "07"; ms 07-taper; WAIT=120; quick "07 Taper" sky k3 taper; WAIT=300
  col "B"; ms B-stretch; WAIT=120; quick "B Stretch (pinned ends)" sky k3 stretch; WAIT=300
  col "08"; ms 08-round; WAIT=120; quick "08 Round" sky k4 round; WAIT=300
  col "09"; ms 09-shell; WAIT=120; quick "09 Shell" sky k4 shell; WAIT=300
  col "12"; ms 12-hole; WAIT=120; quick "12 Hole" sky k4 hole; WAIT=300
  col "10"; ms 10-array; WAIT=120; quick "10 Array" sky k3 array; WAIT=300
  col "11"; quick "  A (Polar array)" sky key A; ms 11-polar; WAIT=120; quick "11 Polar" sky k3 polar; WAIT=300
  col "13"; quick "  D (Measure)" sky key D; ms 13-measure; WAIT=120; quick "13 Measure" sky k3 measure; WAIT=300; after 13-measure
  col "21"; quick "  M" sky key M; quick "  R (Mirror plane)" sky key R; ms 21-mirror; WAIT=120; quick "21 Mirror" sky k3 mirror; WAIT=300
  col "23"; quick "23 T = Top view (Plan 2D)" sky key T; after 23-plan2d
  col "36"; ms 36-letter; L C
  # the K7 / K8 body tools on A and B, in the k7 / k8 plans' own order (those pass)
  quick "K7 setup" sky d setup; cmd view view iso > /dev/null; cmd fit fit > /dev/null
  WAIT=200
  msl 34-move; quick "34 / 35 Move (M V): lift, free on its level, along x into A" sky d move
  quick "  state" sky d state
  msl 26-contact; quick "26 Contact: slide on A" sky d slide; after 26-contact
  quick "  undo" undo; quick "  undo" undo; quick "  undo" undo
  quick "  state after 3 undos" sky d state
  # 30 / 32: pictures from the recording (Section stalled under screencaps). The X read as C was an old C copy tool left armed (fixed in SkyInk.endTool)
  sleep 10  # the screencaps of the steps before (msl: up to 9.5 s) must be over
  quick "30 Delete: hold B, write X" sky d delete
  msl 31-lock; quick "31 Lock" sky d lock; after 31-lock
  msl 33-group; quick "33 Group" sky d group; after 33-group
  quick "  group off" sky d ungroup
  quick "K8 setup" sky d setup; cmd view view iso > /dev/null; cmd fit fit > /dev/null; quick "  B into A" sky d move
  msl 27-cut; quick "27 Push to cut" sky d cut
  cmd view view front > /dev/null; cmd fit fit > /dev/null; sleep 1; cmd view view iso > /dev/null; cmd fit fit > /dev/null
  msl 28-hinge; quick "28 Hinge" sky d hinge; quick "  undo" undo
  quick "  setup" sky d setup; cmd fit fit > /dev/null
  msl 29-bridge; quick "29 Bridge" sky d bridge
  quick "  Follow path" sky d path; quick "  undo" undo
  quick "32 Section" sky d section; after 32-section; quick "  off" sky d section off
  WAIT=300
  # the sketch scene (K6)
  quick "  N" sky key N; quick "  view" sky k6 zoomdist 88 0 0
  L R; ms 14-rect; quick "14 Rectangle" sky k6 drag 0 0 20 24
  L Ex; ms 15-extrude; quick "15 Extrude" sky k6 lift 140; quick "  undo" undo
  L L; ms 16-axis; quick "  axis" sky k6 drag -10 -10 40 -10
  ms 16-revolve; WAIT=120; quick "16 Revolve (+ 18 hints while the pin is held)" sky k6 revolve 10 1; WAIT=300
  quick "  N" sky key N; L R; quick "  rect" sky k6 drag 0 0 20 24; L L; quick "  axis" sky k6 drag -10 -10 40 -10
  ms 17-helical; WAIT=120; quick "17 Helical" sky k6 revolve 10 2.5 70; WAIT=300
  quick "  N" sky key N; L O; ms 19-circle; quick "19 Circle" sky k6 drag 10 10 22 10
  quick "  N" sky key N; L 6; ms 20-hexagon; quick "20 Hexagon" sky k6 drag 10 10 22 14
  quick "  N" sky key N; L R; quick "  rect" sky k6 drag 0 0 10 11; L C; quick "  copy" sky k6 drag 5 5.5 5 25.5
  L Y; ms 22-loft; quick "22 Loft" sky k6 liftmm 15
  quick "  N" sky key N; L PL; ms 24-polyline; quick "24 Polyline" sky k6 taps 0 0 30 0 30 15 15 8 0 22 0 0
  quick "  N" sky key N; L R; quick "  rect" sky k6 drag 0 0 3 3; L W; L L
  ms 25-sweep; quick "25 Sweep path" sky k6 path -10 -15 -6 -20 -2 -23 2 -22 6 -19 10 -13 14 -9 18 -7 22 -8 26 -13 30 -18 34 -22 38 -23 40 -22
  quick "Sky mode off" sky off
  # ---- end ovl ----
elif [ "$PLAN" = lf ]; then  # ---- M10 Loft / faces step (owner 2026-12-01): videos 46-50 of solidsketch-sky-v3.html ----
  STEP_FILES=""
  for f in tests/sky/golden/traces/*.json; do adb shell "run-as $PKG sh -c 'cat > files/$(basename "$f")'" < "$f"; done
  for f in tests/sky/golden/v3/*.json; do adb shell "run-as $PKG sh -c 'cat > files/k6_$(basename "$f")'" < "$f"; done
  lfshot() { sleep 1; adb exec-out screencap -p > "$OUT/shots/lf-$1.png"; }
  NEW() { quick "  N typed" sky key N; }
  L() { WAIT=60; quick "  letter $1 (two fingers: anchor + writer)" sky replay $1.json; WAIT=300; }
  cmd ui-close ui-close > /dev/null
  quick "Sky mode on" sky on
  # 48 Move a sketch (A): a square, a circle beside it (a second section, B), M V free on its level, M V up along z
  NEW; quick "48 view as video 48 (centred on 23,-11, camera distance 88)" sky k6 zoomdist 88 23 -11
  L R; quick "48 square 20,-15 -> 26,-7" sky k6 drag 20 -15 26 -7
  L O; quick "48 circle beside it: centre 37,-13, radius 3 (a second section)" sky k6 drag 37 -13 40 -13
  quick "  two sections" sky k6 sec 1 37 -13 0
  L M; L V; quick "48 M V: the circle free on its level over the square" sky k6 skmv 1 23 -11 0 free; lfshot 48-free
  quick "  the circle at 23,-11 on level 0" sky k6 sec 1 23 -11 0
  L M; L V; quick "48 M V: the circle lifted along z to 19 mm" sky k6 skmv 1 23 -11 19; lfshot 48-lifted
  quick "  the circle at 23,-11 on level 19" sky k6 sec 1 23 -11 19
  # B / L1: Y with the sections at different levels lofts through both (Smooth); Y again = Straight
  L Y; sleep 1; lfshot 48-loft
  quick "48 the loft is like video 48 (HTML solid: volume 2 %, box 0.5 mm)" sky k6 like v48_move_sketch_loft 2 0.5
  L Y; sleep 1; lfshot 48-loft-straight
  quick "  state after Y again (Straight)" sky k6 state
  # L1 vase: three circles r 10 / 20 / 8 lifted to 0 / 10 / 25, Y: Smooth through all three
  NEW; quick "L1 view (centred on 0,0, camera distance 88)" sky k6 zoomdist 88 0 0
  L O; quick "L1 circle r 10" sky k6 drag 0 0 10 0
  L O; quick "L1 circle r 20 (a second section)" sky k6 drag 30 0 50 0
  L O; quick "L1 circle r 8 (a third section)" sky k6 drag -30 0 -22 0
  L M; L V; quick "L1 the r 20 circle over the first" sky k6 skmv 1 0 0 0 free
  L M; L V; quick "L1 ... up to 10 mm" sky k6 skmv 1 0 0 10
  L M; L V; quick "L1 the r 8 circle over them" sky k6 skmv 2 0 0 0 free
  L M; L V; quick "L1 ... up to 25 mm" sky k6 skmv 2 0 0 25
  quick "  the sections" sky k6 sec 2 0 0 25
  L Y; sleep 1; cmd fit fit > /dev/null; lfshot L1-vase
  quick "  the vase (three sections, Smooth)" sky k6 state
  # L5: the loft stays editable: the middle section lifted from 10 to 15 mm after Y, then saved, N, opened: still there
  L M; L V; quick "L5 edit after Y: the top circle (r 8) up from 25 to 30 mm" sky k6 skmv 2 0 0 30; sleep 1; lfshot L5-edited
  quick "  the section at level 30" sky k6 sec 2 0 0 30
  quick "L5 save as lf-loft.ss" sky k6 save lf-loft.ss; STEP_FILES="$STEP_FILES lf-loft.ss"
  NEW; quick "L5 after N: nothing" sky k6 count 0 0
  quick "L5 open lf-loft.ss" sky k6 open lf-loft.ss; sleep 2; lfshot L5-opened
  quick "  1 body (the loft), 3 sections" sky k6 count 1 3
  quick "  the top section at 30" sky k6 sec 2 0 0 30
  L M; L V; quick "L5 still editable: the top section down to 28 mm" sky k6 skmv 2 0 0 28; sleep 1; lfshot L5-reedited
  quick "  the top section at 28, the loft follows" sky k6 sec 2 0 0 28
  quick "  1 body still (the loft rebuilt, not a copy)" sky k6 count 1 3
  # L2 shapes: circle -> square -> circle
  NEW; quick "L2 view" sky k6 zoomdist 88 0 0
  L O; quick "L2 circle r 10" sky k6 drag 0 0 10 0
  L 4; quick "L2 square 20 (a second section)" sky k6 drag 30 0 40 10
  L O; quick "L2 circle r 10 (a third section)" sky k6 drag -30 0 -20 0
  L M; L V; quick "L2 the square over the circle" sky k6 skmv 1 0 0 0 free
  L M; L V; quick "L2 ... up to 10 mm" sky k6 skmv 1 0 0 10
  L M; L V; quick "L2 the circle over them" sky k6 skmv 2 0 0 0 free
  L M; L V; quick "L2 ... up to 20 mm" sky k6 skmv 2 0 0 20
  L Y; sleep 1; cmd fit fit > /dev/null; lfshot L2-shapes
  quick "  circle -> square -> circle" sky k6 state
  # L3 rail: two circles r 10 at 0 and 30, Y, then a stroke from the bottom edge bulging 10 mm out to the top edge
  NEW; quick "L3 view" sky k6 zoomdist 88 0 0
  L O; quick "L3 circle r 10" sky k6 drag 0 0 10 0
  L O; quick "L3 circle r 10 (a second section)" sky k6 drag 30 0 40 0
  L M; L V; quick "L3 the second circle over the first" sky k6 skmv 1 0 0 0 free
  L M; L V; quick "L3 ... up to 30 mm" sky k6 skmv 1 0 0 30
  L Y; sleep 1; cmd fit fit > /dev/null; lfshot L3-before-rail
  quick "L3 a rail stroke beside them, bulging 10 mm" sky k6 rail 10; sleep 1; lfshot L3-rail
  quick "  the loft with the rail" sky k6 state
  # C lift the lid (video 46): a rectangle, C copies it in place, Y drag up = a straight loft; hold the left edge of the
  # top (blue hinge), a second finger drags the far edge 144 dp up: 46 deg snaps to 45
  NEW; quick "C view" sky k6 zoomdist 88 0 0
  L R; quick "C a rectangle 0,0 -> 20,12" sky k6 drag 0 0 20 12
  L C; quick "C copy it (out and back)" sky k6 path 10 6 24 16 10 6
  L Y; quick "C Y: drag up, a straight loft" sky k6 lift 120; sleep 1; cmd fit fit > /dev/null; lfshot C-loft
  WAIT=120; quick "C hold the hinge, the far edge up 144 dp" sky k6 tilt 144; WAIT=300; cmd fit fit > /dev/null; lfshot C-tilted
  quick "  tilt 45 deg (snapped), the loft rebuilt" sky k6 tiltis 45
  # D draw on a face (video 47): O, a circle r 4 on the tilted top; Y drag up: a neck from the face to the circle
  quick "D volume of the tilted loft" sky k6 vol
  L O; quick "D a circle r 4 on the tilted face" sky k6 facecirc 4; lfshot D-circle
  quick "  a circle on the face" sky k6 neckis circle same
  L Y; quick "D Y: drag up, the neck" sky k6 lift 80; sleep 1; cmd fit fit > /dev/null; lfshot D-neck
  quick "  a neck, the body grew" sky k6 neckis neck more
  quick "  Undo" undo; sleep 1; quick "  back to the circle" sky k6 neckis circle same
  # E Ex on a face (video 49): Ex up = a boss square to the face; Ex down (owner) = a hole
  L Ex; quick "E Ex: drag up, a boss" sky k6 lift 60; sleep 1; cmd fit fit > /dev/null; lfshot E-boss
  quick "  a boss, the body grew" sky k6 neckis boss more
  quick "  Undo" undo; sleep 1
  L Ex; quick "E Ex: drag down, a hole into the body" sky k6 lift -50; sleep 1; cmd fit fit > /dev/null; lfshot E-hole
  quick "  a hole, the body shrank" sky k6 neckis hole less
  # F select a face (video 50): a straight loft; the anchor held, a double tap on a side face; Ex drag: it moves out
  # along its normal (the body grows); the top selected the same way; M V drag: it slides in its plane (volume kept)
  NEW; quick "F view" sky k6 zoomdist 88 0 0
  L R; quick "F a rectangle 0,0 -> 20,12" sky k6 drag 0 0 20 12
  L C; quick "F copy it (out and back)" sky k6 path 10 6 24 16 10 6
  L Y; quick "F Y: drag up, a straight loft" sky k6 lift 100; sleep 1; cmd fit fit > /dev/null
  quick "F volume" sky k6 vol
  quick "F anchor + double tap on the right side face" sky k6 fsel side; lfshot F-side
  L Ex; quick "F Ex: drag up, the face moves out" sky k6 lift 60; sleep 1; cmd fit fit > /dev/null; lfshot F-pushed
  quick "  the body grew" sky k6 volis more
  quick "F volume after the push" sky k6 vol; cmd fit fit > /dev/null
  quick "F anchor + double tap on the top" sky k6 fsel top
  L M; L V; quick "F M V: the top slides left in its plane" sky k6 facedrag -64 9; sleep 1; cmd fit fit > /dev/null; lfshot F-moved
  quick "  the volume is kept (a shear)" sky k6 volis same
  # L4 loft from a face: a 20 x 20 box, a circle r 6 lifted 40 mm over it, Y, a tap on the box's top face (the
  # loft leaves the face along its normal), then a drag up on the face: Tangent x1.0 -> x1.6
  NEW; quick "L4 view" sky k6 zoomdist 88 0 0
  L R; quick "L4 a square 0,0 -> 20,20" sky k6 drag 0 0 20 20
  L Ex; quick "L4 extruded" sky k6 lift 120
  L O; quick "L4 circle r 6 beside it" sky k6 drag 50 10 56 10
  L M; L V; quick "L4 the circle over the box" sky k6 skmv 0 10 10 0 free
  L M; L V; quick "L4 ... up to 40 mm" sky k6 skmv 0 10 10 40
  L Y; sleep 1; lfshot L4-armed
  quick "L4 a tap on the box's top face" sky k6 facetap 3 3 top; sleep 1; cmd fit fit > /dev/null; lfshot L4-face
  quick "  loft from the face (tangent x1.0)" sky k6 faceloft 2 1.0
  quick "L4 a drag up on the face: the tangent" sky k6 facetap 3 3 top 60; sleep 1; lfshot L4-tangent
  quick "  tangent x1.6" sky k6 faceloft 2 1.6
  quick "Sky mode off" sky off
  [ -n "$(adb shell pidof $PKG | tr -d '\r')" ] && log "app still running after lf: OK" || log "PROBLEM: the app is not running"
  quick "Sky mode on again (the bug checks)" sky on
  # owner 2026-12-01 bug 2: N and the menu's Clear all in Sky: every body and the sketch go, one step Undo brings back
  NEW; quick "Bug 2: view" sky k6 zoomdist 88 0 0
  L R; quick "Bug 2: a rectangle" sky k6 drag 0 0 10 8
  L Ex; quick "Bug 2: extruded" sky k6 lift 120
  L O; quick "Bug 2: a circle beside it (a second section)" sky k6 drag 30 0 36 0
  quick "  1 body (the rectangle became it), 1 section (the circle)" sky k6 count 1 1
  NEW; quick "Bug 2: after N: nothing" sky k6 count 0 0
  quick "  Undo" undo; quick "Bug 2: Undo brings the body and the section back" sky k6 count 1 1
  quick "Bug 2: the menu's Clear all in Sky" clear-all; quick "  nothing" sky k6 count 0 0
  quick "  Undo" undo; quick "Bug 2: Undo brings them back again" sky k6 count 1 1
  # owner 2026-12-01 bug 1 (rec1, rec3): the view zoomed far out, R and Ex make a 30 x 48 m rectangle 150 m tall
  NEW; quick "Bug 1: the view zoomed far out (camera distance 200 m, as rec1)" cam-dist 200000
  L R; quick "Bug 1: a giant rectangle 30 x 48 m" sky k6 drag 0 0 30000 48000
  L Ex; quick "Bug 1: extruded (a giant body)" sky k6 lift 200; lfshot bug1-giant
  quick "Bug 1: depth range fits the scene (far/near <= 1e5, all bodies inside it)" render-check
  L B; quick "  a small column too (video 01's B)" render-check
  quick "Bug 1: F fits all, the giant one too" sky key F; lfshot bug1-fit
  quick "  depth after F" render-check
  quick "Bug 1: the eye inside the giant body" cam-inside; lfshot bug1-inside
  quick "  drawn from inside (back faces), depth still fits" render-check
  # ---- end lf ----
elif [ "$PLAN" = scene ]; then  # docs/SCENE-TOOLS.md: Mountain, Field line, Smooth, Groove, Glow, Studio view, Lens
  STEP_FILES=""
  sshot() { sleep 1; adb exec-out screencap -p > "$OUT/shots/scene-$1.png"; }
  quick "Clear all" clear-all
  quick "Ground 200x120x10" box 200 120 10
  cmd cam cam 100 -60 170 100 262 15 75 > /dev/null; sshot 01-ground
  quick "Mountain" scene Mountain last
  quick "  foot of the ridge" stroke 1200 25 285 10 100 292 10 175 285 10
  sshot 02-foot
  quick "  skyline" stroke 1500 25 285 10 60 288 45 90 290 30 130 290 60 175 285 10
  sshot 03-ridge
  quick "  second ridge: foot" stroke 800 40 235 10 90 240 10
  quick "  second ridge: pulled up" stroke 800 65 238 10 65 238 35
  sshot 04-ridges
  quick "  Apply" scene-end apply
  quick "Field line" scene FieldLine last
  quick "  thickness, threads, arrow" scene-set thickness=1 threads=4 spread=8 arrow=1
  quick "  draw one" stroke 1500 60 215 10 60 215 45 85 215 75 130 215 85
  quick "  and another" stroke 1500 130 215 10 135 215 40 160 215 60
  sshot 05-lines
  quick "  Done" scene-end done
  quick "Studio view" studio 1; sshot 06-studio
  quick "Undo (one line)" undo
  quick "Clear all" clear-all
  quick "Box 60x60x40" box 60 60 40
  cmd cam cam -10 80 90 30 230 20 45 > /dev/null; sshot 07-box
  quick "Smooth" scene Smooth last
  quick "  drag on the body" stroke 1200 10 200 20 50 200 20
  sshot 08-smooth
  quick "  Apply" scene-end apply
  quick "Groove" scene Groove last
  quick "  around the body" scene-set around=1 width=1
  quick "  drawn across" stroke 900 30 205 8 30 205 32
  sshot 09-ring
  quick "  along the finger" scene-set around=0
  quick "  drawn" stroke 1200 12 200 20 25 200 28
  sshot 10-groove
  quick "  Done" scene-end done
  quick "Opening" scene Opening last
  quick "  its outline drawn" stroke 1600 36 203 12 48 203 12 48 203 24 36 203 24 36 203 12
  sshot 10b-opening
  quick "  Done" scene-end done
  quick "Glow" paint 6 last; sshot 11-glow
  quick "Lens very wide" lens 105; sshot 12-lens
  quick "Studio view off" studio 0
elif [ "$PLAN" = craft ]; then  # the spacecraft of tools/spacecraft, built from its recorded steps on camera (docs/SCENE-TOOLS.md)
  STEP_FILES="spacecraft.ss"
  sshot() { sleep 1; adb exec-out screencap -p > "$OUT/shots/craft-$1.png"; }
  quick "Clear all" clear-all
  adb shell "run-as $PKG sh -c 'cat > files/recipe.txt'" < tools/spacecraft/recipe.txt
  WAIT=5400; quick "Build the spacecraft" play recipe.txt; WAIT=300
  sshot 01-picture-view
  quick "Studio view off" studio 0; sshot 02-no-studio
  quick "Save" save spacecraft.ss
  quick "Studio view" studio 1
  for v in front side iso; do cmd view view $v > /dev/null; cmd fit fit > /dev/null; sshot 03-$v; done
  { echo '```'; grep -o "SSPLAY.*" "$OUT/logcat.txt"; echo '```'; } > "$OUT/play.md"
elif [ "$PLAN" = clay ]; then  # docs/CLAY.md: Lattice on a part, Clay (points, edges, faces), cage in the .ss file
  STEP_FILES="clay.ss"
  views() {  # name x0 y0 z0 (looked at) then four eyes round it
    local n=$1 x=$2 y=$3 z=$4 r=$5 eye=0 e  # cmd uses i
    for e in "1 -1 0.7" "-1 -1 0.4" "0.2 1 0.8" "0.6 -0.7 -0.6"; do
      set -- $e; eye=$((eye + 1))
      cmd cam cam $(awk -v x=$x -v y=$y -v z=$z -v r=$r -v a=$1 -v b=$2 -v c=$3 'BEGIN{r*=3.8; print x+a*r, y+b*r, z+c*r, x, y, z, 40}') > /dev/null
      sleep 1; adb exec-out screencap -p > "$OUT/shots/clay-$n-$eye.png"
    done
  }
  quick "Native clay tests" native clay
  quick "Clear all" clear-all
  quick "Box 100x40x30" box 100 40 30
  quick "Lattice on the box" part start last
  quick "  only the part x 30-70 on top" part box 30 205 15 70 235 31 3 5
  views part-lattice 50 220 15 95
  quick "  its middle top point up 12" part pick 22
  quick "  moved" part move 0 0 12
  views part-bulge 50 220 15 95
  quick "  Apply" part apply
  quick "  only its top rose; the rest is where it was" bounds last 0 200 0 100 240 32.637
  views part-done 50 220 15 95
  quick "Undo" undo
  quick "  the box again" volume last 120000
  quick "Redo" redo
  quick "Clear all" clear-all
  quick "Box 60x40x30" box 60 40 30
  quick "Clay on the box, 3 parts a side" clay start last box 3 3 3
  views clay-cage 30 220 15 60
  quick "  Smooth 3" clay smooth 3
  quick "  top points: the middle four" clay in 15 210 30 45 230 30
  quick "  up 15" clay move 0 0 15
  views clay-points 30 220 18 62
  quick "  edges" clay edges
  quick "  the ones along the front, wider" clay in 0 200 0 60 200 30
  quick "  scaled" clay scale 1.2 1 1
  views clay-edges 30 220 18 62
  quick "  Undo step" clay undo
  quick "  faces: the end" clay faces
  quick "  picked" clay in 60 200 0 60 240 30
  quick "  Inset 3 (the rim)" clay inset 3
  quick "  Extrude -15 (a hollow)" clay extrude -15
  views clay-hollow 40 220 18 62
  quick "  Extrude out: the other end" clay in 0 200 0 0 240 30
  quick "  out 12" clay extrude 12
  quick "  narrower" clay scale 1 0.6 0.6
  views clay-extrude 30 220 18 66
  quick "  soft selection" clay points
  quick "  one top point" clay in 19 212 40 21 214 50
  quick "  soft 25" clay soft 25
  views clay-soft 30 220 18 66
  quick "  Apply" clay apply
  views clay-done 30 220 18 66
  quick "  volume" status
  quick "Save" save clay.ss
  quick "Clear all" clear-all
  quick "Open it again" open clay.ss
  quick "  Clay goes on where it was" clay start last kept
  views clay-reopened 30 220 18 66
  quick "  Cancel" clay cancel
  quick "Clear all" clear-all
  quick "Box 30x30x10" box 30 30 10
  quick "Clay, 3 x 3 x 1" clay start last box 3 3 1
  quick "  faces" clay faces
  quick "  the middle one on top and below" clay in 10 210 0 20 220 10
  quick "  Bridge: a hole through" clay bridge
  quick "  Smooth 3" clay smooth 3
  views clay-bridge 15 215 5 32
  quick "  Apply" clay apply
  quick "Clear all" clear-all
  quick "Box 60x40x30" box 60 40 30
  quick "Clay, one part a side" clay start last box 1 1 1
  quick "  edges" clay edges
  quick "  the long one on top" clay in 0 200 30 60 200 30
  quick "  Connect, live: 2 rings" clay live connect 2 0
  quick "  Smooth 3" clay smooth 3
  views clay-connect 30 220 15 60
  quick "  pinched 57 (the edges hold the shape)" clay live 2 57 0
  views clay-pinch 30 220 15 60
  quick "  and slid 40" clay live 2 57 40
  quick "  Back" clay live back
  quick "  Connect 2 57" clay connect 2 57
  quick "  the long side's short edge" clay in 0 200 0 0 200 30
  quick "  Connect 2 57" clay connect 2 57
  quick "  the end's edge" clay in 0 200 30 0 240 30
  quick "  Connect 2 57" clay connect 2 57
  views clay-support 30 220 15 60
  quick "  faces: the top" clay faces
  quick "  picked" clay in 5 205 30 55 235 30
  quick "  Bevel, live: up 8, 4 smaller" clay live bevel 8 -4
  views clay-bevel 30 220 18 62
  quick "  up 14, 8 smaller" clay live 14 -8
  quick "  OK" clay live ok
  quick "  Hide cage" clay bare on
  views clay-bevel-bare 30 220 18 62
  quick "  Show it" clay bare off
  quick "  Undo step" clay undo
  quick "  Bevel -6 -3 (inwards)" clay bevel -6 -3
  views clay-bevel-in 30 220 18 62
  quick "  Apply" clay apply
  quick "Undo" undo
  quick "  the box again" volume last 72000
  quick "Redo" redo
  quick "Clear all" clear-all
  quick "Box 40x40x40" box 40 40 40
  quick "Clay: a finer ball" clay start last ball 8
  quick "  its middle line by its points" clay edges 216 217 218 219 219 221 221 223 223 225 225 227 227 229 229 231 231 233 216 220 220 222 222 224 224 226 226 228 228 230 230 232 217 330 330 332 332 334 334 336 336 338 338 340 340 342 233 343 232 331 331 333 333 335 335 337 337 339 339 341 341 343 218 342
  quick "  the same with everything picked before" clay points; quick "   " clay all; quick "   " clay edges 216 217 218 219 219 221 221 223 223 225 225 227 227 229 229 231 231 233 216 220 220 222 222 224 224 226 226 228 228 230 230 232 217 330 330 332 332 334 334 336 336 338 338 340 340 342 233 343 232 331 331 333 333 335 335 337 337 339 339 341 341 343 218 342
  quick "  Cancel" clay cancel
  quick "Clay: a ball round it" clay start last ball 4
  views ball-start 20 220 20 55
  quick "  longer" clay all
  quick "  2.2 times along x" clay scale 2.2 1 0.6
  quick "  Apply" clay apply
  quick "Lattice on a part of the ball" part start last
  quick "  the front third" part box 40 195 0 66 245 40 3 6
  quick "  its end points out" part pick 2 5 8 11 14 17 20 23 26
  quick "  pulled" part move 14 0 0
  views ball-part 30 220 20 70
  quick "  Apply" part apply
  quick "  still has its cage" clay start last kept
  quick "  Cancel" clay cancel
elif [ "$PLAN" = clay-ship ] || [ "$PLAN" = clay-film ]; then  # the spacecraft shaped from balls and cylinders on the drawing's own views (tools/clay, docs/CLAY.md)
  STEP_FILES="clay-ship.ss"; R=recipe.txt
  if [ "$PLAN" = clay-film ]; then  # the same build as a film: tools/clay/film.py; smaller panels leave the work in sight
    R=film.txt; adb shell wm density 330; sleep 5
  fi
  cshot() { sleep 2; adb exec-out screencap -p > "$OUT/shots/ship-$1.png"; }
  for f in $R set/plan.png set/front.png set/side.png set/pages.pdf; do adb shell "run-as $PKG sh -c 'cat > files/$(basename $f)'" < tools/clay/$f; done
  # pictures while it is being shaped, one every 40 s
  ( n=0; while sleep 40; do n=$((n+1)); adb exec-out screencap -p > "$OUT/shots/build-$(printf %03d $n).png" 2>/dev/null; done ) & SNAP=$!
  WAIT=9000; quick "Shape the spacecraft" play $R; WAIT=300
  kill $SNAP
  cshot 00-end
  quick "Save" save clay-ship.ss
  quick "Hide the drawings" views hide 0; quick "  2" views hide 1; quick "  3" views hide 2
  quick "The picture's own place" cam -70.429 -340.249 -58.375 150 26 5 105; cshot 01-picture
  quick "Into the intake" cam 60 -150 80 190 -48 26 55; cshot 02-intake
  quick "Both intakes from the front" cam -420 -290 110 150 0 12 60; cshot 03-front-low
  quick "From below" cam 60 -380 -940 150 0 0 45; cshot 04-below
  far() {  # the whole ship between the sides of an upright screen, straight at one side of it
    case $1 in top) cmd cam cam 150 -0.5 980 150 0 10 45;; front) cmd cam cam 150 -960 12 150 0 12 45;; back) cmd cam cam 150 960 12 150 0 12 45;; side) cmd cam cam -640 0 12 150 0 12 45;; tail) cmd cam cam 900 0 12 150 0 12 45;; iso) cmd cam cam -390 -640 420 150 0 10 45;; esac > /dev/null
  }
  for v in top front side tail back iso; do far $v; cshot 05-$v; done
  quick "The drawings again" views show 0; quick "  2" views show 1; quick "  3" views show 2
  for v in top front side; do far $v; cshot 06-on-drawing-$v; done
  quick "Clear all" clear-all
  quick "Open it again" open clay-ship.ss
  quick "  the drawings too" views count 3
  far iso; cshot 07-reopened
  { echo '```'; grep "SSPLAY" "$OUT/logcat.txt"; echo '```'; } > "$OUT/play.md"  # with the phone's clock: when each step is in the video
  cp "$OUT/rec-start.txt" "$OUT/rec-start.md"
elif [ "$PLAN" = clay-close ]; then  # the film's result pictures: the ship file of a clay-film run, close to every opening (tools/clay/close.py)
  STEP_FILES=""; adb shell wm density 330; sleep 5
  curl -sfL "https://raw.githubusercontent.com/$GITHUB_REPOSITORY/$(cat tools/clay/close-from.txt)/clay-ship.ss" -o /tmp/clay-ship.ss; ls -l /tmp/clay-ship.ss
  adb shell "run-as $PKG sh -c 'cat > files/clay-ship.ss'" < /tmp/clay-ship.ss
  quick "Open the ship" open clay-ship.ss; sleep 3
  quick "Hide the drawings" views hide 0; quick "  2" views hide 1; quick "  3" views hide 2
  while read -r n c <&9; do quick "Close to step $n" cam $c; sleep 2; adb exec-out screencap -p > "$OUT/shots/close-$n.png"; done 9< tools/clay/close.txt
elif [ "$PLAN" = clay-touch ]; then  # one station of the hull shaped by a finger alone (tools/clay/touch.py)
  STEP_FILES="clay-touch.ss"; adb shell wm density 330; sleep 5
  for f in touch.txt set/plan.png set/front.png set/side.png set/pages.pdf; do adb shell "run-as $PKG sh -c 'cat > files/$(basename $f)'" < tools/clay/$f; done
  ( n=0; while sleep 6; do n=$((n+1)); adb exec-out screencap -p > "$OUT/shots/touch-$(printf %03d $n).png" 2>/dev/null; done ) & SNAP=$!
  WAIT=900; quick "Shape a station by touch" play touch.txt; WAIT=300
  kill $SNAP
  quick "Save" save clay-touch.ss
  { echo '```'; grep "SSPLAY" "$OUT/logcat.txt"; echo '```'; } > "$OUT/play.md"
  cp "$OUT/rec-start.txt" "$OUT/rec-start.md"
elif [ "$PLAN" = clay-map ]; then  # a step of the new film, in the map book's order (tools/clay/map_film.py)
  STEP_FILES="clay-map.ss"; adb shell wm density 330; sleep 5
  for f in map-film.txt set/plan.png set/front.png set/side.png set/pages.pdf; do adb shell "run-as $PKG sh -c 'cat > files/$(basename $f)'" < tools/clay/$f; done
  ( n=0; while sleep 6; do n=$((n+1)); adb exec-out screencap -p > "$OUT/shots/map-$(printf %03d $n).png" 2>/dev/null; done ) & SNAP=$!
  WAIT=1500; quick "Film a step" play map-film.txt; WAIT=300
  kill $SNAP
  quick "Save" save clay-map.ss
  { echo '```'; grep "SSPLAY" "$OUT/logcat.txt"; echo '```'; } > "$OUT/play.md"
  cp "$OUT/rec-start.txt" "$OUT/rec-start.md"
elif [[ "$PLAN" == clay-hand-* ]]; then  # a part of the film by hand (tools/clay/map_touch.py): every point picked and pulled by touch
  STEP_FILES="clay-hand.ss"; adb shell wm density 330; sleep 5; J=tools/clay/hand/${PLAN#clay-hand-}.txt
  adb shell "run-as $PKG sh -c 'cat > files/hand.txt'" < "$J"
  for f in set/plan.png set/front.png set/side.png set/pages.pdf; do adb shell "run-as $PKG sh -c 'cat > files/$(basename $f)'" < tools/clay/$f; done
  # the emulator's disk is small: a finished piece of the recording goes to the runner at once
  ( while sleep 20; do for f in $(adb shell ls /sdcard/ < /dev/null | tr -d '\r' | grep '^ss-rec-.*\.mp4$' | sort -V | head -n -2); do adb pull /sdcard/$f "$OUT/$f" > /dev/null 2>&1 < /dev/null && adb shell rm /sdcard/$f < /dev/null; done; done ) & PULL=$!
  ( n=0; while sleep 45; do n=$((n+1)); adb exec-out screencap -p > "$OUT/shots/hand-$(printf %03d $n).png" 2>/dev/null < /dev/null; done ) & SNAP=$!
  WAIT=17000; quick "Film by hand" play hand.txt; WAIT=300
  kill $SNAP $PULL
  quick "Finish the shape" clay apply; quick "Save" save clay-hand.ss
  { echo '```'; grep -E "SSPLAY|SSHAND|SSTAP" "$OUT/logcat.txt"; echo '```'; } > "$OUT/play.md"
  grep -E "AndroidRuntime|Fatal signal|F/DEBUG|OutOfMemory" "$OUT/logcat.txt" | head -80 > "$OUT/crash.md" || true
  cp "$OUT/rec-start.txt" "$OUT/rec-start.md"
elif [ "$PLAN" = clay-views ]; then  # docs/CLAY.md: drawings on Plan, Front and Side; scale, origin, undo, save and reopen
  STEP_FILES="views.ss"
  python3 - "$OUT" <<'PY'
import sys, zlib, struct
# three line drawings of a 100 x 40 x 30 mm box, 10 pixels a mm, 20 mm of paper all round, with a cross on the origin (its near left corner)
def png(name, w, h):
    W, H = (w + 40) * 10, (h + 40) * 10
    px = [bytearray(b"\xff" * W) for _ in range(H)]
    def line(x0, y0, x1, y1):
        for y in range(min(y0, y1) - 2, max(y0, y1) + 3):
            px[y][min(x0, x1) - 2:max(x0, x1) + 3] = b"\x00" * (abs(x1 - x0) + 5)
    a, b, c, d = 200, H - 200, 200 + w * 10, H - 200 - h * 10
    line(a, b, c, b); line(a, d, c, d); line(a, b, a, d); line(c, b, c, d)
    line(a - 60, b, a + 60, b); line(a, b - 60, a, b + 60)
    raw = b"".join(b"\0" + bytes(r) for r in px)
    k = lambda t, z: struct.pack(">I", len(z)) + t + z + struct.pack(">I", zlib.crc32(t + z))
    open(f"{sys.argv[1]}/{name}.png", "wb").write(b"\x89PNG\r\n\x1a\n" + k(b"IHDR", struct.pack(">IIBBBBB", W, H, 8, 0, 0, 0, 0)) + k(b"IDAT", zlib.compress(raw)) + k(b"IEND", b""))
png("v-plan", 100, 40); png("v-front", 100, 30); png("v-side", 40, 30)
PY
  for v in plan front side; do adb shell "run-as $PKG sh -c 'cat > files/v-$v.png'" < "$OUT/v-$v.png"; done
  quick "Clear all" clear-all
  quick "Box 100x40x30, its corner at 0,200,0" box 100 40 30
  quick "Plan drawing on Top" views add plan v-plan.png
  quick "  a known length: the long side is 100" views real 0 -35.7143 -14.2857 35.7143 -14.2857 100
  quick "  its place" views set 0 140 50 220
  quick "Front drawing" views add front v-front.png
  quick "  size and place" views set 1 140 50 15
  quick "Side drawing" views add side v-side.png
  quick "  size and place" views set 2 80 220 15
  quick "  three views" views count 3
  for v in top front side iso; do cmd view view $v > /dev/null; cmd fit fit > /dev/null; sleep 2; shot "views-$v"; done
  quick "Undo: the side drawing back where it came" undo
  quick "  still three" views count 3
  quick "Undo: no side drawing" undo
  quick "  two" views count 2
  quick "Redo" redo
  quick "Redo" redo
  quick "  three" views count 3
  quick "Save" save views.ss
  quick "Clear all" clear-all
  quick "Open it again" open views.ss
  quick "  three views again" views count 3
  cmd view view front > /dev/null; cmd fit fit > /dev/null; sleep 2; shot "views-reopened-front"
  quick "Views panel" views open
  shot "views-panel"
  quick "  closed" views close
  quick "Clay on the box over the views" clay start last box 3 2 2
  quick "  smooth" clay smooth 3
  cmd view view top > /dev/null; cmd fit fit > /dev/null; sleep 2; shot "views-clay-top"
  quick "  every point near the plan's lines pulled onto them" clay all
  quick "  Snap to Plan, within 8" clay snap 0 8
  cmd view view top > /dev/null; cmd fit fit > /dev/null; sleep 2; shot "views-snap-top"
  quick "  Snap to Front, within 8" clay snap 1 8
  cmd view view front > /dev/null; cmd fit fit > /dev/null; sleep 2; shot "views-snap-front"
  quick "  Relax" clay relax
  quick "  Undo step" clay undo
  quick "  Apply" clay apply
  cmd view view iso > /dev/null; cmd fit fit > /dev/null; sleep 2; shot "views-snap-iso"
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
STEP_OK=1; for f in $STEP_FILES; do case $f in *.step) min=1000;; *) min=10;; esac; [ "$(stat -c %s "$OUT/$f" 2>/dev/null || echo 0)" -gt $min ] || STEP_OK=0; done  # other files (ai traces) only must not be empty
VIDEO=$(ls "$OUT"/ss-rec-*.mp4 2>/dev/null | wc -l); echo "Video pieces: $VIDEO" | tee -a "$OUT/summary.md"
[ -z "$CRASH" ] && [ -n "$ALIVE" ] && [ $STEP_OK = 1 ] && ! grep -q "| fail |" "$OUT/steps.md"
