#!/usr/bin/env bash
# Owner 2026-12-05: the full run goes on across Kaggle sessions. When <kernel>'s session has ended (COMPLETE) and its
# progress.json says training is not done, its resume/ folder (LoRA + optimizer + position) becomes a new version of the
# private dataset <kernel>-ckpt and the kernel is pushed again on it; the next session goes on from there (train.py
# RESUME_DS). Safe to run any time: it does nothing while the kernel runs or once training is done. plan=train-resume.
# Usage: bash tools/train/resume.sh <user> <dataset> <kernel> [full|smoke]
set -euo pipefail
cd "$(dirname "$0")/../.."
U=$1; DS=$2; KN=$3; MODE=${4:-full}; CK=$KN-ckpt
st=$(kaggle kernels status "$U/$KN" 2>&1 || true); echo "$st"
echo "$st" | grep -q 'has status "KernelWorkerStatus.COMPLETE' || { echo "not resumed: the session has not ended well (see the status)"; exit 0; }
O=build/kaggle/out-$KN; rm -rf "${O:?}"; mkdir -p "$O"; kaggle kernels output "$U/$KN" -p "$O" 2>&1 | tail -2
P=$(find "$O" -name progress.json | head -1); [ -n "$P" ] || { echo "PROBLEM: no progress.json in the output"; exit 1; }
if python3 - "$P" <<'PY'
import json, sys
p = json.load(open(sys.argv[1]))
print(f"progress: {p['seen']} of {p['of']} examples, step {p['step']}, session {p['sessions']}, done {p['done']}")
sys.exit(1 if p["done"] else 0)
PY
then :; else echo "training done: nothing to resume (plan=train-pull for the result)"; exit 0; fi
R=$(dirname "$(find "$O" -path '*resume/state.json' | head -1)"); [ -f "$R/adapter_model.safetensors" ] && [ -f "$R/opt.pt" ] \
  || { echo "PROBLEM: the output has no complete resume point"; exit 1; }
D=build/kaggle/ckpt-$KN; rm -rf "${D:?}"; mkdir -p "$D"; cp "$R"/* "$D"/
B=$(dirname "$(find "$O" -path '*best/adapter_model.safetensors' | head -1)")   # stage 6: the best scored checkpoint so far
[ -f "$B/eval_best.json" ] && for f in adapter_model.safetensors adapter_config.json eval_best.json; do cp "$B/$f" "$D/best_$f"; done
printf '{"title":"%s","id":"%s/%s","licenses":[{"name":"other"}]}\n' "$CK" "$U" "$CK" > "$D/dataset-metadata.json"
if kaggle datasets status "$U/$CK" > /dev/null 2>&1; then
  kaggle datasets version -p "$D" -m "resume $(python3 -c 'import json,sys;print(json.load(open(sys.argv[1]))["seen"])' "$P")" -q 2>&1 | tail -2
else kaggle datasets create -p "$D" -q 2>&1 | tail -2; fi
sleep 60   # a new version first reads "ready" for the old one
for i in $(seq 1 40); do s=$(kaggle datasets status "$U/$CK" 2>&1 || true); echo "checkpoint dataset: $s"; [ "$s" = ready ] && break; sleep 30; done
# the same rows and start adapter as the session before (its train_sig check stops a mismatch)
export TRAIN_N_SET=$(python3 -c 'import json,sys;print(json.load(open(sys.argv[1])).get("train_n") or 0)' "$P")
export INIT_DS=$(python3 -c 'import json,sys;print(json.load(open(sys.argv[1])).get("init_ds") or "")' "$P")
bash tools/train/push.sh "$U" "$DS" "$KN" "$MODE" "$CK"
