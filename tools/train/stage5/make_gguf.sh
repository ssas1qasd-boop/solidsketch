#!/usr/bin/env bash
# Stage 5: a GGUF base + 4 UNTRAINED role adapters (worker / retry / judge / plan, rank 16, random) for the in-app
# llama.cpp worker runtime, until the trained adapters exist (owner rule: real models on the emulator). Uses the pinned
# llama.cpp in third_party (scripts/fetch_deps.sh) for the converters. Output: <out>/base.gguf, <out>/lora-<role>.gguf.
# Usage: bash tools/train/stage5/make_gguf.sh <hf repo, safetensors> <out dir> [q8_0|f16]
set -uo pipefail
REPO=$1; OUT=$2; Q=${3:-q8_0}; mkdir -p "$OUT"; L=third_party/llama.cpp
[ -f "$L/.done" ] || bash scripts/fetch_deps.sh > /dev/null 2>&1
[ -f build/llama-conv/convert_hf_to_gguf.py ] || { rm -rf build/llama-conv; git clone -q --filter=blob:none --no-checkout https://github.com/ggml-org/llama.cpp.git build/llama-conv \
  && git -C build/llama-conv checkout -q "$(sed -n 's/^commit=//p' $L/.done)" -- convert_hf_to_gguf.py convert_lora_to_gguf.py gguf-py conversion requirements; }
pip install -q --index-url https://download.pytorch.org/whl/cpu torch > /dev/null 2>&1
pip install -q "transformers>=4.56" peft safetensors sentencepiece protobuf build/llama-conv/gguf-py > /dev/null 2>&1
python3 -I - "$REPO" "$OUT" <<'PY' || exit 1
import os, sys, torch
from huggingface_hub import snapshot_download
from transformers import AutoModelForCausalLM
from peft import LoraConfig, get_peft_model
repo, out = sys.argv[1], sys.argv[2]
hf = snapshot_download(repo, local_dir=os.path.join(out, "hf"), allow_patterns=["*.json", "*.safetensors", "tokenizer*", "*.model", "*.jinja"])
m = AutoModelForCausalLM.from_pretrained(hf, torch_dtype=torch.float32)
for i, role in enumerate(["worker", "retry", "judge", "plan"]):
    torch.manual_seed(100 + i)
    p = get_peft_model(m, LoraConfig(r=16, lora_alpha=32, target_modules=["q_proj", "k_proj", "v_proj", "o_proj"], init_lora_weights=False))
    for n, w in p.named_parameters():
        if "lora_B" in n: torch.nn.init.normal_(w, std=1e-4)   # small: the base still answers; only the swap is shown
    p.save_pretrained(os.path.join(out, "lora-" + role)); m = p.unload()
print("adapters made")
PY
python3 build/llama-conv/convert_hf_to_gguf.py "$OUT/hf" --outtype "$Q" --outfile "$OUT/base.gguf" > "$OUT/convert.log" 2>&1 || { tail -3 "$OUT/convert.log"; exit 1; }
for r in worker retry judge plan; do
  python3 build/llama-conv/convert_lora_to_gguf.py "$OUT/lora-$r" --base "$OUT/hf" --outtype f16 --outfile "$OUT/lora-$r.gguf" > "$OUT/lora-$r.log" 2>&1 || { tail -3 "$OUT/lora-$r.log"; exit 1; }
done
rm -rf "$OUT/hf" "$OUT"/lora-worker "$OUT"/lora-retry "$OUT"/lora-judge "$OUT"/lora-plan
ls -l "$OUT"/*.gguf
