#!/usr/bin/env bash
# plan=qairt-npu-stage2-ctx: weight-shared SM8750 ctx bin + adapters + bundle from the -ar128 / -ar1 artifacts
S2_PHASE=ctx exec bash "$(dirname "$0")/npu-stage2.sh" "$@"
