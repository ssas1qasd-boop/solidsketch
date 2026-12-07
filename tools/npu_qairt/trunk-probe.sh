#!/usr/bin/env bash
# CI step (plan=qairt-trunk-probe): qai-hub-models 0.68.0 gemma4 template on E2B, tiny (4 layers), local CPU only.
set -uo pipefail
O=${1:-out}; mkdir -p "$O"; H=$(cd "$(dirname "$0")" && pwd)
M=/mnt/q/gemma; mkdir -p $M; [ -n "$(find $M -name config.json)" ] || kaggle models instances versions download google/gemma-4/transformers/gemma-4-e2b-it/1 -p $M --untar 2>&1 | tail -3
M=$(dirname "$(find $M -name config.json | head -1)")
python3.12 -m venv /mnt/q/vh && . /mnt/q/vh/bin/activate
pip install -q --extra-index-url https://download.pytorch.org/whl/cpu "qai-hub-models[gemma-4-e4b-it]==0.68.0" 2>&1 | tail -3
pip list 2>/dev/null | grep -iE "^(torch|transformers|onnx|onnxscript|onnx-ir|onnxruntime|aimet|qai)" 
echo "## trunk probe"; python -I "$H/trunk_probe.py" "$M" "$O/trunk" 4 128 4096 2>&1 | grep -vE "it/s|%\|" | tail -60; echo "rc=$?"
du -sh "$O"/trunk/part* 2>/dev/null
