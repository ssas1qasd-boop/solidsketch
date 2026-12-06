#!/usr/bin/env bash
# Owner 2026-12-06 04:43: pushes the Kaggle TPU v5e-8 export kernel (tools/train/kernel/export_tpu.py; host RAM/CPU only,
# never training or evals) for one model: the stage kernel's output, the base model and the training datasets mounted,
# tools/train/{export.sh,export,npu} at this commit embedded. GitHub pulls its output (plan=train-tpu-pull-*).
# Usage: bash tools/train/push_export_tpu.sh <user> <trained|final|grpo|base> [npu]
set -euo pipefail
cd "$(dirname "$0")/../.."
U=$1; W=$2; T=${3:-}; [ "$T" = cpu ] && T=""
case "$W" in trained) F=solidsketch-lora-f;; final) F=solidsketch-lora-z;; grpo) F=solidsketch-lora-g;; base) F="";; *) echo "PROBLEM: which = $W"; exit 1;; esac
KN=solidsketch-export-tpu-$W${T:+-$T}; K=build/kaggle/kernel-$KN; rm -rf "${K:?}"; mkdir -p "$K"
tar --exclude='__pycache__' -czf - tools/train/export.sh tools/train/export tools/train/npu | base64 -w0 > "$K.b64"
python3 - "$K/export_tpu.py" "$W" "$T" "$F" "$K.b64" <<'PY'
import sys
out, w, t, f, bf = sys.argv[1:]; b = open(bf).read().strip()
s = open("tools/train/kernel/export_tpu.py").read()
for k, v in (("WHICH", w), ("TARGET", t), ("STAGE_KERNEL", f), ("BUNDLE", b)):
    old = next(l for l in s.splitlines() if l.startswith(k + " = "))
    s = s.replace(old, '%s = "%s"' % (k, v), 1)
open(out, "w").write(s)
PY
rm -f "$K.b64"
grep -q "^WHICH = \"$W\"$" "$K/export_tpu.py" && grep -q "^TARGET = \"$T\"$" "$K/export_tpu.py" && grep -q '^BUNDLE = "H4s' "$K/export_tpu.py" \
  || { echo "PROBLEM: kernel parameters not set"; exit 1; }
KS=""; [ -z "$F" ] || KS="\"$U/$F\""
cat > "$K/kernel-metadata.json" <<JSON
{"id":"$U/$KN","title":"$KN","code_file":"export_tpu.py","language":"python","kernel_type":"script",
 "is_private":true,"enable_gpu":false,"enable_tpu":true,"enable_internet":true,"machine_shape":"TpuV5E8",
 "dataset_sources":["$U/solidsketch-ai-train","$U/solidsketch-ai-train-v2","$U/solidsketch-ai-train-z2c"],
 "model_sources":["google/gemma-4/transformers/gemma-4-e2b-it/1"],"competition_sources":[],"kernel_sources":[$KS]}
JSON
kaggle kernels push -p "$K" --accelerator TpuV5E8 2>&1 | tail -3 | tee push.txt
