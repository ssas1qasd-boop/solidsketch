#!/usr/bin/env bash
# Owner 2026-12-06 06:13 (plan=train-stage4-data, CPU only, on the runner): the stage 4 training mix
# (tools/train/stage4_mix.py, quotas in tools/train/stage4/config.json) from ALL factory and ALL Zero-to-CAD examples
# and stages 1-2's training rows, uploaded as the PRIVATE Kaggle dataset solidsketch-ai-train-s4 (train.jsonl,
# grpo_pool.jsonl, mix.md, stats.json); mix.md also in the artifact train-out as stage4-mix.md. Stage 3 inputs (weak kinds,
# reward-filtered answers, emulator successes) are placeholders until stage 3's results: run this mode again then.
# Nothing is uploaded when a gate fails. KAGGLE_API_TOKEN comes from the secret MON2; nothing of it is printed.
# Usage: Z2C_TURNS_RUN=<run id> bash tools/train/stage4_data.sh <user>
set -euo pipefail
cd "$(dirname "$0")/../.."
U=$1; : "${Z2C_TURNS_RUN:?set Z2C_TURNS_RUN to the z2c-turns run id}"; DS=solidsketch-ai-train-s4; mkdir -p logs
if [ -z "${S4_TEST_TURNS:-}" ]; then   # (tests/test_stage4_data.sh gives ready turn dirs instead of building them)
echo "== factory 000-229 (230+ is reserved for the eval sets), DeepCAD, turns"
bash scripts/fetch_deps.sh > logs/fetch_deps.log 2>&1
bash scripts/host_jni.sh > logs/host_jni.log 2>&1
bash scripts/fetch_deepcad.sh > logs/fetch_deepcad.log 2>&1
bash scripts/ai_factory.sh "${S4_FACTORY_N:-230}" > logs/ai_factory_run.log 2>&1 || { tail -5 logs/ai_factory_run.log; exit 1; }
AI_MISTAKES=tests/ai/factory bash scripts/gradlew.sh -q --max-workers=4 testDebugUnitTest --tests '*AiMistakeFactoryTest.synthetic' -i > logs/turns.log 2>&1 \
  || { grep -E "error:|FAILED" logs/turns.log | head; exit 1; }
grep "synthetic mistake" logs/turns.log | tail -1
echo "== Zero-to-CAD turns and revolve samples (run $Z2C_TURNS_RUN)"
Z=build/z2c/s4; rm -rf "${Z:?}"; mkdir -p "$Z/shards" "$Z/rev/z2c"
gh run download "$Z2C_TURNS_RUN" -p 'z2c-turns-[0-9]*' -D "$Z/shards" || { echo "PROBLEM: z2c turns download"; exit 1; }
python3 tools/train/revolve_samples.py "$Z/shards" "$Z/rev/z2c" "${S4_REV_N:-2000}" || exit 1
AI_MISTAKES=$Z/rev AI_MISTAKES_OUT=build/ai_train_s4rev AI_TURNS_NO_GUIDE=1 AI_TURNS_MAX_S=20 \
  bash scripts/gradlew.sh -q --max-workers=4 testDebugUnitTest --rerun --tests '*AiMistakeFactoryTest.synthetic' -i > logs/turns_s4rev.log 2>&1 \
  || { grep -E "error:|FAILED" logs/turns_s4rev.log | head; exit 1; }
TURNS=(build/ai_train "$Z"/shards/z2c-turns-*/build/z2c/turns build/ai_train_s4rev)
echo "== stage 2 lessons: NEW look-alike factory samples 1000+ (fresh seeds, never eval), their mistake -> fix turns, lessons_rows.py"
AI_FACTORY_N="${S4_LESSONS_N:-40}" AI_FACTORY_FROM=1000 AI_FACTORY_OUT=build/factory_lessons AI_FACTORY_FAMILIES=plate,flange,stepped_shaft,bushing,bolt_nut,l_bracket,crank_shaft \
  bash scripts/gradlew.sh -q --max-workers=4 testDebugUnitTest --rerun --tests 'com.solidsketchapp.app.ai.AiFactoryTest' > logs/factory_lessons.log 2>&1 \
  || { tail -5 build/factory_lessons/REPORT.md logs/factory_lessons.log; exit 1; }
AI_MISTAKES=build/factory_lessons AI_MISTAKES_OUT=build/ai_train_lessons AI_TURNS_NO_GUIDE=1 \
  bash scripts/gradlew.sh -q --max-workers=4 testDebugUnitTest --rerun --tests '*AiMistakeFactoryTest.synthetic' -i > logs/turns_lessons.log 2>&1 \
  || { grep -E "error:|FAILED" logs/turns_lessons.log | head; exit 1; }
AI_CMD_ROWS_OUT=build/cmd_rows AI_CMD_ROWS_N=20 bash scripts/gradlew.sh -q --max-workers=4 testDebugUnitTest --rerun --tests '*AiCommandRowsTest' > logs/cmd_rows.log 2>&1 \
  || { grep -E "error:|FAILED|AssertionError" logs/cmd_rows.log | head; exit 1; }
