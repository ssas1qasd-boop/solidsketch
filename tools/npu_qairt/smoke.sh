#!/usr/bin/env bash
# QAIRT LoRA build path step 2a: the toolchain smoke (smoke_export.py) through every QAIRT step; each step's rc and the
# last lines go to <out>/smoke.md, so one run shows how far the chain gets. Env: QAIRT_SDK (sdk.sh root), MODEL_DIR
# (config.json of gemma-4-e2b-it; downloaded from Kaggle when empty).
set -uo pipefail
O=${1:-build/npu_qairt}; S=${QAIRT_SDK:?}; W=/mnt/q/smoke_work;   # big graphs stay off the artifact (run 47871353868 upload stalled)
 mkdir -p "$W"; M=$O/smoke.md; : > "$M"
log() { echo "$*" | tee -a "$M"; }
step() { local name=$1; shift; log "## $name"; "$@" > "$W/$name.log" 2>&1; local rc=$?; log "rc=$rc"; tail -25 "$W/$name.log" | sed 's/^/    /' | tee -a "$M"; return $rc; }
MD=${MODEL_DIR:-}
if [ -z "$MD" ]; then MD=/mnt/q/gemma; mkdir -p "$MD"
  [ -f "$MD/.done" ] || { kaggle models instances versions download google/gemma-4/transformers/gemma-4-e2b-it/1 -p "$MD" --untar 2>&1 | tail -3 | tee -a "$M"; [ -n "$(find "$MD" -name config.json)" ] && touch "$MD/.done"; }
  MD=$(dirname "$(find "$MD" -name config.json | head -1)"); fi
log "model config: $MD"; [ -f "$MD/config.json" ] || { log "PROBLEM: no gemma-4-e2b-it config.json (Kaggle download)"; exit 1; }
export QAIRT_SDK_ROOT="$S" QNN_SDK_ROOT="$S" PYTHONPATH="$S/lib/python:${PYTHONPATH:-}" LD_LIBRARY_PATH="$S/lib/x86_64-linux-clang:${LD_LIBRARY_PATH:-}"
B=$S/bin/x86_64-linux-clang
step lora_inputs ${PY_EXPORT:-python3.12} tools/npu_qairt/smoke_lora.py "$MD" "$W" --layers "${SMOKE_LAYERS:-2}" || exit 1
grep -E "attach points|base nodes" "$W/lora_inputs.log" | cut -c1-600 | tee -a "$M"
step creator python3.12 "$B/qairt-lora-model-creator" --lora_config "$W/lora.yaml" --output_dir "$W/creator" || exit 1
ls -la "$W/creator" | tee -a "$M"
LW=$(ls "$W"/creator/*lora_tensor_names*.txt 2>/dev/null | head -1)
step convert python3.12 "$B/qairt-converter" --input_network "$W/creator/base_model.onnx" --output_path "$W/base.dlc" --lora_weight_list "$LW" --quant_updatable_mode adapter_only || exit 1
step quantize python3.12 "$B/qairt-quantizer" --input_dlc "$W/base.dlc" --output_dlc "$W/base_q.dlc" --input_list "$W/input_list.txt" --act_bitwidth 16 --weights_bitwidth 8 || exit 1
step importer_help python3.12 "$B/qairt-lora-importer" --help || true
step cbg_help "$B/qnn-context-binary-generator" --help || true
exit 0
step export ${PY_EXPORT:-python3.12} tools/npu_qairt/smoke_export.py "$MD" "$W" --layers "${SMOKE_LAYERS:-2}" || exit 1
step convert python3.10 "$B/qairt-converter" --input_network "$W/model.onnx" --output_path "$W/base.dlc" --lora_weight_list "$W/lora_weights.txt" || exit 1
step quantize python3.10 "$B/qairt-quantizer" --input_dlc "$W/base.dlc" --output_dlc "$W/base_q.dlc" --input_list "$W/input_list.txt" --act_bitwidth 16 --weights_bitwidth 8 || exit 1
step context "$B/qnn-context-binary-generator" --dlc_path "$W/base_q.dlc" --backend "$S/lib/x86_64-linux-clang/libQnnHtp.so" --model "$S/lib/x86_64-linux-clang/libQnnModelDlc.so" --binary_file base --output_dir "$W/bin" || true
step utility "$B/qnn-context-binary-utility" --context_binary "$W/bin/base.bin" --json_file "$W/bin/base.json" || true
ls -la "$W" "$W/bin" 2>/dev/null | tee -a "$M"
