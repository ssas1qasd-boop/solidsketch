#!/usr/bin/env bash
# plan=qairt-npu-h2l-ctx (path 2): ctx bin + Genie Check 4 + bundle from the latest qairt-npu-h2l-ar128 / -ar1 artifacts
S2_NOLORA=1 S2_PHASE=ctx S2_AP=qairt-npu-h2l exec bash "$(dirname "$0")/npu-stage2.sh" "$@"
