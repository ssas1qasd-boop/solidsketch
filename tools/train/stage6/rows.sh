#!/usr/bin/env bash
# Stage 6 new rows (owner 2026-12-17/18): gold specs (stage6/specs.py) run through the app's real AiAgents (genie-diag)
# with a scripted gold model (Stage6RowsTest.kt), so every row is the app's exact prompt + tool results. The genie-diag
# worktree and its build.gradle patch are temporary and never committed. S6_CTX = context budget (8192, or 12288).
# Prints the rejects, row counts and rough lengths into the log (the artifact host is blocked). No upload yet.
# Usage: bash tools/train/stage6/rows.sh
set -uo pipefail
cd "$(dirname "$0")/../../.."
R=$PWD; O=$R/build/s6rows; W=$R/build/s6gd; mkdir -p "$O" logs
if [ -n "${S6_GENQ:-}" ]; then   # owner 2026-12-21: NEW questions of the same kinds for the 8-sample step (seed 7, about a fifth), none the training specs have
  python3 tools/train/stage6/specs.py "$O/train-specs.jsonl" --seed 6 > /dev/null || exit 1
  python3 tools/train/stage6/specs.py "$O/all.jsonl" --seed 7 --scale 0.2 || exit 1
  python3 - "$O/train-specs.jsonl" "$O/all.jsonl" "$O/specs.jsonl" <<'PY'
import json,sys
seen={json.loads(l)["task"] for l in open(sys.argv[1])}; keep=[l for l in open(sys.argv[2]) if json.loads(l)["task"] not in seen]
open(sys.argv[3],"w").writelines(keep); print("GENQ specs: %d new (dropped %d that the training specs have)" % (len(keep), sum(1 for _ in open(sys.argv[2])) - len(keep)))
PY
else python3 tools/train/stage6/specs.py "$O/specs.jsonl" --seed "${S6_SEED:-6}" || exit 1; fi
REF=${S6_REF:-stage6-scene}   # owner 2026-12-26: the app with the scene tools
python3 tools/train/stage6/specs_scene.py "$O/scene.jsonl" ${S6_GENQ:+--seed 7 --per 40} || exit 1
python3 tools/train/stage6/specs_scene.py "$O/scene_test.jsonl" --test || exit 1
python3 - "$O/specs.jsonl" "$O/scene.jsonl" "$O/scene_test.jsonl" <<'PY0' || exit 1
import json,sys
held={json.loads(l)["task"] for l in open(sys.argv[3])}; add=[l for l in open(sys.argv[2]) if json.loads(l)["task"] not in held]
open(sys.argv[1],"a").writelines(add); print("scene specs added", len(add), "held out test questions", len(held))
PY0
# owner 2026-12-28: S6_GENQ sets: scenetest (the held-out scene questions, to score) or hard (new questions, to sample)
GSET=${S6_GENQ_SET:-scenetest}
[ -n "${S6_GENQ:-}" ] && [ "$GSET" = scenetest ] && cp "$O/scene_test.jsonl" "$O/specs.jsonl"
git fetch -q origin "$REF:refs/remotes/origin/$REF" || exit 1
rm -rf "$W"; git worktree prune; git worktree add -q --detach "$W" "origin/$REF" || exit 1
echo "$REF at $(git -C "$W" rev-parse --short HEAD)"
D=$W/app/src/testDebug/java/com/solidsketchapp/app/ai; mkdir -p "$D"; cp tools/train/stage6/Stage6RowsTest.kt "$D/"
sed -i "/systemProperty 'ss.root'/a\\    System.getenv().each { k, v -> if (k.startsWith('S6_')) systemProperty k.toLowerCase().replace('_', '.'), v }" "$W/app/build.gradle"
grep -n "S6_" "$W/app/build.gradle" || { echo "build.gradle patch failed"; exit 1; }
cp local.properties "$W/" 2>/dev/null
cd "$W"
bash scripts/fetch_deps.sh > "$R/logs/s6-fetch_deps.log" 2>&1 && bash scripts/host_jni.sh > "$R/logs/s6-host_jni.log" 2>&1 \
  || { tail -20 "$R/logs/s6-fetch_deps.log" "$R/logs/s6-host_jni.log"; exit 1; }
