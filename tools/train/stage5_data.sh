#!/usr/bin/env bash
# Stage 5 (docs/ai/STAGE5.md, owner approved 2026-12-07): the stage 5 mix, CPU only on the runner, uploaded as the PRIVATE
# Kaggle dataset solidsketch-ai-train-s5. Run only after stage 4 is complete (its rows are replay; its weak kinds and the
# stage 2-4 emulator successes are inputs). Steps: training specs (specs.py, train split only) -> team rows recorded from
# the app's own AiTeam (AiTeamRowsTest.fullBuild) -> stage5_mix.py with the leak gate against ALL eval sets, the stage 5
# frozen sets and the emulator team cases (final overlap 0 or nothing is uploaded).
# Usage: bash tools/train/stage5_data.sh <kaggle user>   [S5_EMULATOR_PASSED=f] [S5_STAGE4_WEAK=f] [S5_SPECS_N=1300]
set -euo pipefail
cd "$(dirname "$0")/../.."
U=$1; DS=solidsketch-ai-train-s5; B=build/s5; mkdir -p logs "$B"; export PYTHONIOENCODING=utf-8
echo "== frozen sets and training specs"
python3 tools/train/stage5/specs.py test "$B/frozen"
python3 tools/train/stage5/specs.py train "$B/specs.jsonl" --n "${S5_SPECS_N:-1300}"
echo "== team rows from the app's own team code"
AI_TEAM_SPECS=$PWD/$B/specs.jsonl AI_TEAM_ROWS=$PWD/$B/team_rows.jsonl bash scripts/gradlew.sh -q --max-workers=4 testDebugUnitTest --rerun \
  --tests '*AiTeamRowsTest.fullBuild' -i > logs/team_rows.log 2>&1 || { grep -E "error:|FAILED|team did not end" logs/team_rows.log | head; exit 1; }
grep "team rows:" logs/team_rows.log | tail -1
echo "== eval sets (all of them) and the replay rows"
IN=build/s5-in; mkdir -p "$IN"
get() { mkdir -p "$IN/$1"; kaggle datasets download "$U/$1" -f "$2" -p "$IN/$1" -q > /dev/null 2>&1 || true
  [ -f "$IN/$1/$2.zip" ] && (cd "$IN/$1" && unzip -q -o "$2.zip" && rm "$2.zip"); [ -s "$IN/$1/$2" ] || { echo "PROBLEM: $1/$2"; exit 1; }; }
get solidsketch-ai-train eval.jsonl; get solidsketch-evalsets dev.jsonl; get solidsketch-evalsets test.jsonl
get solidsketch-ai-train-v2 train.jsonl; get solidsketch-ai-train-z2c train.jsonl; get solidsketch-ai-train-s4 train.jsonl
python3 - "$IN/chat_test.jsonl" <<'PY'
import json, sys
ids = open("tests/ai/spot/chat.txt").read().split()
with open(sys.argv[1], "w") as w:
    for i in ids: w.write(json.dumps({"sample": i, "prompt": ""}) + "\n")
PY
cat "$IN"/solidsketch-ai-train-v2/train.jsonl "$IN"/solidsketch-ai-train-z2c/train.jsonl "$IN"/solidsketch-ai-train-s4/train.jsonl > "$IN/replay_all.jsonl"
echo "== the stage 5 mix"
O=$B/mix; rm -rf "${O:?}"; EX=()
[ -n "${S5_EMULATOR_PASSED:-}" ] && EX+=(--emulator-passed "$S5_EMULATOR_PASSED")
[ -n "${S5_STAGE4_WEAK:-}" ] && EX+=(--stage4-weak "$S5_STAGE4_WEAK")
python3 tools/train/stage5/stage5_mix.py --team "$B/team_rows.jsonl" --replay "$IN/replay_all.jsonl" "${EX[@]}" \
  --eval "$IN/solidsketch-ai-train/eval.jsonl" "$IN/solidsketch-evalsets/dev.jsonl" "$IN/solidsketch-evalsets/test.jsonl" "$IN/chat_test.jsonl" \
         "$B/frozen/team_test.jsonl" "$B/frozen/worker_test.jsonl" tools/train/stage5/emulator_cases.jsonl \
  --stage5-frozen "$B/frozen/stage5_manifest.json" --out "$O" | tee stage5-mix.txt || { echo "PROBLEM: the stage 5 mix failed its leak gate: not uploaded"; exit 1; }
