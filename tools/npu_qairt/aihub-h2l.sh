#!/usr/bin/env bash
# plan=qairt-aihub-h2l (owner 2026-12-14 01:13 "جرب", 01:29 "يضغط بالطريقة الجديدة مش عاوزين نخسر وقت"): build the float no-LoRA
# AR-128 graph + h2loop calibration (training rows only) exactly as npu-h2l-ar128.sh does, then hand it to Qualcomm AI Hub's
# quantize job (w8/a16). AH_JOB=<id> -> only print that job's status. Token: secret AIHUB_TOKEN (never printed).
set -uo pipefail
O=${1:-out}; H=$(cd "$(dirname "$0")" && pwd); W=/mnt/q/ah; mkdir -p "$W" "$O"
step() { local n=$1; shift; echo "## $n $(date -u +%H:%M)"; "$@" > "$W/$n.log" 2>&1; local rc=$?; echo "rc=$rc $(date -u +%H:%M)"; tail -${TL:-15} "$W/$n.log" | cut -c1-400 | sed 's/^/    /'; cp "$W/$n.log" "$O/" 2>/dev/null; return $rc; }
[ -n "${AIHUB_TOKEN:-}" ] || { echo "PROBLEM: secret AIHUB_TOKEN is empty in this run"; exit 1; }
python3.12 -m pip install -q qai-hub 2>&1 | tail -1
qai-hub configure --api_token "$AIHUB_TOKEN" > /dev/null 2>&1 || { echo "PROBLEM: qai-hub configure failed"; exit 1; }
python3.12 - <<'PY' || { echo "PROBLEM: AI Hub check failed (see the line above)"; exit 1; }
import os, sys, traceback
t = os.environ.get("AIHUB_TOKEN", "")
try:
    import qai_hub as h
    print("qai-hub", getattr(h, "__version__", "?"), "devices", len(h.get_devices()))
except Exception as e:
    msg = (type(e).__name__ + ": " + str(e)).replace(t, "***") if t else str(e)
    print("AI Hub error:", msg[:400]); sys.exit(1)
PY
echo "AI Hub token OK"
if [ -n "${AH_JOB:-}" ]; then python3.12 "$H/aihub_h2l.py" status "$AH_JOB"; exit $?; fi
SWAP_G=${SWAP_G:-32} . "$H/venv.sh"; echo "model: $MD"; df -h / /mnt | tail -2
if [ -n "${NPU_KERNELS:-}" ]; then . "$H/adapters.sh"; else
AD=/mnt/q/s2ad; [ -f "$AD/adapter_model.safetensors" ] || kaggle datasets download -d "$KU/solidsketch-lora-z-final" -p "$AD" --unzip 2>&1 | tail -1
AD=$(dirname "$(find "$AD" -name adapter_model.safetensors | head -1)"); fi
CD=/mnt/q/s2cal; [ -n "$(find "$CD" -name train.jsonl 2>/dev/null)" ] || kaggle datasets download -d "$KU/solidsketch-ai-train-z2c" -p "$CD" --unzip 2>&1 | tail -1
CF=$(find "$CD" -name train.jsonl | head -1); echo "calibration from: $CF (training rows only)"
TL_NOLORA=1 TL_ADAPTERS="worker=$AD" TL_CALIB="$CF" step graphs /mnt/q/vh/bin/python -u "$H/h2l_graphs.py" "$MD" "$W/g" 35 128 8192 || exit 1
ls -la "$W/g/nolora"; df -h / /mnt | tail -2
/mnt/q/vh/bin/python -m pip install -q qai-hub 2>&1 | tail -1
TL=40 step submit /mnt/q/vh/bin/python -u "$H/aihub_h2l.py" submit "$W/g" "$O"
