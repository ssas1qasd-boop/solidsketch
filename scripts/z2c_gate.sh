#!/usr/bin/env bash
# The Zero-to-CAD build/check gate (AiFactoryTest.factory, family z2c) with a watchdog: a sample whose native build never
# returns (2026-12-04: one boolean ran for 90 min) is written to <out>/z2c-failed.tsv as "timeout", the test JVM is
# stopped and the gate starts again (samples with an "ok" file or in z2c-failed.tsv are skipped). Kills every
# "Gradle Test Executor" on a stall: do not run other JVM tests at the same time.
# Usage: bash scripts/z2c_gate.sh <converted dir> <out dir>   (Z2C_GATE_STALL seconds, default 300)  Log: logs/z2c-gate.log
set -uo pipefail
cd "$(dirname "$0")/.."
CONV=$1; OUT=$2; STALL=${Z2C_GATE_STALL:-300}; mkdir -p "$OUT" logs
while true; do
  rm -f "$OUT/z2c-running.txt"
  AI_FACTORY_FAMILIES=z2c AI_FACTORY_N=${AI_FACTORY_N:-100000} AI_Z2C_DIR="$CONV" AI_FACTORY_OUT="$OUT" \
    bash scripts/gradlew.sh -q testDebugUnitTest --tests '*AiFactoryTest.factory' >> logs/z2c-gate.log 2>&1 &
  gp=$!; last=""; since=$(date +%s); stalled=""
  while kill -0 $gp 2>/dev/null; do
    sleep 5
    cur=$(cat "$OUT/z2c-running.txt" 2>/dev/null || true)
    [ "$cur" != "$last" ] && { last=$cur; since=$(date +%s); }
    if [ -n "$cur" ] && [ $(( $(date +%s) - since )) -ge "$STALL" ]; then
      printf '%s\ttimeout: no result in %s s\n' "$cur" "$STALL" >> "$OUT/z2c-failed.tsv"
      echo "stalled on $cur for $STALL s: written as timeout, starting again" | tee -a logs/z2c-gate.log
      pkill -f "Gradle Test Executor"; stalled=1; break
    fi
  done
  wait $gp; rc=$?
  [ -z "$stalled" ] && { grep -h "factory z2c" logs/z2c-gate.log | tail -1; exit $rc; }
done
