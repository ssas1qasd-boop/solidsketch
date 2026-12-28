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
  stage2-e2b) MS=google/gemma-4/transformers/gemma-4-e2b-it/1; SPLIT=1; ACC=NvidiaTeslaT4; INIT=/kaggle/input/solidsketch-lora-z; IK=solidsketch-lora-z;;   # OUR stage 2 model (owner 2026-12-07)
  stage4-e2b) MS=google/gemma-4/transformers/gemma-4-e2b-it/1; SPLIT=1; ACC=NvidiaTeslaT4; INIT=/kaggle/input/solidsketch-lora-s4; IK=solidsketch-lora-s4;;   # OUR stage 4 model (owner 2026-12-13: role LoRAs go with the stage 4 model)
  stage6-e2b) MS=google/gemma-4/transformers/gemma-4-e2b-it/1; SPLIT=1; ACC=NvidiaTeslaT4; INIT=/kaggle/input/solidsketch-lora-s6b; IK=solidsketch-lora-s6b
    INIT_SUB=adapter; DS=solidsketch-ai-train-s6-roles; KN=solidsketch-s6w-$R; K=build/kaggle/kernel-$KN; CK=5
    START=/kaggle/input/solidsketch-s5w-stage4-e2b-$R; SK=solidsketch-s5w-stage4-e2b-$R;;   # stage 6 roles (owner 2026-12-17): the stage 6 model (best checkpoint), from each role's stage 5 LoRA
  *) echo "base must be gemma3-1b, gemma4-e2b, stage2-e2b, stage4-e2b or stage6-e2b"; exit 2;;
esac
RB=$B; case "$B" in stage2-e2b|stage4-e2b|stage6-e2b) RB=gemma4-e2b;; esac   # the same app-format role files
case "$R" in worker|retry|judge|plan) ROLE=$R; DATA=/kaggle/input/$DS/roles-$RB;; single) ROLE=""; DATA=/kaggle/input/$DS;; *) echo "bad role $R"; exit 2;; esac
[ "$B" != gemma3-1b ] && [ "$R" = single ] && { echo "single weights are the 1B track only"; exit 2; }
rm -rf "${K:?}"; mkdir -p "$K"
sed -e "s|os.environ.get(\"S5_BASE\", \"[^\"]*\")|os.environ.get(\"S5_BASE\", \"/kaggle/input/${MS#google/}\")|" \
    -e "s|os.environ.get(\"S5_DATA\", \"[^\"]*\")|os.environ.get(\"S5_DATA\", \"$DATA\")|" \
    -e "s|os.environ.get(\"S5_ROLE\", \"\")|os.environ.get(\"S5_ROLE\", \"$ROLE\")|" \
    -e "s|os.environ.get(\"S5_SPLIT_GPUS\", \"0\")|os.environ.get(\"S5_SPLIT_GPUS\", \"$SPLIT\")|" \
    -e "s|os.environ.get(\"S5_INIT\", \"\")|os.environ.get(\"S5_INIT\", \"${INIT:-}\")|" \
    -e "s|os.environ.get(\"S5_EVAL_BEFORE\", \"0\")|os.environ.get(\"S5_EVAL_BEFORE\", \"${EVAL_BEFORE:-0}\")|" \
    -e "s|os.environ.get(\"S5_INIT_SUB\", \"\")|os.environ.get(\"S5_INIT_SUB\", \"${INIT_SUB:-}\")|" \
    -e "s|os.environ.get(\"S5_START\", \"\")|os.environ.get(\"S5_START\", \"${START:-}\")|" \
    -e "s|os.environ.get(\"S5_CKPTS\", \"0\")|os.environ.get(\"S5_CKPTS\", \"${CK:-0}\")|" tools/train/stage5/kernel_worker.py > "$K/kernel_worker.py"
grep -q "\"S5_DATA\", \"$DATA\"" "$K/kernel_worker.py" && grep -q "\"S5_ROLE\", \"$ROLE\"" "$K/kernel_worker.py" && grep -q "\"S5_BASE\", \"/kaggle/input/${MS#google/}\"" "$K/kernel_worker.py" \
  || { echo "PROBLEM: settings not set in the kernel"; exit 1; }
KS=""; [ -n "${INIT:-}" ] && KS="\"$U/$IK\""; [ -n "${SK:-}" ] && KS="$KS,\"$U/$SK\""   # the stage 2 / stage 4 kernel's output (its adapter)
cat > "$K/kernel-metadata.json" <<JSON
{"id":"$U/$KN","title":"$KN","code_file":"kernel_worker.py","language":"python","kernel_type":"script",
 "is_private":true,"enable_gpu":true,"enable_internet":true,"machine_shape":"$ACC",
 "dataset_sources":["$U/$DS"],"model_sources":["$MS"],"competition_sources":[],"kernel_sources":[$KS]}
JSON
python3 -c 'import json,sys; json.load(open(sys.argv[1]))' "$K/kernel-metadata.json"
echo "kernel $KN: base $MS, role ${ROLE:-all}, data $DATA, split $SPLIT"
[ -n "${DRY:-}" ] && { echo "DRY: not pushed"; exit 0; }
kaggle kernels list --mine 2>/dev/null | grep -iE "running|queued" && { echo "PROBLEM: another kernel is running or queued: one GPU kernel at a time"; exit 1; }
kaggle kernels push -p "$K" --accelerator "$ACC" 2>&1 | tail -3
