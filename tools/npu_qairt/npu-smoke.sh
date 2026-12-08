#!/usr/bin/env bash
# plan=qairt-npu-smoke: the Genie-layout smoke bundle for agent 4. Tiny E2B graph from qai-hub-models templates/gemma4
# (random init, cut layers) + 4 Conv LoRA roles -> creator -> converter -> quantizer (a16w8) -> lora-importer ->
# SM8750 / HTP v79 context binary + adapter sections. Bundle files flat in <out>; work + logs in /mnt/q/ns (CI log).
set -uo pipefail
O=${1:-out}; S=${QAIRT_SDK:?}; H=$(cd "$(dirname "$0")" && pwd); W=/mnt/q/ns; mkdir -p "$W" "$O"
LAY=${NS_LAYERS:-10}; SEQ=${NS_SEQ:-128}; CTX=${NS_CTX:-4096}
step() { local n=$1; shift; echo "## $n $(date -u +%H:%M)"; set -o pipefail; "$@" 2>&1 | tee "$W/$n.log" | grep --line-buffered -E "ERROR|Error|rror:|Killed|saved|Saved|completed|calibration:|trained adapter|attach points" | cut -c1-300 | sed 's/^/  > /'; local rc=${PIPESTATUS[0]}; echo "rc=$rc $(date -u +%H:%M)"; tail -${TL:-25} "$W/$n.log" | cut -c1-600 | sed 's/^/    /'; return $rc; }
MD=/mnt/q/gemma; mkdir -p $MD; [ -n "$(find $MD -name config.json)" ] || kaggle models instances versions download google/gemma-4/transformers/gemma-4-e2b-it/1 -p $MD --untar 2>&1 | tail -2
MD=$(dirname "$(find $MD -name config.json | head -1)")
[ -f /mnt/swapq ] || { sudo fallocate -l 28G /mnt/swapq && sudo chmod 600 /mnt/swapq && sudo mkswap /mnt/swapq >/dev/null && sudo swapon /mnt/swapq; }
( while sleep 120; do echo "[tick $(date -u +%H:%M)] $(free -m | awk '/Mem/{print "mem "$3} /Swap/{print "swap "$3}' | tr '\n' ' ')"; done ) &
python3.12 -m venv /mnt/q/vh && /mnt/q/vh/bin/pip install -q --extra-index-url https://download.pytorch.org/whl/cpu "qai-hub-models==0.68.0" 2>&1 | tail -1
/mnt/q/vh/bin/pip install -q --extra-index-url https://download.pytorch.org/whl/cpu "transformers>=5.10,<5.11" "aimet-onnx==2.28.0" accelerate==1.12.0 \
  sentencepiece==0.2.1 onnx==1.18.0 onnxscript==0.7.0 onnx-ir==0.2.1 torch==2.10.0 torchvision==0.25.0 onnxruntime==1.31.0 psutil datasets \
  safetensors opencv-python-headless peft pyyaml 2>&1 | grep -viE "notice|resolver|requires|incompatible" | tail -2
step graphs /mnt/q/vh/bin/python -u "$H/trunk_lora.py" "$MD" "$W" "$LAY" "$SEQ" "$CTX" || exit 1
grep -E "^IO|^attach" "$W/graphs.log" | cut -c1-2500
export QAIRT_SDK_ROOT="$S" QNN_SDK_ROOT="$S" PYTHONPATH="$S/lib/python:${PYTHONPATH:-}" LD_LIBRARY_PATH="$S/lib/x86_64-linux-clang:${LD_LIBRARY_PATH:-}"
B=$S/bin/x86_64-linux-clang; QM=${QMODE:-none}
step creator python3.12 "$B/qairt-lora-model-creator" --lora_config "$W/lora.yaml" --output_dir "$W/creator" --quant_updatable_mode "$QM" || exit 1
# the creator adds the LoRA alpha input(s): feed 1.0 for calibration (run 47916571776: 19 graph inputs, 18 in the list)
python3.12 - "$W" <<'PY'
import sys, onnx, numpy as np
W = sys.argv[1]; g = onnx.load(f"{W}/creator/base_model.onnx", load_external_data=False).graph
lines = open(f"{W}/input_list.txt").read().split("\n"); have = {t.split(":=")[0] for t in lines[0].split()}
extra = [(i.name, [d.dim_value or 1 for d in i.type.tensor_type.shape.dim]) for i in g.input if i.name not in have]
print("extra inputs:", extra)
for name, shp in extra:
    np.ones(shp, np.float32).tofile(f"{W}/calib/{name}.raw")
    lines = [l + f" {name}:={W}/calib/{name}.raw" if l.strip() else l for l in lines]
