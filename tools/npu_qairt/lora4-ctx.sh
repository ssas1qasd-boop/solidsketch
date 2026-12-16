#!/usr/bin/env bash
# plan qairt-lora4-ctx (owner 2026-12-16 07:04 "اختياري رقم ١"): ctx bin of the qairt-lora4-ar128 / -ar1 DLCs with the 4 role adapter
# sections (worker retry judge plan) + Genie Check 4 + bundle with the lora block. No fallback to a ctx without adapters.
# APK: plan apk-model-genie-<this run id>-qairt-lora4-ctx on ref genie-diag.
S2_STRICT=1 S2_PHASE=ctx S2_AP=qairt-lora4 exec bash "$(cd "$(dirname "$0")" && pwd)/npu-stage2.sh" "$@"
