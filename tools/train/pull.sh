#!/usr/bin/env bash
# AI plan Phase 10 (CI runner, plan=train-pull): the private kernel's status, and its output when it has finished
# (train.log, eval.json; the adapter is uploaded as a CI artifact, never committed). Nothing of the token is printed.
set -uo pipefail
cd "$(dirname "$0")/../.."
U=$(python3 -c 'from kaggle.api.kaggle_api_extended import KaggleApi as K; a=K(); a.authenticate(); print(a.config_values.get("username") or "")')
kaggle kernels status "$U/solidsketch-lora" 2>&1 | tee status.txt
mkdir -p kaggle-out
kaggle kernels output "$U/solidsketch-lora" -p kaggle-out 2>&1 | tail -3
[ -f kaggle-out/train.log ] && tail -40 kaggle-out/train.log > train-log.txt
[ -f kaggle-out/eval.json ] && cp kaggle-out/eval.json eval.txt
ls -la kaggle-out | head -30 > out-files.txt
