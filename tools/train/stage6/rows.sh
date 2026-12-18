#!/usr/bin/env bash
# Stage 6 new rows (owner 2026-12-17/18): gold specs (stage6/specs.py) run through the app's real AiAgents (genie-diag)
# with a scripted gold model (Stage6RowsTest.kt), so every row is the app's exact prompt + tool results. The genie-diag
# worktree and its build.gradle patch are temporary and never committed. S6_CTX = context budget (8192, or 12288).
# Prints the rejects, row counts and rough lengths into the log (the artifact host is blocked). No upload yet.
# Usage: bash tools/train/stage6/rows.sh
set -uo pipefail
cd "$(dirname "$0")/../../.."
R=$PWD; O=$R/build/s6rows; W=$R/build/s6gd; mkdir -p "$O" logs
python3 tools/train/stage6/specs.py "$O/specs.jsonl" --seed "${S6_SEED:-6}" || exit 1
git fetch -q origin genie-diag:refs/remotes/origin/genie-diag || exit 1
rm -rf "$W"; git worktree prune; git worktree add -q --detach "$W" origin/genie-diag || exit 1
echo "genie-diag at $(git -C "$W" rev-parse --short HEAD)"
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
git worktree remove --force "$W" 2>/dev/null; true
