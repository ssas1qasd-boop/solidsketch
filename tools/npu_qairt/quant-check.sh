#!/usr/bin/env bash
# plan=qairt-quant-check (owner 2026-12-12 12:12 UTC "شغله"): is the quantized AR-128 graph that went into the phone ctx bin
# (artifact qairt-npu-nolora-ar128, run 48801406616, w8/a16 + io_overrides) still the same model? Same training row 0 through
# the float graph (fresh nolora export -> converter, no quantizer) and through that quantized DLC, both with qnn-net-run on x86;
# quant_check.py compares top-1, cosine and next-token accuracy. Bad quantized + good float -> the build; both good -> Genie on the phone.
set -uo pipefail
O=${1:-out}; S=${QAIRT_SDK:?}; H=$(cd "$(dirname "$0")" && pwd); W=/mnt/q/qc; mkdir -p "$W" "$O"; G=ar128_cl8192
step() { local n=$1; shift; echo "## $n $(date -u +%H:%M)"; "$@" > "$W/$n.log" 2>&1; local rc=$?; echo "rc=$rc $(date -u +%H:%M)"; tail -${TL:-15} "$W/$n.log" | cut -c1-400 | sed 's/^/    /'; cp "$W/$n.log" "$O/" 2>/dev/null; return $rc; }
python3.12 "$H/tests/test_quant_check.py" || exit 1
SWAP_G=${SWAP_G:-32} . "$H/venv.sh"; echo "model: $MD"; df -h / | tail -1
AD=/mnt/q/s2ad; [ -f "$AD/adapter_model.safetensors" ] || kaggle datasets download -d "$KU/solidsketch-lora-z-final" -p "$AD" --unzip 2>&1 | tail -1
AD=$(dirname "$(find "$AD" -name adapter_model.safetensors | head -1)")
CD=/mnt/q/s2cal; [ -n "$(find "$CD" -name train.jsonl 2>/dev/null)" ] || kaggle datasets download -d "$KU/solidsketch-ai-train-z2c" -p "$CD" --unzip 2>&1 | tail -1
CF=$(find "$CD" -name train.jsonl | head -1); echo "row from: $CF (training rows only)"
export QAIRT_SDK_ROOT="$S" QNN_SDK_ROOT="$S" PYTHONPATH="$S/lib/python:${PYTHONPATH:-}" LD_LIBRARY_PATH="$S/lib/x86_64-linux-clang:${LD_LIBRARY_PATH:-}"
B=$S/bin/x86_64-linux-clang; L=$S/lib/x86_64-linux-clang
A=$(gh api "repos/$GITHUB_REPOSITORY/actions/artifacts?name=qairt-npu-nolora-ar128&per_page=1" -q '.artifacts[0].workflow_run.id'); echo "quantized DLC from run $A"
gh run download "$A" -R "$GITHUB_REPOSITORY" -n qairt-npu-nolora-ar128 -D "$W/dl" || exit 1; ls -la "$W/dl"
TL_NOLORA=1 TL_ADAPTERS="worker=$AD" TL_CALIB="$CF" TL_NCAL=1 step graphs /mnt/q/vh/bin/python -u "$H/trunk_lora.py" "$MD" "$W/g" 35 128 8192 || exit 1
head -1 "$W/g/input_list.txt" > "$W/one.txt"; tr ' ' '\n' < "$W/one.txt" | head -5
[ "${QC_FLOAT_ONLY:-0}" = 1 ] || step convert_float python3.12 "$B/qairt-converter" --input_network "$W/g/nolora/nolora.onnx" --output_path "$W/float.dlc" --quantization_overrides "$H/io_overrides.json" || exit 1
df -h / | tail -1
run() { local n=$1 dlc=$2 be=$3; TL=8 step "run_$n" timeout ${QC_T:-5400} "$B/qnn-net-run" --backend "$L/$be" --model "$L/libQnnModelDlc.so" --dlc_path "$dlc" --input_list "$W/one.txt" --output_dir "$W/r_$n"; }
# run 48973028073: the float DLC does not compose on the QNN CPU backend (Reshape validation) -> float reference with onnxruntime
if [ "${QC_FLOAT_ONLY:-0}" != 1 ]; then
QD="$W/dl/${G}_q.dlc"; QR=""
for be in libQnnCpu.so libQnnHtp.so; do run "q_${be%.so}" "$QD" "$be" && QR=$(find "$W/r_q_${be%.so}" -name "*.raw" -size +900k | head -1); [ -n "$QR" ] && { echo "quantized ran on $be: $QR"; ls -la "$(dirname "$QR")" | head; break; }; done
[ -n "$QR" ] || { echo "PROBLEM: the quantized DLC ran on neither x86 backend"; exit 1; }
fi
rm -f "$W/float.dlc"
FR="$W/float_logits.raw"; step float_ort /mnt/q/vh/bin/python -u "$H/quant_check.py" ort "$W/g/nolora/nolora.onnx" "$W/one.txt" "$FR" || exit 1
[ -n "${QR:-}" ] || QR=$FR   # float-only (owner 13:44 step 1): float judged alone against the row
/mnt/q/vh/bin/python "$H/quant_check.py" "$MD" "$CF" "$FR" "$QR" 2>&1 | tee "$O/quant_check.txt"
