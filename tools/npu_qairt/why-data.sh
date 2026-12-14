#!/usr/bin/env bash
# plan=qairt-why-data: only part 1 of why.sh (training-row counts for the failure groups), no model, so it reads back in minutes.
set -uo pipefail
H=$(cd "$(dirname "$0")" && pwd)
python3.12 -m pip install -q kaggle 2>&1 | tail -1
KU=$(python3.12 -c 'from kaggle.api.kaggle_api_extended import KaggleApi as K; a=K(); a.authenticate(); print(a.config_values.get("username") or "")' 2>/dev/null)
for ds in solidsketch-ai-train-z2c solidsketch-ai-train-v2; do D=/tmp/td/$ds; mkdir -p "$D"
  kaggle datasets download "$KU/$ds" -f train.jsonl -p "$D" -q > /dev/null 2>&1
  [ -f "$D/train.jsonl.zip" ] && (cd "$D" && unzip -q -o train.jsonl.zip && rm train.jsonl.zip); echo "$ds: $(wc -l < "$D/train.jsonl" 2>/dev/null) rows"; done
python3.12 "$H/data_why.py" /tmp/td/solidsketch-ai-train-z2c/train.jsonl /tmp/td/solidsketch-ai-train-v2/train.jsonl 2>&1 | cut -c1-500
