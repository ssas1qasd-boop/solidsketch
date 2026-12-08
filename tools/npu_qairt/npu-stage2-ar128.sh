#!/usr/bin/env bash
# plan=qairt-npu-stage2-ar128: split half of npu-stage2.sh (6 h limit): AR-128 graphs -> quantized DLC + role safetensors
S2_SEQS=128 S2_PHASE=dlc exec bash "$(dirname "$0")/npu-stage2.sh" "$@"
