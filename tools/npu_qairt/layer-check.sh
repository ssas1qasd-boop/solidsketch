#!/usr/bin/env bash
# plan=qairt-layer-check (owner 2026-12-12 15:35 UTC "ابدأ لسرعة"): per-tensor dump of the phone's quantized AR-128 on the QDC SM8750 vs float ONNX intermediates; prints the first diverging tensor.
QC_FLOAT_ONLY=1 QC_DEVICE=1 QC_LAYERS=1 exec bash "$(dirname "$0")/quant-check.sh" "$@"
