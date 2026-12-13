#!/usr/bin/env bash
# Stage 5 main coordinator LoRA (docs/ai/STAGE5.md section 3; owner 2026-12-13: after the 4 role LoRAs). Starts from the stage 4
# adapter (kernel solidsketch-lora-s4 -> private dataset solidsketch-lora-s4-final, made here once) and trains on the stage 5 mix
# (private dataset solidsketch-ai-train-s5, plan=train-s5-main-data). Kernel solidsketch-lora-s5 through push.sh (both T4s),
# lr 1e-4, 2 epochs, MAXLEN 2048 (3584 when more than 3 % of the rows would not fit 2048), session guard 6.3 h.
# Scored by train.py on the same 150 held-out + Zero-to-CAD 100 as stage 4.
# Usage: bash tools/train/stage5_main.sh <user>
set -euo pipefail
cd "$(dirname "$0")/../.."
U=$1; DS=solidsketch-ai-train-s5; INIT=solidsketch-lora-s4-final; KN=solidsketch-lora-s5
if ! kaggle datasets status "$U/$INIT" > /dev/null 2>&1; then
  O=build/kaggle/out-s4; rm -rf "${O:?}"; mkdir -p "$O"; kaggle kernels output "$U/solidsketch-lora-s4" -p "$O" 2>&1 | tail -2
  A=$(dirname "$(find "$O" -name adapter_model.safetensors | grep -v resume | head -1)"); [ -s "$A/adapter_model.safetensors" ] || { echo "PROBLEM: no stage 4 adapter"; exit 1; }
  printf '{"title":"%s","id":"%s/%s","licenses":[{"name":"other"}]}\n' "$INIT" "$U" "$INIT" > "$A/dataset-metadata.json"
  kaggle datasets create -p "$A" -q 2>&1 | tail -2
fi
for i in $(seq 1 30); do ok=1; for d in $DS $INIT; do s=$(kaggle datasets status "$U/$d" 2>&1 || true); echo "$d: $s"; [ "$s" = ready ] || ok=0; done
  [ $ok = 1 ] && break; [ "$i" = 30 ] && { echo "PROBLEM: datasets not ready"; exit 1; }; sleep 30; done
G=build/kaggle/s5-gate; rm -rf "${G:?}"; mkdir -p "$G"
kaggle datasets download "$U/$DS" -f train.jsonl -p "$G" -q > /dev/null 2>&1 || true
[ -f "$G/train.jsonl.zip" ] && (cd "$G" && unzip -q -o train.jsonl.zip && rm train.jsonl.zip); [ -s "$G/train.jsonl" ] || { echo "PROBLEM: $DS/train.jsonl"; exit 1; }
ML=$(python3 - "$G/train.jsonl" <<'PY'
import json, sys
n = over = 0
for l in open(sys.argv[1], encoding="utf-8"):
    if not l.strip(): continue
    r = json.loads(l); n += 1
    if sum(len(m["content"]) for m in r["messages"]) / 3.0 > 2048: over += 1
print(2048 if n and over / n <= 0.03 else 3584)
import sys as s; print(f"stage 5 gate: {n} rows, {over} estimated over 2048 tokens", file=s.stderr)
PY
)
echo "MAXLEN $ML"
EVALSETS_DS=solidsketch-evalsets TRAIN_N_SET=0 INIT_DS=$INIT TIME_H_SET=6.3 MAXLEN_SET=$ML EPOCHS_SET=2 bash tools/train/push.sh "$U" "$DS" "$KN" full
