#!/usr/bin/env bash
# path 2, AI Hub model (owner 2026-12-14 03:10 "نزل موديل ال Ai hub و اعمل المقارنة و ابني ال genie و لو طلع سليم اختبره كوالكم",
# 03:11 "احفظ ملف الموديل برابط"): fetch AI Hub quantize job j57qljj9p's QDQ ONNX, save it to a PRIVATE Kaggle dataset (AQ_SAVE=1),
# turn its ranges into an overrides JSON (aihub_qdq.py), then with the same float h2l graph:
#   AQ_SEQ=128: simulator per-tensor compare of the first half (quant-check.sh host path) + full AR-128 quantized DLC
#   AQ_SEQ=1:   full AR-1 quantized DLC with the same AI Hub ranges (Genie needs both graphs with the same I/O encodings)
# The DLC goes to $O (artifact = plan name, read by npu-stage2.sh ctx phase with S2_AP=qairt-aihub-qdq).
set -uo pipefail
O=${1:-out}; S=${QAIRT_SDK:?}; H=$(cd "$(dirname "$0")" && pwd); SEQ=${AQ_SEQ:?}; J=${AQ_JOB:-j57qljj9p}; CTX=8192; G=ar${SEQ}_cl${CTX}
W=/mnt/q/aq; mkdir -p "$W" "$O"; GD=$([ "$SEQ" = 128 ] && echo /mnt/q/qc/g || echo "$W/g")
step() { local n=$1; shift; echo "## $n $(date -u +%H:%M)"; "$@" > "$W/$n.log" 2>&1; local rc=$?; echo "rc=$rc $(date -u +%H:%M)"; tail -${TL:-15} "$W/$n.log" | cut -c1-400 | sed 's/^/    /'; cp "$W/$n.log" "$O/" 2>/dev/null; return $rc; }
[ -n "${AIHUB_TOKEN:-}" ] || { echo "PROBLEM: secret AIHUB_TOKEN is empty in this run"; exit 1; }
SWAP_G=${SWAP_G:-32} . "$H/venv.sh"; echo "model: $MD"; df -h / /mnt | tail -2
/mnt/q/vh/bin/python -m pip install -q qai-hub 2>&1 | tail -1
/mnt/q/vh/bin/qai-hub configure --api_token "$AIHUB_TOKEN" > /dev/null 2>&1 || { echo "PROBLEM: qai-hub configure failed"; exit 1; }
P=/mnt/q/vh/bin/python
step fetch $P -u "$H/aihub_qdq.py" fetch "$J" "$W/m" || exit 1
QO=$(cat "$W/m/onnx_path.txt"); step enc $P -u "$H/aihub_qdq.py" enc "$QO" "$W/aihub_enc.json" || exit 1
SP=""; if [ "${AQ_SAVE:-0}" = 1 ]; then   # private Kaggle dataset (no --public) in the owner's Kaggle account
  DS="$KU/${AQ_DS:-solidsketch-h2l-aihub-w8a16}"; DD=$(dirname "$QO"); cp "$W/aihub_enc.json" "$DD/"
  printf '{"title":"%s","id":"%s","licenses":[{"name":"other"}]}' "${DS#*/}" "$DS" > "$DD/dataset-metadata.json"
  ( echo "save start $(date -u +%H:%M)"; if kaggle datasets status "$DS" > /dev/null 2>&1; then kaggle datasets version -p "$DD" -m "AI Hub job $J" -r zip
    else kaggle datasets create -p "$DD" -r zip; fi; echo "save rc=$? $(date -u +%H:%M)"; kaggle datasets status "$DS" ) > "$W/save.log" 2>&1 & SP=$!
  echo "saving to PRIVATE Kaggle dataset https://www.kaggle.com/datasets/$DS (background, pid $SP)"
fi
if [ -n "${NPU_KERNELS:-}" ]; then . "$H/adapters.sh"; else
AD=/mnt/q/s2ad; [ -f "$AD/adapter_model.safetensors" ] || kaggle datasets download -d "$KU/solidsketch-lora-z-final" -p "$AD" --unzip 2>&1 | tail -1
AD=$(dirname "$(find "$AD" -name adapter_model.safetensors | head -1)"); fi
CD=/mnt/q/s2cal; [ -n "$(find "$CD" -name train.jsonl 2>/dev/null)" ] || kaggle datasets download -d "$KU/solidsketch-ai-train-z2c" -p "$CD" --unzip 2>&1 | tail -1
CF=$(find "$CD" -name train.jsonl | head -1); echo "calibration from: $CF (training rows only)"
TL_NOLORA=1 TL_ADAPTERS="worker=$AD" TL_CALIB="$CF" TL_NCAL=${AQ_NCAL:-32} step graphs $P -u "$H/h2l_graphs.py" "$MD" "$GD" 35 "$SEQ" "$CTX" || exit 1
TL=3 step merge $P -u "$H/aihub_qdq.py" merge "$W/aihub_enc.json" "$GD/io_overrides.json" "$GD/nolora/nolora.onnx" "$W/ov.json" || exit 1
if [ -n "$SP" ]; then wait "$SP"; echo "## save $(date -u +%H:%M)"; sed 's/^/    /' "$W/save.log" | grep -v "^\s*$" | tail -6; fi
rm -rf "$W/m"; df -h / /mnt | tail -2
export QAIRT_SDK_ROOT="$S" QNN_SDK_ROOT="$S" PYTHONPATH="$S/lib/python:${PYTHONPATH:-}" LD_LIBRARY_PATH="$S/lib/x86_64-linux-clang:${LD_LIBRARY_PATH:-}"; B=$S/bin/x86_64-linux-clang
if [ "$SEQ" = 128 ]; then   # same method as run 49195363404 (first half on the x86 v79 simulator vs float), only the ranges differ
  echo "## simulator compare $(date -u +%H:%M)"
  QC_ART=none QC_SKIP_GRAPHS=1 QC_CUT=${QC_CUT:-0.5} QC_NCAL=32 QC_IO="$W/ov.json" QC_GRAPHS="$H/h2l_graphs.py" QC_FLOAT_ONLY=1 QC_HOST_LAYERS=1 \
    bash "$H/quant-check.sh" "$O/sim" 2>&1 | grep -aE "^## |^rc=|FIRST_BAD|COMPARED|matched|PROBLEM|disk guard|cut:" | cut -c1-300
  rm -rf /mnt/q/qc/dbg /mnt/q/qc/cut*.dlc; df -h / /mnt | tail -1
fi
step convert python3.12 "$B/qairt-converter" --input_network "$GD/nolora/nolora.onnx" --output_path "$W/$G.dlc" --quantization_overrides "$W/ov.json" || exit 1
grep -ciE "override|encoding" "$W/convert.log" || true
step quantize python3.12 "$B/qairt-quantizer" --input_dlc "$W/$G.dlc" --output_dlc "$O/${G}_q.dlc" --input_list "$GD/input_list.txt" --act_bitwidth 16 --weights_bitwidth 8 --use_per_channel_quantization || exit 1
rm -f "$W/$G.dlc"; cp "$W/ov.json" "$O/aihub_overrides_ar$SEQ.json"; ls -la "$O"
