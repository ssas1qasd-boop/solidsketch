#!/usr/bin/env bash
# Stage 5 worker kernels (docs/ai/STAGE5.md 10-12): pushes tools/train/stage5/kernel_worker.py as one private Kaggle GPU
# kernel per adapter: solidsketch-s5w-<base>-<role> (role = worker | retry | judge | plan) or solidsketch-s5w-<base>-single
# (all worker rows in one set of weights). ONE GPU kernel at a time (standing rule): push the next only when
# `kaggle kernels list --mine` shows none running. Data = the private dataset solidsketch-ai-train-s5w; base = the Kaggle
# model (google/gemma-3 1B it or google/gemma-4 E2B it; the Gemma licence is accepted on the Kaggle account).
# Usage: bash tools/train/stage5_push_worker.sh <user> <gemma3-1b|gemma4-e2b> <worker|retry|judge|plan|single>
# DRY=1: build build/kaggle/kernel-<name>/ and check it, no push.
set -euo pipefail
cd "$(dirname "$0")/../.."
U=$1; B=$2; R=$3; DS=solidsketch-ai-train-s5w; KN=solidsketch-s5w-$B-$R; K=build/kaggle/kernel-$KN
case "$B" in
  gemma3-1b) MS=google/gemma-3/transformers/gemma-3-1b-it/1; SPLIT=0; ACC=NvidiaTeslaT4;;
  gemma4-e2b) MS=google/gemma-4/transformers/gemma-4-e2b-it/1; SPLIT=1; ACC=NvidiaTeslaT4;;
  *) echo "base must be gemma3-1b or gemma4-e2b"; exit 2;;
esac
case "$R" in worker|retry|judge|plan) ROLE=$R; DATA=/kaggle/input/$DS/roles-$B;; single) ROLE=""; DATA=/kaggle/input/$DS;; *) echo "bad role $R"; exit 2;; esac
[ "$B" = gemma4-e2b ] && [ "$R" = single ] && { echo "single weights are the 1B track only"; exit 2; }
rm -rf "${K:?}"; mkdir -p "$K"
sed -e "s|os.environ.get(\"S5_BASE\", \"[^\"]*\")|os.environ.get(\"S5_BASE\", \"/kaggle/input/${MS#google/}\")|" \
    -e "s|os.environ.get(\"S5_DATA\", \"[^\"]*\")|os.environ.get(\"S5_DATA\", \"$DATA\")|" \
    -e "s|os.environ.get(\"S5_ROLE\", \"\")|os.environ.get(\"S5_ROLE\", \"$ROLE\")|" \
    -e "s|os.environ.get(\"S5_SPLIT_GPUS\", \"0\")|os.environ.get(\"S5_SPLIT_GPUS\", \"$SPLIT\")|" tools/train/stage5/kernel_worker.py > "$K/kernel_worker.py"
grep -q "\"S5_DATA\", \"$DATA\"" "$K/kernel_worker.py" && grep -q "\"S5_ROLE\", \"$ROLE\"" "$K/kernel_worker.py" && grep -q "\"S5_BASE\", \"/kaggle/input/${MS#google/}\"" "$K/kernel_worker.py" \
  || { echo "PROBLEM: settings not set in the kernel"; exit 1; }
cat > "$K/kernel-metadata.json" <<JSON
{"id":"$U/$KN","title":"$KN","code_file":"kernel_worker.py","language":"python","kernel_type":"script",
 "is_private":true,"enable_gpu":true,"enable_internet":true,"machine_shape":"$ACC",
 "dataset_sources":["$U/$DS"],"model_sources":["$MS"],"competition_sources":[],"kernel_sources":[]}
JSON
python3 -c 'import json,sys; json.load(open(sys.argv[1]))' "$K/kernel-metadata.json"
echo "kernel $KN: base $MS, role ${ROLE:-all}, data $DATA, split $SPLIT"
[ -n "${DRY:-}" ] && { echo "DRY: not pushed"; exit 0; }
kaggle kernels list --mine 2>/dev/null | grep -iE "running|queued" && { echo "PROBLEM: another kernel is running or queued: one GPU kernel at a time"; exit 1; }
kaggle kernels push -p "$K" --accelerator "$ACC" 2>&1 | tail -3
