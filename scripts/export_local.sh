#!/usr/bin/env bash
# Owner 2026-12-05: the CPU .litertlm export on the owner's own PC (WSL2 Ubuntu; litert-torch/tensorflow are Linux tools).
# Same pinned set as .github/workflows/train.yml (train-export*), then tools/train/export.sh. Needs >= 32 GB RAM+swap
# (a 30 GB Kaggle kernel was killed) and about 40 GB free disk. KAGGLE_API_TOKEN must be set in the shell (never in a file).
# Usage (from the project folder inside WSL): bash scripts/export_local.sh <kaggle-user> [base|trained]
set -euo pipefail
cd "$(dirname "$0")/.."
[ -n "${KAGGLE_API_TOKEN:-}" ] || { echo "set KAGGLE_API_TOKEN in this shell first"; exit 1; }
mem=$(awk '/MemTotal|SwapTotal/ {s+=$2} END {print int(s/1048576)}' /proc/meminfo)
[ "$mem" -ge 32 ] || echo "WARNING: RAM+swap is ${mem} GB; the export needed more than 30 GB on Kaggle (add swap in .wslconfig)"
V=${SS_VENV:-$HOME/ss-export-venv}
if [ ! -f "$V/.done" ]; then
  rm -rf "${V:?}"; python3.12 -m venv "$V"
  "$V/bin/pip" install -q 'torch==2.13.0' torchvision --index-url https://download.pytorch.org/whl/cpu
  # jax 0.12 emits stablehlo.fma (not in the converter's VHLO 1.19.0); builder 0.18.1 still has TfLiteModelType
  "$V/bin/pip" install -q 'transformers==5.16.1' litert-torch litert-lm tensorflow-cpu safetensors kaggle 'jax==0.11.2' 'jaxlib==0.11.2'
  "$V/bin/pip" install -q --no-deps 'litert-lm-builder==0.18.1'
  date > "$V/.done"
fi
PATH="$V/bin:$PATH" bash tools/train/export.sh "$1" "${2:-base}"
