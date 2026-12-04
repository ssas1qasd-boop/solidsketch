#!/usr/bin/env bash
# SKILLS-LOOP: runs the ladder with the real Gemma 4 E2B CPU build (docs/ai/SKILLS-LOOP.md step 2).
# Usage: scripts/ai_loop.sh [steps=01,...,10] [runs=1]     Needs: scripts/host_jni.sh done, litert-lm (pip) and the model:
#   MODEL=/path/gemma-4-E2B-it.litertlm (default /tmp/claude-0/models/...), PY=python with litert_lm (default python3).
# Results: build/ai_loop/results.jsonl (appended), summary printed; turns in logs/ai_loop_turns.jsonl.
set -euo pipefail
cd "$(dirname "$0")/.."
MODEL=${MODEL:-/tmp/claude-0/models/gemma-4-E2B-it.litertlm}; PY=${PY:-python3}; PORT=${PORT:-8765}
STEPS=${1:-01,02,03,04,05,06,07,08,09,10}; RUNS=${2:-1}
[ -f build/host/jni/libsscore_jni.so ] || bash scripts/host_jni.sh
if ! curl -sf localhost:$PORT/info > /dev/null; then
  nohup "$PY" -I tools/ai_loop/gemma_server.py --model "$MODEL" --port $PORT --log logs/ai_loop_turns.jsonl > logs/gemma_server.log 2>&1 &
  for i in $(seq 60); do curl -sf localhost:$PORT/info > /dev/null && break; sleep 2; done
fi
mkdir -p build/ai_loop; : > build/ai_loop/last.jsonl
before=$(wc -l < build/ai_loop/results.jsonl 2>/dev/null || echo 0)
AI_LOOP_SAMPLES=${SAMPLES:-} AI_LOOP=http://127.0.0.1:$PORT AI_LOOP_STEPS=$STEPS AI_LOOP_RUNS=$RUNS bash gradlew -q --max-workers=2 testDebugUnitTest --tests '*AiLoopTest*' > logs/ai_loop.log 2>&1 || { grep -E "^e:|FAILED" logs/ai_loop.log | head; exit 1; }
tail -n +$((before + 1)) build/ai_loop/results.jsonl > build/ai_loop/last.jsonl
python3 - <<'PY'
import json
rs=[json.loads(l) for l in open('build/ai_loop/last.jsonl')]
for r in rs: print(r['step'], r['run'], 'PASS' if r['pass'] else 'FAIL', 'calls', r['calls'], '|', r['why'][:120])
print('passes', sum(r['pass'] for r in rs), 'of', len(rs))
PY
