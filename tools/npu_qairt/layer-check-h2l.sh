#!/usr/bin/env bash
# plan=qairt-layer-check-h2l (path 2, owner 2026-12-14 01:04 UTC "ابدأ"): the h2loop AR-128 DLC (artifact qairt-npu-h2l-ar128, run 49101539427)
# dumped per tensor on the QDC SM8750 vs the same float graph (h2l_graphs.py, stage-2 LoRA merged) on onnxruntime, first 128 tokens of
# one training row. Prints the first tensor that diverges. Device time: one plain run + one --debug run.
H=$(cd "$(dirname "$0")" && pwd)
QDC_TARGET=${QDC_TARGET:-sa1109433.sa.svc.cluster.local:5037} QC_ART=qairt-npu-h2l-ar128 QC_GRAPHS="$H/h2l_graphs.py" QC_DIR=/data/local/tmp/ss_h2l_lc H2_ROWS=1 \
  exec bash "$H/layer-check.sh" "$@"