python3 tools/train/evalsets/leak_gate.py "$O/train.jsonl" || exit 1
cp tools/train/stage5/config.json "$O"/
echo "== the worker model's data (Gemma 3 1B chat: system in the first user turn), 5 % of the team worker rows held out for its eval"
python3 tools/train/stage5/gemma3_format.py "$O/clean_team.jsonl,$O/train.jsonl" "$B/worker_all.jsonl"
python3 - "$B/worker_all.jsonl" "$O" <<'PY'
import json, random, sys
rows = [json.loads(l) for l in open(sys.argv[1], encoding="utf-8")]
rnd = random.Random(5); team = [i for i, r in enumerate(rows) if r.get("source", "").startswith("team_")]
ev = set(rnd.sample(team, max(1, len(team) // 20)))
for name, keep in (("worker_train.jsonl", lambda i: i not in ev), ("worker_eval.jsonl", lambda i: i in ev)):
    with open(f"{sys.argv[2]}/{name}", "w", encoding="utf-8") as w:
        for i, r in enumerate(rows):
            if keep(i): w.write(json.dumps(r, ensure_ascii=False) + "\n")
print(f"worker rows: {len(rows) - len(ev)} train, {len(ev)} eval")
PY
echo "== LoRA per role (owner 2026-12-07): role files for both tracks"
# owner 2026-12-09: the role adapters are trained ON skill calling: the stage 4 mix's skill_calls rows (call / continue / nocall) go to the worker role;
# they are checked again against every eval text of this build (first user turn, near-dup index) before they enter the role files
python3 tools/train/stage5/skill_leak.py "$IN/solidsketch-ai-train-s4/train.jsonl" "$IN/solidsketch-ai-train/eval.jsonl" "$IN/solidsketch-evalsets/dev.jsonl" "$IN/solidsketch-evalsets/test.jsonl" \
  "$IN/chat_test.jsonl" "$B/frozen/team_test.jsonl" "$B/frozen/worker_test.jsonl" tools/train/stage5/emulator_cases.jsonl || exit 1
python3 tools/train/stage5/roles.py "$O/clean_team.jsonl,$O/train.jsonl,$IN/solidsketch-ai-train-s4/train.jsonl:skill" "$O/roles-gemma3-1b" gemma3-1b --skills app/src/debug/assets/ai/skills
python3 tools/train/stage5/roles.py "$O/clean_team.jsonl,$O/train.jsonl,$IN/solidsketch-ai-train-s4/train.jsonl:skill" "$O/roles-gemma4-e2b" gemma4-e2b --skills app/src/debug/assets/ai/skills
# owner 2026-12-09 ~02:10 UTC: all 4 adapters call load_skill on demand in every mode (roles.on_demand); the finished role files are checked
# row by row (every user turn) against every eval text of this build: 0 overlaps or nothing is uploaded
for R in worker retry judge plan; do python3 tools/train/stage5/skill_leak.py --all "$O/roles-gemma4-e2b/${R}_train.jsonl" "$IN/solidsketch-ai-train/eval.jsonl" "$IN/solidsketch-evalsets/dev.jsonl" "$IN/solidsketch-evalsets/test.jsonl" \
  "$IN/chat_test.jsonl" "$B/frozen/team_test.jsonl" "$B/frozen/worker_test.jsonl" tools/train/stage5/emulator_cases.jsonl || exit 1; done
if [ -n "${S5W_UPLOAD:-}" ]; then   # the worker dataset alone (allowed before stage 4: no GPU; the coordinator's s5 waits)
  W=$B/s5w; rm -rf "${W:?}"; mkdir -p "$W"; cp "$O"/worker_train.jsonl "$O"/worker_eval.jsonl "$W"/; cp -r "$O"/roles-gemma3-1b "$O"/roles-gemma4-e2b "$W"/
  cp "$O/leak_report.md" "$W"/; python3 tools/train/evalsets/leak_gate.py "$W"/worker_train.jsonl "$W"/roles-*/*_train.jsonl || exit 1
  for f in "$W"/worker_*.jsonl "$W"/roles-*/*.jsonl; do echo "s5w $(basename "$(dirname "$f")")/$(basename "$f"): $(wc -l < "$f") rows, $(grep -c '"lang": "ar"' "$f") Arabic"; done
  printf '{"title":"solidsketch-ai-train-s5w","id":"%s/solidsketch-ai-train-s5w","licenses":[{"name":"other"}]}\n' "$U" > "$W/dataset-metadata.json"
  if kaggle datasets status "$U/solidsketch-ai-train-s5w" > /dev/null 2>&1; then kaggle datasets version -p "$W" -r tar -m "stage 5 worker data $(git rev-parse --short HEAD)" -q 2>&1 | tail -2
  else kaggle datasets create -p "$W" -r tar -q 2>&1 | tail -2; fi
  for i in $(seq 1 30); do s=$(kaggle datasets status "$U/solidsketch-ai-train-s5w" 2>&1 || true); echo "s5w: $s"; [ "$s" = ready ] && break; sleep 30; done
fi
[ -n "${S5_NO_UPLOAD:-}" ] && { echo "stage 5 data built, leak gate OK; not uploaded (S5_NO_UPLOAD: stage 4 not final)"; exit 0; }
printf '{"title":"%s","id":"%s/%s","licenses":[{"name":"other"}]}\n' "$DS" "$U" "$DS" > "$O/dataset-metadata.json"
if kaggle datasets status "$U/$DS" > /dev/null 2>&1; then kaggle datasets version -p "$O" -m "stage 5 mix $(git rev-parse --short HEAD)" -q 2>&1 | tail -2
else kaggle datasets create -p "$O" -q 2>&1 | tail -2; fi
