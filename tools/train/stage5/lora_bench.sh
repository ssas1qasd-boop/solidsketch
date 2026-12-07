#!/usr/bin/env bash
# Stage 5 (owner 2026-12-07 ~07:30 Cairo): LoRA per role, measured. One small base + 4 role adapters (worker / retry /
# judge / plan) swapped at run time on the CPU, through llama.cpp (MIT; the only runtime found with run-time LoRA load and
# per-request switching on CPU; LiteRT-LM 0.20 has no LoRA option, MediaPipe LLM Inference applies LoRA at load, GPU only).
# The adapters are UNTRAINED (random, rank 16 on q/k/v/o): only cost is measured (load time, RSS per adapter, time of a
# request that switches the adapter vs one that keeps it, 4 parallel slots each with its own adapter), not quality.
# Runs on the GitHub runner (x86 CPU, like the emulator's model server); prints LORA ... lines.
# Usage: bash tools/train/stage5/lora_bench.sh <hf repo of the base, safetensors> <name>
set -uo pipefail
REPO=$1; NAME=$2; W=build/lora/$NAME; mkdir -p "$W"
pip install -q --index-url https://download.pytorch.org/whl/cpu torch > /dev/null 2>&1
pip install -q "transformers>=4.56" peft safetensors sentencepiece gguf > /dev/null 2>&1
[ -d build/llama.cpp ] || git clone -q --depth 1 https://github.com/ggml-org/llama.cpp build/llama.cpp
pip install -q -r build/llama.cpp/requirements/requirements-convert_hf_to_gguf.txt > /dev/null 2>&1 || true
python3 -I - "$REPO" "$W" <<'PY' || { echo "LORA $NAME: base / adapters not made"; exit 0; }
import sys, os, torch
from huggingface_hub import snapshot_download
from transformers import AutoModelForCausalLM
from peft import LoraConfig, get_peft_model
repo, w = sys.argv[1], sys.argv[2]
base = snapshot_download(repo, local_dir=os.path.join(w, "hf"), token=os.environ.get("HF_TOKEN") or None,
                         allow_patterns=["*.json", "*.safetensors", "tokenizer*", "*.model", "*.jinja"])
m = AutoModelForCausalLM.from_pretrained(base, torch_dtype=torch.float32)
for i, role in enumerate(["worker", "retry", "judge", "plan"]):
    torch.manual_seed(i)
    p = get_peft_model(m, LoraConfig(r=16, lora_alpha=32, target_modules=["q_proj", "k_proj", "v_proj", "o_proj"], init_lora_weights=False))
    p.save_pretrained(os.path.join(w, "lora-" + role)); m = p.unload()
print("LORA adapters made")
PY
python3 build/llama.cpp/convert_hf_to_gguf.py "$W/hf" --outtype q8_0 --outfile "$W/base-q8_0.gguf" > "$W/convert.log" 2>&1 || { echo "LORA $NAME: base convert failed: $(tail -2 "$W/convert.log")"; exit 0; }
for r in worker retry judge plan; do
  python3 build/llama.cpp/convert_lora_to_gguf.py "$W/lora-$r" --base "$W/hf" --outtype f16 --outfile "$W/lora-$r.gguf" > "$W/lora-$r.log" 2>&1 \
    || { echo "LORA $NAME: adapter $r convert failed: $(tail -2 "$W/lora-$r.log")"; exit 0; }
done
echo "LORA $NAME: base $(stat -c %s "$W/base-q8_0.gguf") bytes, adapter $(stat -c %s "$W/lora-worker.gguf") bytes each"
# the server binary of the newest llama.cpp release (ubuntu x64, CPU)
if [ ! -x build/llama-bin/llama-server ]; then
  U=$(curl -s https://api.github.com/repos/ggml-org/llama.cpp/releases/latest | python3 -I -c 'import json,sys; print([a["browser_download_url"] for a in json.load(sys.stdin)["assets"] if "ubuntu-x64" in a["name"] and a["name"].endswith(".zip") and "vulkan" not in a["name"]][0])')
  mkdir -p build/llama-bin && curl -fsSL -o build/llama-bin/l.zip "$U" && (cd build/llama-bin && unzip -q -o l.zip && find . -name llama-server -exec cp {} . \; -exec chmod +x llama-server \;)
  for so in $(find build/llama-bin -name '*.so*'); do cp -n "$so" build/llama-bin/ 2>/dev/null; done
fi
export LD_LIBRARY_PATH=$PWD/build/llama-bin:${LD_LIBRARY_PATH:-}
python3 -I tools/train/stage5/lora_bench.py --server build/llama-bin/llama-server --base "$W/base-q8_0.gguf" \
  --loras "$W/lora-worker.gguf" "$W/lora-retry.gguf" "$W/lora-judge.gguf" "$W/lora-plan.gguf" --name "$NAME" --out "$W/result.json" > "$W/bench.log" 2>&1
grep -E "^LORA" "$W/bench.log" || { echo "LORA $NAME: bench failed: server $(ls -l build/llama-bin/llama-server 2>&1 | cut -c1-80)"; tail -5 "$W/bench.log" | sed "s/^/LORA $NAME log: /" | cut -c1-600; }
