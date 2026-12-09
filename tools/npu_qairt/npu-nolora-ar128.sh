#!/usr/bin/env bash
# plan=qairt-npu-nolora-ar128: npu-stage2.sh in no-LoRA mode (owner 2026-12-09): graphs with no LoRA ops, ctx bin without adapters
S2_NOLORA=1 S2_SEQS=128 S2_PHASE=dlc exec bash "$(dirname "$0")/npu-stage2.sh" "$@"
