#!/usr/bin/env bash
# Owner 2026-12-06 04:43: the result of the Kaggle TPU export kernel (push_export_tpu.sh): nothing while it runs; when it
# ended, its output goes to build/export/model-<which> (the run's artifact litertlm-<which>[-npu]) and, when the kernel
# says ok (host RAM check, export.sh's own CPU / held-out checks passed), to the private dataset
# solidsketch-model-<which>[-npu] like export.sh does on the GitHub runner.
# Usage: bash tools/train/pull_export_tpu.sh <user> <trained|final|grpo|base> [npu]
set -euo pipefail
cd "$(dirname "$0")/../.."
U=$1; W=$2; T=${3:-}; [ "$T" = cpu ] && T=""
KN=solidsketch-export-tpu-$W${T:+-$T}; DS=solidsketch-model-$W${T:+-$T}; D=build/export/model-$W; O=build/export/tpu-out
st=$(kaggle kernels status "$U/$KN" 2>&1 || true); echo "$st"
echo "$st" | grep -qE 'KernelWorkerStatus\.(COMPLETE|ERROR|CANCEL)' || { echo "tpu export waits: $KN has not ended"; exit 0; }
rm -rf "${O:?}" "${D:?}"; mkdir -p "$O" "$D"; kaggle kernels output "$U/$KN" -p "$O" 2>&1 | tail -2
mkdir -p logs; find "$O" -maxdepth 2 -name "*.log" -exec cp {} logs/ \; 2>/dev/null || true
R=$(find "$O" -name export_tpu.json | head -1); [ -n "$R" ] || { echo "PROBLEM: $KN left no export_tpu.json (see logs/)"; exit 1; }
cat "$R"; [ -d "$(dirname "$R")/out" ] && cp "$(dirname "$R")"/out/* "$D"/ 2>/dev/null; cp "$R" "$D"/; ls -la "$D"
python3 -c 'import json,sys; sys.exit(0 if json.load(open(sys.argv[1]))["ok"] else 1)' "$R" || { echo "PROBLEM: the TPU export did not pass (export_tpu.json)"; exit 1; }
ls "$D" | grep -q '\.litertlm$' || { echo "PROBLEM: no .litertlm in $KN's output"; exit 1; }
printf '{"title":"%s","id":"%s/%s","licenses":[{"name":"other"}]}\n' "$DS" "$U" "$DS" > "$D/dataset-metadata.json"
if kaggle datasets status "$U/$DS" > /dev/null 2>&1; then kaggle datasets version -p "$D" -m "tpu export $W $(git rev-parse --short HEAD)" -q 2>&1 | tail -2
else kaggle datasets create -p "$D" -q 2>&1 | tail -2; fi
sleep 60; for i in $(seq 1 60); do s=$(kaggle datasets status "$U/$DS" 2>&1 || true); echo "$DS: $s"; [ "$s" = ready ] && break; sleep 30; done
