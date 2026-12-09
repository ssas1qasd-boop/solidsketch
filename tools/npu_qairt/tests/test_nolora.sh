#!/usr/bin/env bash
# no-LoRA build wiring (owner 2026-12-09): wrappers exist and set S2_NOLORA; in that mode the script skips the LoRA creator, the
# lora weight list, quant-updatable mode and the adapter config, and reads the npu-nolora artifacts
set -e; cd "$(dirname "$0")/.."
for w in ar128 ar1 ctx; do bash -n npu-nolora-$w.sh; grep -q "S2_NOLORA=1" npu-nolora-$w.sh; done
bash -n npu-stage2.sh
grep -q 'NL=${S2_NOLORA:-0}' npu-stage2.sh
grep -q 'qairt-npu-nolora-ar' npu-stage2.sh || grep -q 'AP=' npu-stage2.sh
n=$(sed -n '/^  if \[ "\$NL" = 1 \]/,/^  fi # nolora/p' npu-stage2.sh | grep -cE "lora-model-creator|lora_weight_list|quant_updatable|adapter_weight_config" || true)
[ "$n" = 0 ] || { echo "FAIL: LoRA tool in the no-LoRA branch"; exit 1; }
grep -q 'TL_NOLORA' npu-stage2.sh
m=$(grep '^if \[ "\$NL" = 1 \]; then step context_noadapter' npu-stage2.sh | grep -c adapter_weight_config || true)
[ "$m" = 0 ] || { echo "FAIL: adapter config in the no-LoRA ctx step"; exit 1; }
echo "nolora wiring ok"
