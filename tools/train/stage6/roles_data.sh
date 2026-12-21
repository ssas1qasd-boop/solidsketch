#!/usr/bin/env bash
# Stage 6 role rows (owner 2026-12-17, plan section 5), CPU only on the runner: NEW requests for the 1000-run error kinds
# (stage5/specs.py train-s6: judge 400, retry 300, worker 300, plan 150), recorded by the app's own team code
# (AiTeamRowsTest.fullBuild on genie-diag), split per role (stage5/roles.py), uploaded as the private dataset
# solidsketch-ai-train-s6-roles (roles-gemma4-e2b/<role>_train.jsonl + _eval.jsonl). The 1000 questions never enter: a spec
# whose request text is in any of the 1000 prompts is dropped first, and the leak gate (dev / Zero-to-CAD) runs on every file.
# Usage: bash tools/train/stage6/roles_data.sh      (S6_USER = the Kaggle user, or nothing is uploaded)
set -uo pipefail
cd "$(dirname "$0")/../../.."
R=$PWD; O=$R/build/s6roles; W=$R/build/s6rgd; rm -rf "$O"; mkdir -p "$O" logs
python3 tools/train/stage5/specs.py train-s6 "$O/all.jsonl" || exit 1
gunzip -c tools/train/stage5/q1000/lora-1000-questions.csv.gz > "$O/q1000.csv"
python3 - "$O/all.jsonl" "$O/q1000.csv" "$O/specs.jsonl" <<'PY'
import csv, json, sys
csv.field_size_limit(10**9)
prompts = [r.get("prompt") or r.get("Prompt") or "" for r in csv.DictReader(open(sys.argv[2], encoding="utf-8"))]
big = "\n".join(prompts); keep = []; drop = 0
for l in open(sys.argv[1], encoding="utf-8"):
    s = json.loads(l); req = s.get("request") or s["steps"][0]["text"]
    if req in big: drop += 1
    else: keep.append(l)
open(sys.argv[3], "w", encoding="utf-8").writelines(keep)
print(f"role specs: {len(keep)} kept, {drop} dropped (their request is in the 1000 questions); 1000 prompts read: {len(prompts)}")
PY
git fetch -q origin genie-diag:refs/remotes/origin/genie-diag || exit 1
rm -rf "$W"; git worktree prune; git worktree add -q --detach "$W" origin/genie-diag || exit 1
echo "genie-diag at $(git -C "$W" rev-parse --short HEAD)"; cp local.properties "$W/" 2>/dev/null; cd "$W"
bash scripts/fetch_deps.sh > "$R/logs/s6r-fetch_deps.log" 2>&1 && bash scripts/host_jni.sh > "$R/logs/s6r-host_jni.log" 2>&1 \
  || { tail -20 "$R/logs/s6r-fetch_deps.log" "$R/logs/s6r-host_jni.log"; exit 1; }
AI_TEAM_SPECS=$O/specs.jsonl AI_TEAM_ROWS=$O/team_rows.jsonl bash scripts/gradlew.sh -q --max-workers=4 testDebugUnitTest --rerun \
  --tests '*AiTeamRowsTest.fullBuild' -i > "$R/logs/s6r-team_rows.log" 2>&1 || { grep -E "error:|FAILED|team did not end" "$R/logs/s6r-team_rows.log" | head -20; exit 1; }
grep "team rows:" "$R/logs/s6r-team_rows.log" | tail -1; cd "$R"; git worktree remove --force "$W" 2>/dev/null
[ -s "$O/team_rows.jsonl" ] || { echo "PROBLEM: no team rows"; exit 1; }
M=$O/ds; mkdir -p "$M"; python3 tools/train/stage5/roles.py "$O/team_rows.jsonl" "$M/roles-gemma4-e2b" gemma4-e2b || exit 1
for f in "$M"/roles-gemma4-e2b/*.jsonl; do echo "$(basename "$f"): $(grep -c . "$f") rows"; python3 tools/train/evalsets/leak_gate.py "$f" || exit 1; done
[ -n "${S6_USER:-}" ] || { echo "no Kaggle user: not uploaded"; exit 0; }
DS=solidsketch-ai-train-s6-roles; printf '{"title":"%s","id":"%s/%s","licenses":[{"name":"other"}]}\n' "$DS" "$S6_USER" "$DS" > "$M/dataset-metadata.json"
if kaggle datasets status "$S6_USER/$DS" > /dev/null 2>&1; then kaggle datasets version -p "$M" -m "stage 6 role rows" -r zip -q; else kaggle datasets create -p "$M" -r zip -q; fi || { echo "PROBLEM: upload failed"; exit 1; }
for i in $(seq 1 20); do s=$(kaggle datasets status "$S6_USER/$DS" 2>&1 | tail -1); [ "$s" = ready ] && break; sleep 20; done; echo "UPLOADED $DS: $s"