export S6_SPECS=$O/specs.jsonl S6_OUT=$O/rows.jsonl S6_REJECTS=$O/rejects.jsonl S6_CTX=${S6_CTX:-8192}
bash scripts/gradlew.sh -q testDebugUnitTest --tests '*Stage6RowsTest.rows' > "$R/logs/s6-rows.log" 2>&1; rc=$?
grep -h "STAGE6 ROWS" "$R/logs/s6-rows.log" app/build/test-results/testDebugUnitTest/*Stage6RowsTest*.xml 2>/dev/null | head -3
if [ $rc != 0 ] || [ ! -s "$S6_OUT" ]; then
  echo "== recorder failed (rc $rc)"; tail -60 "$R/logs/s6-rows.log"
  python3 - <<'PY'
import glob,re
for f in glob.glob("app/build/test-results/testDebugUnitTest/*Stage6RowsTest*.xml"):
    t=open(f,errors="replace").read(); m=re.search(r"<failure[^>]*>(.*?)</failure>",t,re.S)
    print((m.group(1) if m else t)[:4000])
PY
  exit 1; fi
cd "$R"
python3 - "$O" <<'PY'
import json,sys,collections
o=sys.argv[1]; rows=[json.loads(l) for l in open(o+"/rows.jsonl")]
rej=[json.loads(l) for l in open(o+"/rejects.jsonl")] if __import__("os").path.exists(o+"/rejects.jsonl") else []
k=collections.Counter(r["kind"] for r in rows); print("ROWS", len(rows), dict(k))
ch=sorted(sum(len(m["content"]) for m in r["messages"]) for r in rows)
q=lambda p: ch[min(len(ch)-1,int(p*len(ch)))]
print("CHARS p50 %d p90 %d max %d (tokens ~ chars/3.5 for mixed EN/AR)" % (q(.5),q(.9),ch[-1]))
print("REJECTS", len(rej), dict(collections.Counter(r["id"].split("-")[1] for r in rej)))
why=collections.Counter((r.get("why") or r.get("reason") or "?")[:90] for r in rej)
for w,n in why.most_common(25): print(" %4d %s" % (n,w))
for r in rej[:12]: print("  REJ", json.dumps(r,ensure_ascii=False)[:600])
print("SAMPLE", json.dumps(rows[0],ensure_ascii=False)[-1500:])
PY
python3 tools/train/evalsets/leak_gate.py "$O/rows.jsonl" || exit 1
git worktree remove --force "$W" 2>/dev/null
if [ -n "${S6_GENQ:-}" ]; then   # the 8-sample questions: the recorded rows alone, as train.jsonl of solidsketch-gen-s6-q (never a training set)
  [ -n "${S6_USER:-}" ] || { echo "no Kaggle user: not uploaded"; exit 0; }
  Q=$O/genq; DS=solidsketch-gen-s6b-q; [ "$GSET" = scenetest ] && DS=solidsketch-gen-s6-scenetest; rm -rf "$Q"; mkdir -p "$Q"; cp "$O/rows.jsonl" "$Q/train.jsonl"
  printf '{"title":"%s","id":"%s/%s","licenses":[{"name":"other"}]}\n' "$DS" "$S6_USER" "$DS" > "$Q/dataset-metadata.json"
  if kaggle datasets status "$S6_USER/$DS" > /dev/null 2>&1; then kaggle datasets version -p "$Q" -m "gen questions" -q; else kaggle datasets create -p "$Q" -q; fi || { echo "PROBLEM: upload failed"; exit 1; }
  echo "UPLOADED $DS: $(kaggle datasets status "$S6_USER/$DS" 2>&1 | tail -1)"; exit 0
fi
# Mix ~1:1 with the stage 4 replay (owner plan) and upload the private dataset the stage 6 LoRA trains on (train.jsonl only:
# the kernel's eval rows come from solidsketch-ai-train and the dev / Zero-to-CAD sets from solidsketch-evalsets).
[ "${S6_UPLOAD:-1}" = 1 ] || { echo "dry run (S6_UPLOAD=0): rows not uploaded"; exit 0; }
[ -n "${S6_USER:-}" ] || { echo "no Kaggle user: rows not uploaded"; exit 0; }
M=$O/mix; mkdir -p "$M/in"; kaggle datasets download "$S6_USER/solidsketch-ai-train-s4" -f train.jsonl -p "$M/in" -q > /dev/null 2>&1
[ -s "$M/in/train.jsonl" ] || { [ -s "$M/in/train.jsonl.zip" ] && (cd "$M/in" && unzip -oq train.jsonl.zip); }
[ -s "$M/in/train.jsonl" ] || { echo "PROBLEM: no stage 4 replay rows"; exit 1; }
python3 - "$O/rows.jsonl" "$M/in/train.jsonl" "$M/train.jsonl" <<'PY2'
import json,random,sys
rows=[l for l in open(sys.argv[1]) if l.strip()]; old=[l for l in open(sys.argv[2]) if l.strip()]
# owner 2026-12-26: warm start from the stage 6 adapter, so: every scene-tool row, as many stage 6 rows again (recorded now,
# on the new prompt) and half as many stage 4 replay rows
SC={"smooth","fieldLine","groove","ringGroove","opening","mountain","material","studioView","lens"}
r=random.Random(6); new=[l for l in rows if json.loads(l)["kind"] in SC]; rest=[l for l in rows if json.loads(l)["kind"] not in SC]
# owner 2026-12-28: the 4,500-row mix failed the gate (dev 263/300): replay everything, as the stage 6 run did
rep=rest+old; mix=new+rep; r.shuffle(mix)
open(sys.argv[3],"w").writelines(x if x.endswith("\n") else x+"\n" for x in mix)
print("MIX new %d + replay %d (of %d) = %d rows" % (len(new), len(rep), len(old), len(mix)))
PY2
python3 tools/train/evalsets/leak_gate.py "$M/train.jsonl" || exit 1
DS=solidsketch-ai-train-s6c; rm -rf "$M/in"   # a new dataset: the old stage 6 rows stay as they were
printf '{"title":"%s","id":"%s/%s","licenses":[{"name":"other"}]}\n' "$DS" "$S6_USER" "$DS" > "$M/dataset-metadata.json"
if kaggle datasets status "$S6_USER/$DS" > /dev/null 2>&1; then kaggle datasets version -p "$M" -m "stage 6 rows $(git -C "$R" rev-parse --short HEAD)" -q
else kaggle datasets create -p "$M" -q; fi || { echo "PROBLEM: upload failed"; exit 1; }
echo "UPLOADED $DS: $(kaggle datasets status "$S6_USER/$DS" 2>&1 | tail -1)"