open(f"{W}/input_list.txt", "w").write("\n".join(lines))
PY
step convert python3.12 "$B/qairt-converter" --input_network "$W/creator/base_model.onnx" --output_path "$W/base.dlc" --lora_weight_list "$W/creator/lora_tensor_names.txt" --quant_updatable_mode "$QM" || exit 1
step quantize python3.12 "$B/qairt-quantizer" --input_dlc "$W/base.dlc" --output_dlc "$W/base_q.dlc" --input_list "$W/input_list.txt" --act_bitwidth 16 --weights_bitwidth 8 || exit 1
# the importer needs per-use-case encodings (quant_overrides = AIMET, run 47921587541); QMODE=none: adapters = weights only
# cbg rejects the creator's int64 *_indices tensors (run 47926529873): copy with int64 -> int32
/mnt/q/vh/bin/python "$H/fix_adapters.py" --layout keep "$W"/creator/{worker,retry,judge,plan}.safetensors
head -5 "$W/creator/lora_tensor_names.txt"
{ echo "use_case:"; for r in worker retry judge plan; do printf -- "- name: %s\n  graph: base\n  weights: %s\n  weights_only: true\n" "$r" "$W/creator/${r}_i32.safetensors"; done; } > "$W/adapters.yaml"
sed -n '90,140p' "$S/examples/Genie/Genie/src/qualla/engine-state/LoraConfig.cpp" | cut -c1-200
printf '{"devices":[{"soc_model":69,"dsp_arch":"v79"}]}' > "$W/htp.json"
printf '{"backend_extensions":{"shared_library_path":"%s","config_file_path":"%s"}}' "$S/lib/x86_64-linux-clang/libQnnHtpNetRunExtensions.so" "$W/htp.json" > "$W/be.json"
for LY in hwio keep iohw; do [ $LY = keep ] || /mnt/q/vh/bin/python "$H/fix_adapters.py" --layout $LY "$W"/creator/{worker,retry,judge,plan}.safetensors > /dev/null
step context_$LY "$B/qnn-context-binary-generator" --dlc_path "$W/base_q.dlc" --backend "$S/lib/x86_64-linux-clang/libQnnHtp.so" --model "$S/lib/x86_64-linux-clang/libQnnModelDlc.so" --binary_file base --output_dir "$W/bin" --config_file "$W/be.json" --adapter_weight_config "$W/adapters.yaml" && { echo "adapter layout: $LY"; break; }; done
ls "$W"/bin/*_worker* >/dev/null 2>&1 || \
  step context_noadapter "$B/qnn-context-binary-generator" --dlc_path "$W/base_q.dlc" --backend "$S/lib/x86_64-linux-clang/libQnnHtp.so" --model "$S/lib/x86_64-linux-clang/libQnnModelDlc.so" --binary_file base --output_dir "$W/bin" --config_file "$W/be.json" || exit 1
step utility "$B/qnn-context-binary-utility" --context_binary "$W/bin/base.bin" --json_file "$W/bin/base.json" || true
ls -la "$W/bin" 2>/dev/null; python3 -c "import json,sys;d=json.load(open('$W/bin/base.json'));print(json.dumps(d)[:3000])" 2>/dev/null
A=(); for r in worker retry judge plan; do f=$(ls "$W"/bin/*"_${r}_"* "$W"/bin/*"_${r}."* 2>/dev/null | head -1); [ -n "$f" ] && A+=("$r=$f"); done; echo "adapter bins: ${A[*]:-none}"
step bundle /mnt/q/vh/bin/python -u "$H/genie_bundle.py" "$W" "$O" "$MD" "$LAY" "$CTX" "$W/bin/base.bin" lora_alpha "${A[@]}" || true
TL=40; tail -20 "$W/bundle.log"; du -sh "$O"