python3 tools/train/lessons_rows.py build/ai_train_lessons build/cmd_rows build/lessons.jsonl || exit 1
S4_LESSONS=${S4_LESSONS:-build/lessons.jsonl}
# owner 2026-12-08 ~14:40 UTC: skill_calls (on-demand skills): load_skill call / answer after the skill / no call (command turns 8+ per command; 0-7 are lessons')
python3 tools/train/skill_rows.py app/src/debug/assets/ai/skills build/cmd_rows build/skill_calls.jsonl --call "${S4_SKILL_N:-140}" --continue "${S4_SKILL_N:-140}" --nocall "${S4_SKILL_N:-140}" --skip 8 || exit 1
S4_SKILL_CALLS=${S4_SKILL_CALLS:-build/skill_calls.jsonl}
else read -r -a TURNS <<< "$S4_TEST_TURNS"; fi
echo "== stages 1-2 training rows and the 150 held-out turns"
IN=build/s4-in; rm -rf "${IN:?}"; mkdir -p "$IN"
get() {   # <dataset> <file> -> $IN/<dataset>/<file>
  mkdir -p "$IN/$1"; kaggle datasets download "$U/$1" -f "$2" -p "$IN/$1" -q > /dev/null 2>&1 || true
  [ -f "$IN/$1/$2.zip" ] && (cd "$IN/$1" && unzip -q -o "$2.zip" && rm "$2.zip"); [ -s "$IN/$1/$2" ] || { echo "PROBLEM: $1/$2"; exit 1; }
  echo "$1/$2: $(wc -l < "$IN/$1/$2") rows"
}
get solidsketch-ai-train-v2 train.jsonl; get solidsketch-ai-train-z2c train.jsonl; get solidsketch-ai-train eval.jsonl
get solidsketch-evalsets dev.jsonl; get solidsketch-evalsets test.jsonl   # owner 2026-12-07: near-duplicate gate (dev 300 incl. z2c_eval 100, test 200)
echo "== new user-guide questions (owner 2026-12-06, how-to quota): new wordings, same section and answer"
python3 tools/train/guide_questions.py "${TURNS[0]}" build/ai_train_s4howto --skills app/src/debug/assets/ai/skills \
  --held-out "$IN/solidsketch-ai-train/eval.jsonl" --trained "$IN/solidsketch-ai-train-v2/train.jsonl" "$IN/solidsketch-ai-train-z2c/train.jsonl" \
  --n "${S4_HOWTO_N:-150}" || exit 1
TURNS+=(build/ai_train_s4howto)
echo "== the stage 4 mix"
O=build/s4; rm -rf "${O:?}"; EX=(); rc=0
[ -n "${S4_REWARD_FILTERED:-}" ] && EX+=(--reward-filtered "$S4_REWARD_FILTERED")
[ -n "${S4_EMULATOR_OK:-}" ] && EX+=(--emulator-ok "$S4_EMULATOR_OK")
python3 tools/train/stage4_mix.py "$O" --stage1 "$IN/solidsketch-ai-train-v2/train.jsonl" --stage2 "$IN/solidsketch-ai-train-z2c/train.jsonl" \
  --held-out "$IN/solidsketch-ai-train/eval.jsonl" --turns "${TURNS[@]}" \
  --eval-text "dev 300=$IN/solidsketch-evalsets/dev.jsonl" "test 200=$IN/solidsketch-evalsets/test.jsonl" ${S4_LESSONS:+--lessons "$S4_LESSONS"} ${S4_SKILL_CALLS:+--skill-calls "$S4_SKILL_CALLS"} \
  --maxlen "${S4_MAXLEN:-3584}" "${EX[@]}" > stage4-mix.txt 2>&1 || rc=$?
cp "$O/mix.md" stage4-mix.md 2>/dev/null || true; tail -120 stage4-mix.txt
[ "$rc" = 0 ] || { echo "PROBLEM: the stage 4 mix failed a gate (stage4-mix.md): not uploaded"; exit 1; }
python3 tools/train/evalsets/leak_gate.py "$O/train.jsonl" "$O/grpo_pool.jsonl" || exit 1
cp tools/train/stage4/config.json tools/train/stage4/weak_kinds.json "$O"/; cp build/ai_train_s4howto/guide_questions.md "$O"/ 2>/dev/null || true
printf '{"title":"%s","id":"%s/%s","licenses":[{"name":"other"}]}\n' "$DS" "$U" "$DS" > "$O/dataset-metadata.json"
if kaggle datasets status "$U/$DS" > /dev/null 2>&1; then kaggle datasets version -p "$O" -m "stage 4 mix $(git rev-parse --short HEAD)" -q 2>&1 | tail -2
else kaggle datasets create -p "$O" -q 2>&1 | tail -2; fi
sleep 60; for i in $(seq 1 40); do s=$(kaggle datasets status "$U/$DS" 2>&1 || true); echo "$DS: $s"; [ "$s" = ready ] && break; sleep 30; done
