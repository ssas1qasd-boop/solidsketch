#!/usr/bin/env bash
# stage4_resume.sh and later.sh with fake Kaggle / sleep / date: stage 4's second session is pushed on its checkpoint only when no
# kernel of ours runs or waits; check = gates only; later.sh waits in chunks until a set UTC time and allows only listed plans.
# Run: bash tools/train/tests/test_stage4_resume.sh
set -uo pipefail
cd "$(dirname "$0")/../../.."
T=$(mktemp -d); trap 'rm -rf "${T:?}"' EXIT
mkdir -p "$T/bin"; cat > "$T/bin/kaggle" <<'K'
#!/usr/bin/env bash
echo "kaggle $*" >> "$FAKE/calls"
case "$1 $2" in
  "kernels list") printf 'ref,title,author,lastRunTime,totalVotes\nu/solidsketch-lora-s4,s4,u,2026,0\nu/other,o,u,2026,0\n';;
  "kernels status") echo "$3 has status \"$(cat "$FAKE/st-${3#*/}")\"";;
  "kernels output") d=$5; mkdir -p "$d/resume"; echo '{"seen": 1792, "of": 3180, "step": 220, "sessions": 1, "done": false, "train_n": 0, "init_ds": "solidsketch-lora-z-final"}' > "$d/progress.json"
                    [ -f "$FAKE/noresume" ] || { : > "$d/resume/adapter_model.safetensors"; : > "$d/resume/opt.pt"; echo '{}' > "$d/resume/state.json"; };;
  "datasets status") [ -f "$FAKE/ds" ] && echo ready || { echo "404"; exit 1; };;
  "datasets create") touch "$FAKE/ds";;
  "kernels push") cp "$4/train.py" "$FAKE/pushed.py"; cp "$4/kernel-metadata.json" "$FAKE/meta.json";;
esac
K
chmod +x "$T/bin/kaggle"; printf '#!/bin/sh\necho "sleep $*" >> "$FAKE/calls"\n' > "$T/bin/sleep"; chmod +x "$T/bin/sleep"
export FAKE=$T PATH="$T/bin:$PATH"; ok=0; n=0
check() { n=$((n+1)); if eval "$2"; then ok=$((ok+1)); else echo "FAIL: $1"; fi; }
echo 'KernelWorkerStatus.COMPLETE' > "$T/st-solidsketch-lora-s4"; echo 'KernelWorkerStatus.RUNNING' > "$T/st-other"
bash tools/train/stage4_resume.sh u > "$T/o1" 2>&1; rc=$?
check "another kernel runs: refused, nothing made" '[ $rc != 0 ] && grep -q "waits: u/other" "$T/o1" && [ ! -f "$T/pushed.py" ] && ! grep -q "datasets create" "$T/calls"'
echo 'KernelWorkerStatus.QUEUED' > "$T/st-other"
bash tools/train/stage4_resume.sh u > "$T/o1b" 2>&1; rc=$?
check "another kernel queued: refused" '[ $rc != 0 ] && grep -q "waits: u/other" "$T/o1b" && [ ! -f "$T/pushed.py" ]'
echo 'KernelWorkerStatus.COMPLETE' > "$T/st-other"
bash tools/train/stage4_resume.sh u check > "$T/o2" 2>&1; rc=$?
check "check: gates pass, nothing made or pushed" '[ $rc = 0 ] && grep -q "resume ready" "$T/o2" && grep -q "1792 of 3180" "$T/o2" && [ ! -f "$T/pushed.py" ] && ! grep -q "datasets create" "$T/calls"'
touch "$T/noresume"; bash tools/train/stage4_resume.sh u check > "$T/o3" 2>&1; rc=$?; rm -f "$T/noresume"
check "check: no resume point is a problem" '[ $rc != 0 ] && grep -q "PROBLEM" "$T/o3"'
bash tools/train/stage4_resume.sh u > "$T/o4" 2>&1; rc=$?
check "full: pushed on the checkpoint" '[ $rc = 0 ] && grep -q "^RESUME_DS = \"solidsketch-lora-s4-ckpt\"$" "$T/pushed.py" && grep -q "\"u/solidsketch-lora-s4-ckpt\"" "$T/meta.json" && grep -q "\"u/solidsketch-ai-train-s4\"" "$T/meta.json"'
check "full: same settings as session 1" 'grep -q "^EVALSETS_DS = \"solidsketch-evalsets\"$" "$T/pushed.py" && grep -q "\"TIME_H\": 6.3," "$T/pushed.py" && grep -q "^MAXLEN = 3584;" "$T/pushed.py" && grep -q "^INIT_DS = \"solidsketch-lora-z-final\"$" "$T/pushed.py" && grep -q "^MODE = \"full\"$" "$T/pushed.py"'
# later.sh: parse, allow-list, waiting in chunks
p=$(bash tools/train/later.sh parse later-202612120030-train-stage4-resume); check "parse" '[ "$p" = "202612120030 train-stage4-resume" ]'
bash tools/train/later.sh parse later-202612120030-train-run > /dev/null 2>&1; rc=$?; check "only listed plans" '[ $rc != 0 ]'
bash tools/train/later.sh parse later-2026121200-train-stage4-resume > /dev/null 2>&1; rc=$?; check "bad time refused" '[ $rc != 0 ]'
: > "$T/calls"; NOW_EPOCH=$(date -u -d '2026-12-11 10:00' +%s) bash tools/train/later.sh wait 202612120030 340 > "$T/w1" 2>&1; rc=$?
check "far: sleeps one chunk, not yet" '[ $rc = 0 ] && grep -q "sleep 20400" "$T/calls" && grep -q "not yet" "$T/w1"'
: > "$T/calls"; NOW_EPOCH=$(date -u -d '2026-12-12 00:00' +%s) bash tools/train/later.sh wait 202612120030 340 > "$T/w2" 2>&1; rc=$?
check "near: sleeps to the time" '[ $rc = 0 ] && grep -q "sleep 1800" "$T/calls" && grep -q "reached" "$T/w2"'
: > "$T/calls"; NOW_EPOCH=$(date -u -d '2026-12-11 10:00' +%s) bash tools/train/later.sh wait 202612120030 340 last > "$T/w3" 2>&1; rc=$?
check "last chunk short of the time: fails" '[ $rc != 0 ]'
: > "$T/calls"; NOW_EPOCH=$(date -u -d '2026-12-12 01:00' +%s) bash tools/train/later.sh wait 202612120030 340 last > "$T/w4" 2>&1; rc=$?
check "past the time: no sleep" '[ $rc = 0 ] && ! grep -q sleep "$T/calls"'
rm -f push.txt; rm -rf build/kaggle/out-solidsketch-lora-s4 build/kaggle/ckpt-solidsketch-lora-s4 build/kaggle/kernel-solidsketch-lora-s4
echo "stage4_resume: $ok/$n"; [ $ok = $n ]
