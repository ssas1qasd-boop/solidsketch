#!/usr/bin/env bash
# plan=qairt-why (owner 2026-12-14 10:53 UTC "عاوز أعرف أسباب الغلط ايه و نصلحها"): evidence for the 24 failures of the 100-question
# QDC test. 1) what the training rows teach (data_why.py: stage 2 z2c rows + stage 1 v2 rows); 2) the failed prompts + 5 passing
# controls on the float model off-device (float_why.py), stage 2 adapter as the AI Hub model has it (TL_MLP=0) and with its mlp LoRA (TL_MLP=1).
set -uo pipefail
O=${1:-out}; H=$(cd "$(dirname "$0")" && pwd); W=/mnt/q/why; mkdir -p "$W" "$O"
step() { local n=$1; shift; echo "## $n $(date -u +%H:%M)"; "$@" > "$W/$n.log" 2>&1; local rc=$?; echo "rc=$rc $(date -u +%H:%M)"; grep -E "${PAT:-.}" "$W/$n.log" | tail -${TL:-15} | cut -c1-600 | sed 's/^/    /'; cp "$W/$n.log" "$O/" 2>/dev/null; return $rc; }
SWAP_G=${SWAP_G:-32} . "$H/venv.sh"; echo "model: $MD"
for ds in solidsketch-ai-train-z2c solidsketch-ai-train-v2; do D=/mnt/q/td/$ds; mkdir -p "$D"
  [ -s "$D/train.jsonl" ] || kaggle datasets download "$KU/$ds" -f train.jsonl -p "$D" -q > /dev/null 2>&1
  [ -f "$D/train.jsonl.zip" ] && (cd "$D" && unzip -q -o train.jsonl.zip && rm train.jsonl.zip); echo "$ds: $(wc -l < "$D/train.jsonl" 2>/dev/null) rows"; done
TL=200 step data python3.12 "$H/data_why.py" /mnt/q/td/solidsketch-ai-train-z2c/train.jsonl /mnt/q/td/solidsketch-ai-train-v2/train.jsonl
AD=/mnt/q/s2ad; [ -f "$AD/adapter_model.safetensors" ] || kaggle datasets download -d "$KU/solidsketch-lora-z-final" -p "$AD" --unzip 2>&1 | tail -1
AD=$(dirname "$(find "$AD" -name adapter_model.safetensors | head -1)"); echo "stage 2 adapter: $AD"
for v in 0 1; do TL_MLP=$v TL_NOLORA=1 TL_ADAPTERS="worker=$AD" PAT="FLOAT|variant|mlp merged|PROBLEM|Error|error" TL=40 step float-mlp$v \
  /mnt/q/vh/bin/python -u "$H/float_why.py" "$MD" "$W/g$v" "$H/why_prompts.txt"; done
