#!/usr/bin/env bash
# Stage 5 setup B (owner 2026-12-07): OUR stage 2 model (Gemma 4 E2B + the stage 2 LoRA, merged exactly as export.sh does)
# as a GGUF for the in-app llama.cpp runtime, plus 4 UNTRAINED role adapters on it (worker / retry / judge / plan, made
# from its config on the meta device), until the trained adapters exist. CPU only, on the runner (train.yml
# train-stage2-gguf). Output: build/s2gguf/{base.gguf (Q4_K_M), lora-<role>.gguf, sizes.txt} -> artifact gguf-stage2.
# Usage: bash tools/train/stage2_gguf.sh <kaggle user>
set -euo pipefail
cd "$(dirname "$0")/../.."
U=$1; B=build/export; F=solidsketch-lora-z; G=build/s2gguf; mkdir -p "$B" "$G" logs
echo "== the stage 2 adapter (kernel $F output) and the base (Kaggle model gemma-4-e2b-it)"
O=$B/out-$F; rm -rf "${O:?}"; mkdir -p "$O"; kaggle kernels output "$U/$F" -p "$O" 2>&1 | tail -1
R=$(dirname "$(find "$O" -path '*resume/state.json' | head -1)"); [ -f "$R/adapter_model.safetensors" ] || { echo "PROBLEM: no stage 2 adapter"; exit 1; }
find "$O" -type f ! -name "adapter_*" -delete
M=$B/base; if [ ! -f "$M/config.json" ]; then rm -rf "${M:?}"; kaggle models instances versions download google/gemma-4/transformers/gemma-4-e2b-it/1 -p "$M" --untar 2>&1 | tail -1
  C=$(find "$M" -name config.json | head -1); [ "$(dirname "$C")" = "$M" ] || mv "$(dirname "$C")"/* "$M"/; rm -f "$M"/*.tar.gz; fi
echo "== merge (export.py's own merge: every key keeps its name)"
pip install -q --index-url https://download.pytorch.org/whl/cpu torch > /dev/null 2>&1
pip install -q "transformers>=4.56" peft safetensors sentencepiece protobuf accelerate > /dev/null 2>&1
python3 - "$M" "$R" "$B/merged" <<'PY'
import glob, json, os, shutil, sys
sys.path.insert(0, "tools/train/export")
from export import lora_pairs, merge_file
from safetensors.torch import load_file, save_file
m, a, out = sys.argv[1:]
cfg = json.load(open(f"{a}/adapter_config.json")); scale = cfg["lora_alpha"] / cfg["r"]
pairs = lora_pairs(load_file(f"{a}/adapter_model.safetensors")); done = set()
shutil.rmtree(out, ignore_errors=True); shutil.copytree(m, out, ignore=shutil.ignore_patterns("*.safetensors"))
for f in sorted(glob.glob(f"{m}/*.safetensors")):
    t = merge_file(load_file(f), pairs, scale, done); save_file(t, f"{out}/{os.path.basename(f)}", metadata={"format": "pt"}); del t; os.remove(f)
miss = set(pairs) - done
print(f"merged {len(done)} of {len(pairs)} LoRA pairs (scale {scale})"); sys.exit(1 if miss else 0)
PY
rm -f "$M/config.json"   # the base shards were removed during the merge
echo "== GGUF (llama.cpp of third_party, its converter and llama-quantize)"
[ -f third_party/llama.cpp/.done ] || bash scripts/fetch_deps.sh > /dev/null 2>&1
LC=build/llama-full; [ -d "$LC/tools" ] || { rm -rf "$LC"; git clone -q --filter=blob:none https://github.com/ggml-org/llama.cpp.git "$LC" && git -C "$LC" checkout -q "$(sed -n 's/^commit=//p' third_party/llama.cpp/.done)"; }
pip install -q "$LC/gguf-py" > /dev/null 2>&1
python3 "$LC/convert_hf_to_gguf.py" "$B/merged" --outtype f16 --outfile "$G/base-f16.gguf" > logs/s2gguf-convert.log 2>&1 || { tail -5 logs/s2gguf-convert.log; exit 1; }
cmake -S "$LC" -B "$LC/b" -DCMAKE_BUILD_TYPE=Release -DLLAMA_CURL=OFF -DGGML_NATIVE=ON > /dev/null && cmake --build "$LC/b" --target llama-quantize -j 4 > logs/s2gguf-build.log 2>&1 || { tail -5 logs/s2gguf-build.log; exit 1; }
"$LC/b/bin/llama-quantize" "$G/base-f16.gguf" "$G/base.gguf" Q4_K_M > logs/s2gguf-quant.log 2>&1 || { tail -5 logs/s2gguf-quant.log; exit 1; }
rm -f "$G/base-f16.gguf"
echo "== 4 untrained role adapters on the merged model (meta device), as GGUF"
python3 tools/train/stage5/make_lora_meta.py "$B/merged" "$G/peft" worker retry judge plan
for r in worker retry judge plan; do
  python3 "$LC/convert_lora_to_gguf.py" "$G/peft/lora-$r" --base "$B/merged" --outtype f16 --outfile "$G/lora-$r.gguf" > logs/s2gguf-lora-$r.log 2>&1 \
    || { echo "PROBLEM: adapter $r to GGUF:"; tail -5 logs/s2gguf-lora-$r.log; exit 1; }
done
rm -rf "$G/peft" "$B/merged"
ls -l "$G" | tee "$G/sizes.txt"
