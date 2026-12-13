#!/usr/bin/env bash
# plan=qairt-npu-h2l-ar128 (path 2, owner 2026-12-13 10:50 UTC): AR-128 DLC of the no-LoRA graph (stage 2 adapter merged), calibrated
# the h2loop way (h2l_graphs.py: real chat decode data from training rows, finite mask, data-derived shared I/O, min-max a16w8 per-channel)
S2_NOLORA=1 S2_SEQS=128 S2_PHASE=dlc S2_AP=qairt-npu-h2l S2_GRAPHS="$(dirname "$0")/h2l_graphs.py" S2_MINMAX=1 H2_REF=1 exec bash "$(dirname "$0")/npu-stage2.sh" "$@"
