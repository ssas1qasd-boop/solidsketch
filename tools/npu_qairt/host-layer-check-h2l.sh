#!/usr/bin/env bash
# plan=qairt-host-layer-check-h2l (owner 2026-12-14 01:50 "شغلها"): path 2 (h2loop) per-tensor compare on Qualcomm's x86 HTP
# simulator (SM8750/v79), no QDC minutes. Same as path 1's host-layer-check: first half of the graph, quantized with the h2l
# calibration (training rows, H2_ROWS/TL_NCAL as the build), its data-derived io_overrides and min-max; first diverging tensor.
H=$(cd "$(dirname "$0")" && pwd)
QC_CUT=${QC_CUT:-0.5} QC_NCAL=${QC_NCAL:-32} QC_IO=/mnt/q/qc/g/io_overrides.json QC_GRAPHS="$H/h2l_graphs.py" QC_ART=qairt-npu-h2l-ar128 \
  QC_FLOAT_ONLY=1 QC_HOST_LAYERS=1 exec bash "$H/quant-check.sh" "$@"
