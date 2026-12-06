#!/usr/bin/env bash
# Owner 2026-12-06 (~21:25 UTC): cancel the queued stage 3 smoke v4 (pushed as the retired P100) before the same smoke is
# pushed again on T4 x2, so only one GPU kernel exists. The Kaggle CLI has no cancel and its API does not expose the session
# id, so the smoke kernel itself is deleted (its v1-v3 errors are written in docs/ai/PIPELINE.md step 6), then we wait until
# Kaggle reports it gone. Exits 1 (nothing is pushed) if it is not gone or another GPU kernel is queued/running.
# Usage: bash tools/train/cancel_smoke.sh <user>      (plan=train-stage3-smoke-t4, then stage3.sh smoke with ACCEL=NvidiaTeslaT4)
set -uo pipefail
U=$1
busy() { echo "$1" | grep -qE 'KernelWorkerStatus\.(QUEUED|RUNNING)'; }
for k in solidsketch-lora-z "solidsketch-lora-g"; do
  st=$(kaggle kernels status "$U/$k" 2>&1 || true); echo "$k: $st"
  busy "$st" && { echo "PROBLEM: $k holds a GPU session; not cancelling/pushing the smoke"; exit 1; }
done
st=$(kaggle kernels status "$U/solidsketch-lora-g-smoke" 2>&1 || true); echo "smoke before: $st"
if echo "$st" | grep -q 'has status'; then
  kaggle kernels delete -y "$U/solidsketch-lora-g-smoke" 2>&1 | tail -3
fi
for i in $(seq 1 20); do
  st=$(kaggle kernels status "$U/solidsketch-lora-g-smoke" 2>&1 || true)
  # run 47706168980: Kaggle answers a deleted kernel with "Cannot access kernel ... (Permission 'kernels.get' was denied)"
  if echo "$st" | grep -qiE "404|not found|Cannot access kernel|kernels.get' was denied"; then echo "smoke kernel gone (v4 cancelled): $st"; exit 0; fi
  echo "smoke still there ($i/20): $st"; sleep 30
done
echo "PROBLEM: solidsketch-lora-g-smoke is not gone after 10 min; nothing pushed"; exit 1
