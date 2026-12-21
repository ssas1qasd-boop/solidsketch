#!/usr/bin/env bash
# plan qairt-lora4s6-ctx: ctx bin of the qairt-lora4s6-ar128 / -ar1 DLCs with the 4 role adapters. APK: plan apk-model-genie-<this run id>-qairt-lora4s6-ctx on ref genie-diag.
S2_STRICT=1 S2_PHASE=ctx S2_AP=qairt-lora4s6 exec bash "$(cd "$(dirname "$0")" && pwd)/npu-stage2.sh" "$@"
