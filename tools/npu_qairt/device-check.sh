#!/usr/bin/env bash
# plan=qairt-device-check (owner 2026-12-12 14:47 UTC "ابدأ بسرعة", step 2 test on QDC): same training row through the float
# graph (onnxruntime) and through the phone's quantized AR-128 graph on the real SM8750 (qnn-net-run, HTP). Bad device logits = quantization;
# good device logits = the Genie input path (LUTs/config) on the phone.
QC_FLOAT_ONLY=1 QC_DEVICE=1 exec bash "$(dirname "$0")/quant-check.sh" "$@"
