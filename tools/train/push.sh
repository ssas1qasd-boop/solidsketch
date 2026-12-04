#!/usr/bin/env bash
# Pushes the private LoRA kernel tools/train/kernel/train.py as <kernel> on <dataset> (the eval turns always come from
# version 1's dataset solidsketch-ai-train, so every version is scored on the same 150). Used by run.sh and by
# plan=train-push (push the kernels again on the datasets already on Kaggle, no new data).
# Usage: bash tools/train/push.sh <user> <dataset> <kernel> [full|smoke]   (owner 2026-12-05: smoke = 500 rows, 50 turns)
set -euo pipefail
cd "$(dirname "$0")/../.."
U=$1; DS=$2; KN=$3; MODE=${4:-full}
SRC="\"$U/$DS\""; [ "$DS" = solidsketch-ai-train ] || SRC="$SRC,\"$U/solidsketch-ai-train\""
K=build/kaggle/kernel-$KN; rm -rf "${K:?}"; mkdir -p $K; sed 's/^TRAIN_DS = "solidsketch-ai-train"/TRAIN_DS = "'$DS'"/' tools/train/kernel/train.py > $K/train.py
grep -q "^TRAIN_DS = \"$DS\"" $K/train.py || { echo "PROBLEM: dataset name not set in train.py"; exit 1; }
sed -i 's/^MODE = "full"$/MODE = "'$MODE'"/' $K/train.py; grep -q "^MODE = \"$MODE\"$" $K/train.py || { echo "PROBLEM: MODE not set"; exit 1; }
# owner 2026-12-04: the base score is computed once (a run's eval_base.json, committed as tools/train/eval_base.json) and reused
[ -f tools/train/eval_base.json ] && python3 tools/train/embed_base.py tools/train/eval_base.json $K/train.py
cat > $K/kernel-metadata.json <<JSON
{"id":"$U/$KN","title":"$KN","code_file":"train.py","language":"python","kernel_type":"script",
 "is_private":true,"enable_gpu":true,"enable_internet":true,"machine_shape":"NvidiaTeslaT4",
 "dataset_sources":[$SRC],"model_sources":["google/gemma-4/transformers/gemma-4-e2b-it/1"],
 "competition_sources":[],"kernel_sources":[]}
JSON
kaggle kernels push -p $K --accelerator NvidiaTeslaT4 2>&1 | tail -3 | tee push.txt
