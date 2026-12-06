#!/usr/bin/env bash
# AI plan Phase 10 (CI runner, plan=train-run): makes the training mix from the factory + DeepCAD data on the runner (the
# repo is public: the data is never committed), checks the data gate, uploads it as a PRIVATE Kaggle dataset and pushes
# the PRIVATE kernel tools/train/kernel/train.py (LoRA on Gemma 4 E2B-it). plan=train-pull fetches the result later.
# KAGGLE_API_TOKEN comes from the secret MON2; nothing of it is printed.
set -euo pipefail
cd "$(dirname "$0")/../.."
[ -n "${KAGGLE_API_TOKEN:-}" ] || { echo "PROBLEM: KAGGLE_API_TOKEN is empty (secret MON2 not passed)"; exit 1; }
mkdir -p logs
U=$(python3 -c 'from kaggle.api.kaggle_api_extended import KaggleApi as K; a=K(); a.authenticate(); print(a.config_values.get("username") or "")')
[ -n "$U" ] || { echo "PROBLEM: the token gives no user name; ask the owner for a KAGGLE_USERNAME secret"; exit 1; }
echo "== data: deps, host JNI, DeepCAD, factory"
bash scripts/fetch_deps.sh > logs/fetch_deps.log 2>&1
bash scripts/host_jni.sh > logs/host_jni.log 2>&1
bash scripts/fetch_deepcad.sh > logs/fetch_deepcad.log 2>&1
bash scripts/ai_factory.sh > logs/ai_factory.log 2>&1 || { tail -20 logs/ai_factory.log; exit 1; }
tail -5 tests/ai/factory/REPORT.md
echo "== training turns (AiMistakeFactoryTest.synthetic)"
AI_MISTAKES=tests/ai/factory bash scripts/gradlew.sh -q --max-workers=4 testDebugUnitTest --tests '*AiMistakeFactoryTest.synthetic' -i > logs/turns.log 2>&1 \
  || { grep -E "error:|FAILED" logs/turns.log | head; exit 1; }
line=$(grep "synthetic mistake" logs/turns.log | tail -1); echo "$line"
# data gate: every correct map accepted as it is, every task run built
read -r all ok < <(head -1 build/ai_train/clean_maps.txt | sed -E 's/^([0-9]+) factory maps, ([0-9]+) accepted.*/\1 \2/')
[ "$all" = "$ok" ] && [ "$all" -gt 1000 ] || { echo "PROBLEM: data gate: $ok of $all maps accepted"; head -20 build/ai_train/clean_maps.txt; exit 1; }
echo "$line" | grep -q "task runs failed 0" || { echo "PROBLEM: data gate: a task run failed"; exit 1; }
# owner 2026-12-05 "add Zero-to-CAD": the z2c-turns CI run's turn shards (Z2C_TURNS_RUN = its run id) join the turns here,
# before the exam gate and mix.py; mix.py keeps every right/task turn and caps the fixes.
if [ -n "${Z2C_TURNS_RUN:-}" ]; then
  rm -rf build/z2c/tshards; mkdir -p build/z2c/tshards
  gh run download "$Z2C_TURNS_RUN" -p 'z2c-turns-[0-9]*' -D build/z2c/tshards || { echo "PROBLEM: z2c turns download"; exit 1; }
  python3 tools/z2c/merge_turns.py build/ai_train build/z2c/tshards/z2c-turns-*/build/z2c/turns || exit 1
  python3 tools/z2c/turns_summary.py build/z2c/tshards/z2c-turns-*/build/z2c/turns
fi
# exam gate (owner 2026-12-04): nothing from the CS-4L60 exam answer (skills that exclude CS-4L60) in the training data
exam=$(grep -l "^exclude:.*CS-4L60" app/src/debug/assets/ai/skills/*/SKILL.md | xargs -n1 dirname | xargs -n1 basename)
for n in $exam; do grep -q "\"sample\": *\"$n\"" build/ai_train/turns.jsonl && { echo "PROBLEM: exam gate: $n is in the training turns"; exit 1; }; done
echo "exam gate: none of $(echo $exam | wc -w) exam-answer skills in the turns"
python3 tools/train/mix.py build/ai_train build/ai_train/mix | tee mix.md
python3 tools/train/evalsets/leak_gate.py build/ai_train/mix/train.jsonl || exit 1   # review 2026-12-06: frozen dev/test sets
echo "== Kaggle dataset (private) and kernel (private)"
# owner 2026-12-04: each version has its own dataset and kernel (version 1 = solidsketch-ai-train / solidsketch-lora keeps
# running); all are scored on version 1's 150 held-out turns
TAG=${TRAIN_TAG:-v2}; DS=solidsketch-ai-train-$TAG; KN=solidsketch-lora-$TAG
D=build/kaggle/data; rm -rf "${D:?}"; mkdir -p $D; cp build/ai_train/mix/train.jsonl build/ai_train/mix/eval.jsonl build/ai_train/mix/mix.md $D/
printf '{"title":"%s","id":"%s/%s","licenses":[{"name":"other"}]}\n' "$DS" "$U" "$DS" > $D/dataset-metadata.json
if kaggle datasets status "$U/$DS" > /dev/null 2>&1; then
  kaggle datasets version -p $D -m "mix $(git rev-parse --short HEAD)" -q 2>&1 | tail -2
else kaggle datasets create -p $D -q 2>&1 | tail -2; fi
for i in $(seq 1 40); do s=$(kaggle datasets status "$U/$DS" 2>&1 || true); echo "dataset: $s"; [ "$s" = ready ] && break; sleep 30; done
bash tools/train/push.sh "$U" "$DS" "$KN"
