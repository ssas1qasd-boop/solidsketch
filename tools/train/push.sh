#!/usr/bin/env bash
# Pushes the private LoRA kernel tools/train/kernel/train.py as <kernel> on <dataset> (the eval turns always come from
# version 1's dataset solidsketch-ai-train, so every version is scored on the same 150). Used by run.sh and by
# plan=train-push (push the kernels again on the datasets already on Kaggle, no new data).
# Usage: bash tools/train/push.sh <user> <dataset> <kernel> [full|smoke] [checkpoint dataset]
# (owner 2026-12-05: smoke = about 100 rows; the checkpoint dataset = the session before's resume point, tools/train/resume.sh)
# Env: KSRC_SET = a kernel of ours whose output is an input (stage 6 gen: solidsketch-lora-s6). TRAIN_N_SET = rows to train (0 = all), INIT_DS = dataset with the adapter to start from (stage 2).
set -euo pipefail
cd "$(dirname "$0")/../.."
U=$1; DS=$2; KN=$3; MODE=${4:-full}; CK=${5:-}
SRC="\"$U/$DS\""; [ "$DS" = solidsketch-ai-train ] || SRC="$SRC,\"$U/solidsketch-ai-train\""
[ -z "$CK" ] || SRC="$SRC,\"$U/$CK\""
N=${TRAIN_N_SET:-0}; INIT=${INIT_DS:-}; [ -z "$INIT" ] || SRC="$SRC,\"$U/$INIT\""
for x in ${EXTRA_DS_SET:-}; do SRC="$SRC,\"$U/$x\""; done   # stage 6 gen / dpo: more of our datasets (space-separated)
EVS=${EVALSETS_DS:-}; [ -z "$EVS" ] || SRC="$SRC,\"$U/$EVS\""   # review 2026-12-06 (stage 4): the frozen dev set
[ "$EVS" = solidsketch-evalsets ] || SRC="$SRC,\"$U/solidsketch-evalsets\""   # review item #5: the Zero-to-CAD 100 (own column)
K=build/kaggle/kernel-$KN; rm -rf "${K:?}"; mkdir -p $K; sed 's/^TRAIN_DS = "solidsketch-ai-train"/TRAIN_DS = "'$DS'"/' tools/train/kernel/train.py > $K/train.py
grep -q "^TRAIN_DS = \"$DS\"" $K/train.py || { echo "PROBLEM: dataset name not set in train.py"; exit 1; }
sed -i 's/^MODE = "full"$/MODE = "'$MODE'"/' $K/train.py; grep -q "^MODE = \"$MODE\"$" $K/train.py || { echo "PROBLEM: MODE not set"; exit 1; }
sed -i 's/^RESUME_DS = ""$/RESUME_DS = "'$CK'"/' $K/train.py; grep -q "^RESUME_DS = \"$CK\"$" $K/train.py || { echo "PROBLEM: RESUME_DS not set"; exit 1; }
sed -i 's/^TRAIN_N_SET = 0$/TRAIN_N_SET = '$N'/; s/^INIT_DS = ""$/INIT_DS = "'$INIT'"/' $K/train.py
sed -i 's/^EVALSETS_DS = ""$/EVALSETS_DS = "'$EVS'"/' $K/train.py; grep -q "^EVALSETS_DS = \"$EVS\"$" $K/train.py || { echo "PROBLEM: EVALSETS_DS not set"; exit 1; }
grep -q "^TRAIN_N_SET = $N$" $K/train.py && grep -q "^INIT_DS = \"$INIT\"$" $K/train.py || { echo "PROBLEM: TRAIN_N_SET / INIT_DS not set"; exit 1; }
# owner 2026-12-09 (stage 4): optional session length (hours) and sequence length; train.py's own defaults when unset
[ -z "${TIME_H_SET:-}" ] || { sed -i 's/"TIME_H": 6.5,/"TIME_H": '"$TIME_H_SET"',/' $K/train.py; grep -q "\"TIME_H\": $TIME_H_SET," $K/train.py || { echo "PROBLEM: TIME_H not set"; exit 1; }; }
[ -z "${MAXLEN_SET:-}" ] || { sed -i 's/^MAXLEN = 3072;/MAXLEN = '"$MAXLEN_SET"';/' $K/train.py; grep -q "^MAXLEN = $MAXLEN_SET;" $K/train.py || { echo "PROBLEM: MAXLEN not set"; exit 1; }; }
[ -z "${EPOCHS_SET:-}" ] || { sed -i 's/"EPOCHS": 1, "EVAL_N": 150,/"EPOCHS": '"$EPOCHS_SET"', "EVAL_N": 150,/' $K/train.py; grep -q "\"EPOCHS\": $EPOCHS_SET, \"EVAL_N\": 150," $K/train.py || { echo "PROBLEM: EPOCHS not set"; exit 1; }; }
# owner 2026-12-17 (stage 6): learning rate, scored checkpoints, the stage 4 gate and the length stop (train.py top)
[ -z "${LR_SET:-}" ] || { sed -i 's/^MAXLEN = \([0-9]*\); ACC = 8; LR = 1e-4 /MAXLEN = \1; ACC = 8; LR = '"$LR_SET"' /' $K/train.py; grep -q "; LR = $LR_SET " $K/train.py || { echo "PROBLEM: LR not set"; exit 1; }; }
[ -z "${SMOKE_TIME_H_SET:-}" ] || { sed -i 's/"TIME_H": 0.75,/"TIME_H": '"$SMOKE_TIME_H_SET"',/' $K/train.py; grep -q "\"TIME_H\": $SMOKE_TIME_H_SET," $K/train.py || { echo "PROBLEM: smoke TIME_H not set"; exit 1; }; }
S6="CKPTS = ${CKPTS_SET:-0}; GATE_DEV = ${GATE_DEV_SET:-0}; GATE_Z2C = ${GATE_Z2C_SET:-0}; LEN_FAIL = ${LEN_FAIL_SET:-0}"
sed -i "s/^CKPTS = 0; GATE_DEV = 0; GATE_Z2C = 0; LEN_FAIL = 0$/$S6/" $K/train.py; grep -q "^$S6$" $K/train.py || { echo "PROBLEM: stage 6 settings not set"; exit 1; }
# owner 2026-12-04: the base score is computed once (a run's eval_base.json, committed as tools/train/eval_base.json) and reused
[ -f tools/train/eval_base.json ] && python3 tools/train/embed_base.py tools/train/eval_base.json $K/train.py
cat > $K/kernel-metadata.json <<JSON
{"id":"$U/$KN","title":"$KN","code_file":"train.py","language":"python","kernel_type":"script",
 "is_private":true,"enable_gpu":true,"enable_internet":true,"machine_shape":"${ACCEL:-NvidiaTeslaT4}",
 "dataset_sources":[$SRC],"model_sources":["google/gemma-4/transformers/gemma-4-e2b-it/1"],
 "competition_sources":[],"kernel_sources":[${KSRC_SET:+\"$U/$KSRC_SET\"}]}
JSON
kaggle kernels push -p $K --accelerator "${ACCEL:-NvidiaTeslaT4}" 2>&1 | tail -3 | tee push.txt
