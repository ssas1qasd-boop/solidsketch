#!/usr/bin/env bash
# Owner 2026-12-07 ~16:30 UTC: check stage 3 FULL's ~300 hard prompts on this runner (CPU, train.yml train-stage3-hard):
# the training datasets, stage 2's eval.json (kernel solidsketch-lora-z output) and the Gemma 4 tokenizer from Kaggle,
# then tools/train/stage3_hard.py and the frozen-set leak gate on the picked rows. Nothing is uploaded.
# Usage: bash tools/train/stage3_hard.sh <kaggle user>
set -euo pipefail
cd "$(dirname "$0")/../.."
U=$1; D=build/s3hard; mkdir -p "$D/ds" "$D/z"
for s in solidsketch-ai-train-z2c solidsketch-ai-train-v2 solidsketch-ai-train; do
  kaggle datasets download "$U/$s" -p "$D/ds/$s" --unzip -q 2>&1 | tail -1; done
kaggle kernels output "$U/solidsketch-lora-z" -p "$D/z" 2>&1 | tail -1
E=$(find "$D/z" -name eval.json | head -1); [ -n "$E" ] || { echo "PROBLEM: no stage 2 eval.json"; exit 1; }
M=$D/base; if [ ! -f "$M/tokenizer.json" ]; then kaggle models instances versions download google/gemma-4/transformers/gemma-4-e2b-it/1 -p "$M" --untar 2>&1 | tail -1
  C=$(find "$M" -name tokenizer.json | head -1); [ "$(dirname "$C")" = "$M" ] || cp "$(dirname "$C")"/*token* "$(dirname "$C")"/*.json "$M"/ 2>/dev/null; find "$M" -name "*.safetensors" -delete; fi
pip install -q "transformers>=4.56" sentencepiece tokenizers > /dev/null 2>&1
python3 tools/train/stage3_hard.py "$D/ds" "$E" "$M" "$D/out" 300
python3 tools/train/stage3_leak8.py "$D/ds" || true
python3 tools/train/evalsets/leak_gate.py "$D/out/hard.jsonl"
