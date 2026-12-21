#!/usr/bin/env bash
# Stage 7 rows from the stage 6 step-412 misses (owner 2026-12-21, stage6/out/S6FIX.md): the app's AiMistakeFactoryTest.synthetic
# with only the 3 new mistake kinds (op swapped, sign flipped, wrong target) on the factory drawings; a row only where the
# app's map refuses the mistake (the fix turn then follows the refusal). Prints, per kind, refused vs taken by the map.
# Uploads fix turns (train split) + systems.json as the private dataset solidsketch-ai-train-s7-s6fix. No GPU.
# Usage: bash tools/train/stage6/s7fix.sh   (S7_REF = the app branch, default genie-diag; S6_USER = Kaggle user)
set -uo pipefail
cd "$(dirname "$0")/../../.."
R=$PWD; REF=${S7_REF:-genie-diag}; O=$R/build/s7fix; W=$R/build/s7gd; rm -rf "$O"; mkdir -p "$O" logs
git fetch -q origin "$REF:refs/remotes/origin/$REF" || exit 1
rm -rf "$W"; git worktree prune; git worktree add -q --detach "$W" "origin/$REF" || exit 1
echo "$REF at $(git -C "$W" rev-parse --short HEAD)"; cp local.properties "$W/" 2>/dev/null; cd "$W"
sudo apt-get install -y -q poppler-utils > /dev/null
bash scripts/fetch_deps.sh > "$R/logs/s7-fetch_deps.log" 2>&1 && bash scripts/host_jni.sh > "$R/logs/s7-host_jni.log" 2>&1 \
  || { tail -20 "$R/logs/s7-fetch_deps.log" "$R/logs/s7-host_jni.log"; exit 1; }
bash scripts/gradlew.sh -q testDebugUnitTest --tests '*AiMapTest*' > "$R/logs/s7-aimap.log" 2>&1 || { echo "PROBLEM: AiMapTest failed"; grep -E "FAILED|Exception|expected" "$R/logs/s7-aimap.log" | head -30; exit 1; }
echo "AiMapTest: OK"
AI_MISTAKES=tests/ai/factory AI_MISTAKES_OUT=build/s7fix AI_TURNS_NO_GUIDE=1 AI_MISTAKES_KINDS="op swapped,sign flipped,wrong target" \
  bash scripts/gradlew.sh -q testDebugUnitTest --rerun --tests '*AiMistakeFactoryTest.synthetic' -i > "$R/logs/s7fix.log" 2>&1; rc=$?
grep -h "KIND \|synthetic mistake" "$R/logs/s7fix.log" | tail -8
[ $rc = 0 ] || { tail -40 "$R/logs/s7fix.log"; exit 1; }
cp build/s7fix/turns.jsonl build/s7fix/systems.json build/s7fix/mistake_fix_synthetic.jsonl "$O/" 2>/dev/null; cd "$R"; git worktree remove --force "$W" 2>/dev/null
python3 - "$O" <<'PY'
import json, sys, collections
o = sys.argv[1]; keep = [l for l in open(o + "/turns.jsonl", encoding="utf-8")
        if json.loads(l)["kind"] in ("fix:op swapped", "fix:sign flipped", "fix:wrong target") and json.loads(l)["split"] == "train"]
open(o + "/s6fix_turns.jsonl", "w", encoding="utf-8").writelines(keep)
print("S7FIX rows", len(keep), dict(collections.Counter(json.loads(l)["kind"] for l in keep)))
for l in keep[:2]: print("SAMPLE", l[:600])
PY
python3 tools/train/evalsets/leak_gate.py "$O/s6fix_turns.jsonl" || exit 1
n=$(grep -c . "$O/s6fix_turns.jsonl"); [ "$n" -gt 0 ] || { echo "no rows: the map takes these mistakes (nothing to fix after a refusal)"; exit 0; }
[ -n "${S6_USER:-}" ] || { echo "no Kaggle user: not uploaded"; exit 0; }
DS=solidsketch-ai-train-s7-s6fix; M=$O/ds; mkdir -p "$M"; cp "$O/s6fix_turns.jsonl" "$O/systems.json" "$M/"
printf '{"title":"%s","id":"%s/%s","licenses":[{"name":"other"}]}\n' "$DS" "$S6_USER" "$DS" > "$M/dataset-metadata.json"
if kaggle datasets status "$S6_USER/$DS" > /dev/null 2>&1; then kaggle datasets version -p "$M" -m "s6fix turns" -q; else kaggle datasets create -p "$M" -q; fi || { echo "PROBLEM: upload failed"; exit 1; }
echo "UPLOADED $DS"
