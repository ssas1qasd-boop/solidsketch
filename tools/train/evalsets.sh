#!/usr/bin/env bash
# Review 2026-12-06 (stage 4 prep, plan=train-evalsets, CPU only, on the runner): builds the frozen dev and test sets
# (tools/train/evalsets/build.py) and uploads them as the PRIVATE Kaggle dataset solidsketch-evalsets; the manifest (ids +
# sha256, no prompt text) is in the artifact train-out as evalsets-manifest.json, to be committed as
# tools/train/evalsets/manifest.json (from then on every training builder and the calibration refuse those samples).
#   - factory samples 000-259 (scripts/ai_factory.sh 260: 230-259 are new, built for the test set only) and their turns;
#   - Zero-to-CAD turn shards of the z2c-turns run Z2C_TURNS_RUN, and the revolve samples of all its shards (revolve kinds);
#   - every training file ever uploaded (train.jsonl of solidsketch-ai-train, -v2, -v3, -z2c): a sample with a row there is
#     "trained" and goes in no set.
# Nothing is uploaded when build.py reports a PROBLEM. KAGGLE_API_TOKEN comes from the secret MON2; nothing of it is printed.
# Usage: Z2C_TURNS_RUN=<run id> bash tools/train/evalsets.sh <user>
set -euo pipefail
cd "$(dirname "$0")/../.."
U=$1; : "${Z2C_TURNS_RUN:?set Z2C_TURNS_RUN to the z2c-turns run id}"; DS=solidsketch-evalsets; mkdir -p logs
echo "== factory 000-259 (230-259 only for the test set), DeepCAD, turns"
bash scripts/fetch_deps.sh > logs/fetch_deps.log 2>&1
bash scripts/host_jni.sh > logs/host_jni.log 2>&1
bash scripts/fetch_deepcad.sh > logs/fetch_deepcad.log 2>&1
bash scripts/ai_factory.sh "${EVALSETS_FACTORY_N:-260}" > logs/ai_factory_run.log 2>&1 || { tail -5 logs/ai_factory_run.log; exit 1; }
AI_MISTAKES=tests/ai/factory bash scripts/gradlew.sh -q --max-workers=4 testDebugUnitTest --tests '*AiMistakeFactoryTest.synthetic' -i > logs/turns.log 2>&1 \
  || { grep -E "error:|FAILED" logs/turns.log | head; exit 1; }
grep "synthetic mistake" logs/turns.log | tail -1
echo "== Zero-to-CAD turns and revolve samples (run $Z2C_TURNS_RUN)"
Z=build/z2c/evalsets; rm -rf "${Z:?}"; mkdir -p "$Z/shards" "$Z/rev/z2c"
gh run download "$Z2C_TURNS_RUN" -p 'z2c-turns-[0-9]*' -D "$Z/shards" || { echo "PROBLEM: z2c turns download"; exit 1; }
python3 tools/train/revolve_samples.py "$Z/shards" "$Z/rev/z2c" "${EVALSETS_REV_N:-2000}" || exit 1
AI_MISTAKES=$Z/rev AI_MISTAKES_OUT=build/ai_train_evrev AI_TURNS_NO_GUIDE=1 AI_TURNS_MAX_S=20 \
  bash scripts/gradlew.sh -q --max-workers=4 testDebugUnitTest --rerun --tests '*AiMistakeFactoryTest.synthetic' -i > logs/turns_evrev.log 2>&1 \
  || { grep -E "error:|FAILED" logs/turns_evrev.log | head; exit 1; }
echo "== every training file ever uploaded"
TR=build/evalsets-in; rm -rf "${TR:?}"; mkdir -p "$TR"; TRAINED=()
for ds in solidsketch-ai-train solidsketch-ai-train-v2 solidsketch-ai-train-v3 solidsketch-ai-train-z2c; do
  mkdir -p "$TR/$ds"; for f in train.jsonl eval.jsonl; do
    kaggle datasets download "$U/$ds" -f $f -p "$TR/$ds" -q > /dev/null 2>&1 || true
    [ -f "$TR/$ds/$f.zip" ] && (cd "$TR/$ds" && unzip -q -o $f.zip && rm $f.zip); done
  [ -s "$TR/$ds/train.jsonl" ] && TRAINED+=("$TR/$ds/train.jsonl") && echo "$ds: $(wc -l < "$TR/$ds/train.jsonl") training rows"
done
[ -s "$TR/solidsketch-ai-train/eval.jsonl" ] || { echo "PROBLEM: version 1's eval.jsonl (the 150 held-out turns)"; exit 1; }
[ ${#TRAINED[@]} -ge 3 ] || { echo "PROBLEM: only ${#TRAINED[@]} training files found"; exit 1; }
echo "== build the sets"
O=build/evalsets; rm -rf "${O:?}"
python3 tools/train/evalsets/build.py "$O" --v1-eval "$TR/solidsketch-ai-train/eval.jsonl" \
  --turns build/ai_train "$Z"/shards/z2c-turns-*/build/z2c/turns build/ai_train_evrev --trained "${TRAINED[@]}" \
  --test-from "${EVALSETS_TEST_FROM:-230}" 2>&1 | tee evalsets.txt; rc=${PIPESTATUS[0]}
cp "$O/manifest.json" evalsets-manifest.json 2>/dev/null || true
# the manifest in the log too (ids + hashes only): the agent proxy may block artifact downloads, the run log is reachable
[ -s "$O/manifest.json" ] && { echo "MANIFEST-B64-BEGIN"; gzip -9c "$O/manifest.json" | base64 -w0; echo; echo "MANIFEST-B64-END"; }
[ "$rc" = 0 ] || { echo "PROBLEM: the eval sets were not built cleanly (see above): not uploaded"; exit 1; }
SS_FROZEN_MANIFEST=$O/manifest.json python3 tools/train/evalsets/leak_gate.py "${TRAINED[@]}" --manifest "$O/manifest.json" --known-leaks | tee -a evalsets.txt \
  || { echo "PROBLEM: a training file holds a frozen row"; exit 1; }
printf '{"title":"%s","id":"%s/%s","licenses":[{"name":"other"}]}\n' "$DS" "$U" "$DS" > "$O/dataset-metadata.json"
if kaggle datasets status "$U/$DS" > /dev/null 2>&1; then kaggle datasets version -p "$O" -m "eval sets $(git rev-parse --short HEAD)" -q 2>&1 | tail -2
else kaggle datasets create -p "$O" -q 2>&1 | tail -2; fi
sleep 60; for i in $(seq 1 40); do s=$(kaggle datasets status "$U/$DS" 2>&1 || true); echo "$DS: $s"; [ "$s" = ready ] && break; sleep 30; done
echo "next: commit evalsets-manifest.json (artifact train-out) as tools/train/evalsets/manifest.json"
