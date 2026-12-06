#!/usr/bin/env bash
# Review 2026-12-06 eval item f (plan=train-pull-scores): when kernel solidsketch-score-sets has ended, its answers/ and the
# frozen sets (dataset solidsketch-evalsets) give the per-kind tables (tools/train/evalsets/tables.py) in scores.md /
# scores.json (artifact train-out). Usage: bash tools/train/score_pull.sh <user>
set -euo pipefail
cd "$(dirname "$0")/../.."
U=$1; KN=solidsketch-score-sets
st=$(kaggle kernels status "$U/$KN" 2>&1 || true); echo "$st"
echo "$st" | grep -q 'has status "KernelWorkerStatus.COMPLETE' || { echo "waits: $KN has not ended"; exit 0; }
O=build/kaggle/out-$KN; rm -rf "${O:?}"; mkdir -p "$O"; kaggle kernels output "$U/$KN" -p "$O" 2>&1 | tail -2
A=$(dirname "$(find "$O" -path '*answers/*.json' | head -1)"); [ -d "$A" ] || { echo "PROBLEM: no answers in the output"; exit 1; }
S=build/evalsets-sets; rm -rf "${S:?}"; mkdir -p "$S"
for f in dev.jsonl test.jsonl manifest.json; do
  kaggle datasets download "$U/solidsketch-evalsets" -f $f -p "$S" -q > /dev/null 2>&1 || true
  [ -f "$S/$f.zip" ] && (cd "$S" && unzip -q -o $f.zip && rm $f.zip); done
python3 tools/train/evalsets/tables.py "$S" "$A" base stage1 stage2 stage3 stage4 --json scores.json | tee scores.md
