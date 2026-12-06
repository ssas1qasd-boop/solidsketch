#!/usr/bin/env bash
# Review 2026-12-06: stage 3 (GRPO) goes on across Kaggle sessions, like resume.sh does for train.py. When kernel
# solidsketch-lora-g has ended (COMPLETE) and its progress.json says not done, its newest Trainer checkpoint
# (grpo/checkpoint-<step>: LoRA + optimizer + scheduler + RNG + trainer_state) and versions.json become a new version of the
# private dataset solidsketch-lora-g-ckpt (flat), and stage3.sh pushes the kernel again on it (grpo.py RESUME_DS).
# Safe to run any time: it does nothing while the kernel runs or once stage 3 is done.
# Usage: bash tools/train/stage3_resume.sh <user> [full|smoke]
set -euo pipefail
cd "$(dirname "$0")/../.."
U=$1; MODE=${2:-full}; KN=solidsketch-lora-g; [ "$MODE" = smoke ] && KN=$KN-smoke; CK=$KN-ckpt
st=$(kaggle kernels status "$U/$KN" 2>&1 || true); echo "$st"
echo "$st" | grep -q 'has status "KernelWorkerStatus.COMPLETE' || { echo "not resumed: the session has not ended well (see the status)"; exit 0; }
O=build/kaggle/out-$KN; rm -rf "${O:?}"; mkdir -p "$O"; kaggle kernels output "$U/$KN" -p "$O" 2>&1 | tail -2
P=$(find "$O" -name progress.json | head -1); [ -n "$P" ] || { echo "PROBLEM: no progress.json in the output"; exit 1; }
python3 -c 'import json,sys; p=json.load(open(sys.argv[1])); print("progress:", p); sys.exit(1 if p["done"] else 0)' "$P" \
  || { echo "stage 3 done: nothing to resume"; exit 0; }
C=$(python3 tools/train/stage3_ckpt.py "$O") || { echo "PROBLEM: no complete checkpoint in the output"; exit 1; }
D=build/kaggle/ckpt-$KN; rm -rf "${D:?}"; mkdir -p "$D"; cp "$C"/* "$D"/
V=$(find "$O" -name versions.json | head -1); [ -n "$V" ] && cp "$V" "$D"/
printf '{"title":"%s","id":"%s/%s","licenses":[{"name":"other"}]}\n' "$CK" "$U" "$CK" > "$D/dataset-metadata.json"
if kaggle datasets status "$U/$CK" > /dev/null 2>&1; then kaggle datasets version -p "$D" -m "resume $(basename "$C")" -q 2>&1 | tail -2
else kaggle datasets create -p "$D" -q 2>&1 | tail -2; fi
sleep 60; for i in $(seq 1 40); do s=$(kaggle datasets status "$U/$CK" 2>&1 || true); echo "$CK: $s"; [ "$s" = ready ] && break; sleep 30; done
bash tools/train/stage3.sh "$U" "$MODE" "$CK"
