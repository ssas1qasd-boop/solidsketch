#!/usr/bin/env bash
# plan=qairt-host-layer-check (owner 2026-12-13 10:50 "شغل عامل يعمل ١"): the latest quantized AR-128 (QNN RMSNorm + per-channel)
# on Qualcomm's x86 HTP simulator with per-tensor dumps, compared with the float ONNX; prints the first diverging tensor. No QDC.
QC_CUT=${QC_CUT:-0.12} QC_NCAL=${QC_NCAL:-32} QC_FLOAT_ONLY=1 QC_HOST_LAYERS=1 exec bash "$(dirname "$0")/quant-check.sh" "$@"
