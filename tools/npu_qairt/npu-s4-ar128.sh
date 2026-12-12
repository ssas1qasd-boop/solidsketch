#!/usr/bin/env bash
# plan=qairt-npu-s4-ar128 (owner 2026-12-12): the stage 4 model for the NPU, same no-LoRA build as qairt-npu-nolora-* (stage 4's
# adapter from Kaggle kernel solidsketch-lora-s4 merged into the base, shared I/O encodings, Genie Check 4 gate); artifacts qairt-npu-s4-*
S2_TAG=s4 S2_ADAPTER_KERNEL=solidsketch-lora-s4 S2_NOLORA=1 S2_SEQS=128 S2_PHASE=dlc exec bash "$(dirname "$0")/npu-stage2.sh" "$@"
