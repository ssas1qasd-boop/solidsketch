#!/usr/bin/env bash
# Owner 2026-12-05 (stage 1 chat report, item 2, goes into stage 2): the four new factory mistake kinds and their fixes
# (same feature twice, subtractKeep reversed, revolve missing points / negative r, target world). Makes the factory data on
# this runner as run.sh does, runs the kinds' unit test and AiMistakeFactoryTest.synthetic, then keeps only the train-split
# fix turns of the new kinds in <out> (turns.jsonl + systems.json) for tools/z2c/merge_turns.py in stage2.sh.
# Usage: bash tools/train/new_kinds.sh [out]      (default build/ai_train_new)
set -euo pipefail
cd "$(dirname "$0")/../.."
OUT=${1:-build/ai_train_new}; mkdir -p logs
echo "== data: deps, host JNI, DeepCAD, factory"
bash scripts/fetch_deps.sh > logs/fetch_deps.log 2>&1
bash scripts/host_jni.sh > logs/host_jni.log 2>&1
bash scripts/fetch_deepcad.sh > logs/fetch_deepcad.log 2>&1
bash scripts/ai_factory.sh > logs/ai_factory_run.log 2>&1 || { tail -5 logs/ai_factory_run.log; grep -nE "error:|e: |FAILED|Exception|AssertionError|expected" logs/ai_factory.log | head -40; exit 1; }
echo "== unit test of the four kinds"
bash scripts/gradlew.sh -q testDebugUnitTest --tests '*AiMistakeFactoryTest.theFourStage1MistakeKinds' > logs/new_kinds_test.log 2>&1 \
  || { grep -E "error:|FAILED|Assertion" logs/new_kinds_test.log | head; exit 1; }
echo "theFourStage1MistakeKinds: passed"
echo "== training turns (AiMistakeFactoryTest.synthetic)"
AI_MISTAKES=tests/ai/factory bash scripts/gradlew.sh -q --max-workers=4 testDebugUnitTest --tests '*AiMistakeFactoryTest.synthetic' -i > logs/turns.log 2>&1 \
  || { grep -E "error:|FAILED" logs/turns.log | head; exit 1; }
grep "synthetic mistake" logs/turns.log | tail -1
# owner 2026-12-05 "find a fix": the factory families never revolve, so the two revolve kinds come from Zero-to-CAD
# samples that do (the gated samples kept in the z2c-turns run's artifacts, training samples only: no z2c-exam there)
echo "== revolve mistakes from Zero-to-CAD revolve samples"
: "${Z2C_TURNS_RUN:?set Z2C_TURNS_RUN (the z2c-turns run with the gated samples)}"
ZR=build/z2c/rev; rm -rf "${ZR:?}"; mkdir -p "$ZR/in" "$ZR/samples/z2c"
for s in ${Z2C_REV_SHARDS:-0 3 7}; do gh run download "$Z2C_TURNS_RUN" -n "z2c-turns-$s" -D "$ZR/in/$s" > /dev/null || { echo "PROBLEM: download z2c-turns-$s"; exit 1; }; done
python3 tools/train/revolve_samples.py "$ZR/in" "$ZR/samples/z2c" "${Z2C_REV_N:-400}" || exit 1
AI_MISTAKES=$ZR/samples AI_MISTAKES_OUT=build/ai_train_rev AI_TURNS_NO_GUIDE=1 AI_TURNS_MAX_S=20 \
  bash scripts/gradlew.sh -q --max-workers=4 testDebugUnitTest --rerun --tests '*AiMistakeFactoryTest.synthetic' -i > logs/turns_rev.log 2>&1 \
  || { grep -E "error:|FAILED" logs/turns_rev.log | head; exit 1; }
grep "synthetic mistake" logs/turns_rev.log | tail -1
rm -rf "${OUT:?}"; mkdir -p "$OUT"
python3 - build/ai_train build/ai_train_rev "$OUT" <<'EOF'
import json, sys, collections
fac, rev, out = sys.argv[1], sys.argv[2], sys.argv[3]
kinds = {"fix:same feature twice", "fix:subtractKeep reversed", "fix:revolve missing points", "fix:revolve negative r", "fix:target world"}
from_rev = {"fix:revolve missing points", "fix:revolve negative r"}
keep = {}; n = collections.Counter()
with open(f"{out}/turns.jsonl", "w", encoding="utf-8") as w:
    for src, want in ((fac, kinds - from_rev), (rev, from_rev)):
        systems = json.load(open(f"{src}/systems.json", encoding="utf-8"))
        for line in open(f"{src}/turns.jsonl", encoding="utf-8"):
            t = json.loads(line)
            if t["kind"] in want and t["split"] == "train":
                if keep.setdefault(t["sys"], systems[t["sys"]]) != systems[t["sys"]]: sys.exit("PROBLEM: one system hash, two prompts")
                w.write(line if line.endswith("\n") else line + "\n"); n[t["kind"]] += 1
json.dump(keep, open(f"{out}/systems.json", "w", encoding="utf-8"))
for k in sorted(kinds): print(f"{k}: {n[k]}")
missing = [k for k in kinds if n[k] == 0]
# a kind with no turn at all is a PROBLEM (it would teach nothing)
if missing: sys.exit(f"PROBLEM: no turns for {missing}")
EOF
