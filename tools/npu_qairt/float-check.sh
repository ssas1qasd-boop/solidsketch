#!/usr/bin/env bash
# plan=qairt-float-check (owner 2026-12-12 13:44 UTC "ابدأ الخطوة 1"): the exported float graph alone (onnxruntime) on one training row:
# sane next-token accuracy => export is fine and the word salad comes from quantization.
QC_FLOAT_ONLY=1 exec bash "$(dirname "$0")/quant-check.sh" "$@"
