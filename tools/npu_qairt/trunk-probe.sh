#!/usr/bin/env bash
# CI step (plan=qairt-trunk-probe): qai-hub-models 0.68.0 gemma4 template on E2B, tiny (4 layers), local CPU only.
set -uo pipefail
O=${1:-out}; mkdir -p "$O"; H=$(cd "$(dirname "$0")" && pwd)
M=/mnt/q/gemma; mkdir -p $M; [ -n "$(find $M -name config.json)" ] || kaggle models instances versions download google/gemma-4/transformers/gemma-4-e2b-it/1 -p $M --untar 2>&1 | tail -3
M=$(dirname "$(find $M -name config.json | head -1)")
# runner died with no output on run 47901647490 (likely OOM: fp32 state dict incl. the 262144x8960 PLE table): add swap
df -h /mnt | tail -1; free -g | head -2
[ -f /mnt/swapq ] || { sudo fallocate -l 28G /mnt/swapq && sudo chmod 600 /mnt/swapq && sudo mkswap /mnt/swapq >/dev/null && sudo swapon /mnt/swapq; }; free -g | tail -1
python3.12 -m venv /mnt/q/vh && . /mnt/q/vh/bin/activate
# no gemma4 extra on PyPI: the pins of models/gemma_4_e4b_it/requirements.txt + templates/gemma4/requirements.txt (v0.68.0)
pip install -q --extra-index-url https://download.pytorch.org/whl/cpu "qai-hub-models==0.68.0" 2>&1 | tail -2
pip install -q --extra-index-url https://download.pytorch.org/whl/cpu "transformers>=5.10,<5.11" "aimet-onnx==2.28.0" accelerate==1.12.0 sentencepiece==0.2.1 \
  onnx==1.18.0 onnxscript==0.7.0 onnx-ir==0.2.1 torch==2.10.0 torchvision==0.25.0 onnxruntime==1.31.0 psutil datasets safetensors opencv-python-headless 2>&1 | grep -vi "notice\|dependency resolver\|requires\|incompatible" | tail -3
pip list 2>/dev/null | grep -iE "^(torch|transformers|onnx|onnxscript|onnx-ir|onnxruntime|aimet|qai)" 
python -c "import qai_hub_models.models.templates.gemma4.model" 2>&1 | tail -2
echo "## trunk probe"; ( python -u -I "$H/trunk_probe.py" "$M" "$O/trunk" 10 128 4096 2>&1 | grep --line-buffered -vE "it/s|%\||onnxruntime:Default|Last layer must" | cut -c1-3000 | tee "$O/trunk_probe.log" ) & P=$!
while kill -0 $P 2>/dev/null; do sleep 60; echo "[mem] $(free -m | awk '/Mem/{print $3"M used"} /Swap/{print $3"M swap"}' | tr '\n' ' ')"; done; wait $P; echo "rc=$?"
du -sh /mnt/q/trunk_parts/part* 2>/dev/null
