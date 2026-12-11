#!/usr/bin/env bash
# Owner 2026-12-11 09:47 UTC: stage 4's second session. Kernel solidsketch-lora-s4 stopped at its session time limit (step 220 of 398);
# it goes on from its checkpoint with the same settings as stage4.sh (frozen dev set, TIME_H 6.3, MAXLEN 3584) through resume.sh.
# One GPU kernel at a time: exits 1 and makes nothing while any kernel of ours runs or is queued (a second launch finds lora-s4
# running). check = the gates only, nothing made or pushed.   plan=train-stage4-resume / train-stage4-resume-check
# Usage: bash tools/train/stage4_resume.sh <user> [full|check]
set -euo pipefail
cd "$(dirname "$0")/../.."
U=$1; MODE=${2:-full}; DS=solidsketch-ai-train-s4; KN=solidsketch-lora-s4
L=$(kaggle kernels list --mine --page-size 50 --csv 2>&1) || { echo "PROBLEM: kernels list failed"; echo "$L" | head -3; exit 1; }
for k in $(echo "$L" | tail -n +2 | cut -d, -f1); do
  case "$k" in */*) ;; *) continue;; esac
  if kaggle kernels status "$k" 2>&1 | grep -qE 'KernelWorkerStatus\.(RUNNING|QUEUED)'; then
    echo "waits: $k runs or is queued (one GPU kernel at a time); nothing pushed"; exit 1; fi
done
echo "no kernel of ours runs or is queued"
if [ "$MODE" = check ]; then
  st=$(kaggle kernels status "$U/$KN" 2>&1 || true); echo "$st"
  echo "$st" | grep -q 'has status "KernelWorkerStatus.COMPLETE' || { echo "PROBLEM: $KN has not ended well"; exit 1; }
  O=build/kaggle/out-$KN; rm -rf "${O:?}"; mkdir -p "$O"; kaggle kernels output "$U/$KN" -p "$O" 2>&1 | tail -2
  P=$(find "$O" -name progress.json | head -1); [ -n "$P" ] || { echo "PROBLEM: no progress.json in the output"; exit 1; }
  python3 - "$P" <<'PY' || exit 1
import json, sys
p = json.load(open(sys.argv[1]))
print(f"progress: {p['seen']} of {p['of']} examples, step {p['step']}, session {p['sessions']}, done {p['done']}")
if p["done"]: print("PROBLEM: training is already done"); sys.exit(1)
PY
  R=$(find "$O" -path '*resume/state.json' | head -1); D=$(dirname "${R:-x/x}")
  [ -n "$R" ] && [ -f "$D/adapter_model.safetensors" ] && [ -f "$D/opt.pt" ] || { echo "PROBLEM: the output has no complete resume point"; exit 1; }
  echo "resume ready: $(ls "$D" | tr '\n' ' ')"; exit 0
fi
EVALSETS_DS=solidsketch-evalsets TIME_H_SET=6.3 MAXLEN_SET=3584 bash tools/train/resume.sh "$U" "$DS" "$KN" full
