#!/usr/bin/env bash
# plan=qairt-aihub-qdq-ctx: ctx bin + Genie Check 4 + bundle from the latest qairt-aihub-qdq-ar128 / -ar1 artifacts
S2_NOLORA=1 S2_PHASE=ctx S2_AP=qairt-aihub-qdq exec bash "$(dirname "$0")/npu-stage2.sh" "$@"
