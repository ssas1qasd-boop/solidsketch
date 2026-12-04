#!/usr/bin/env bash
# AI plan Phase 1: the data factory. Builds N samples per family (default 200) into tests/ai/factory/<family>/<nnn>/
# (drawing.pdf, part.ss, features.json, calls.jsonl, truth.json) with the app's own geometry on this host, then checks
# each one: the calls read back and replayed must give the .ss (box ± 0.05, volume ± 0.5 %). Report: tests/ai/factory/REPORT.md.
#   bash scripts/ai_factory.sh [N] [family,family]
# Safe to run again: samples are rewritten in place; only 000-002 per family are kept in git.
set -euo pipefail
cd "$(dirname "$0")/.."
N=${1:-200}; FAM=${2:-}
[ -f build/host/jni/libsscore_jni.so ] || bash scripts/host_jni.sh
mkdir -p logs
AI_FACTORY_N=$N AI_FACTORY_OUT=tests/ai/factory AI_FACTORY_FAMILIES=$FAM bash gradlew -q --max-workers=2 testDebugUnitTest \
  --tests 'com.solidsketchapp.app.ai.AiFactoryTest' > logs/ai_factory.log 2>&1 || true
cat tests/ai/factory/REPORT.md
grep -q "^| .* | $N | $N |" tests/ai/factory/REPORT.md && ! grep -E "^\| [a-z_]+ \| $N \| [0-9]+ \|" tests/ai/factory/REPORT.md | grep -vq "| $N | $N |" && echo OK || { echo "PROBLEM: see tests/ai/factory/REPORT.md and logs/ai_factory.log"; exit 1; }
