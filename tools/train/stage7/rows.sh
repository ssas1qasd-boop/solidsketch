#!/usr/bin/env bash
# Stage 7 rows (owner 2026-12-19): specs from outside sources (stage7/specs_ext.py, see stage7/README.md) recorded through the
# app's real AiAgents on genie-diag (Stage7RowsTest.kt = the stage 6 recorder plus hexBolt / hexNut / subtractKeep), the same
# way as stage6/rows.sh. No Kaggle: the rows are pushed back to this branch (tools/train/stage7/out/) for review.
# Usage: bash tools/train/stage7/rows.sh
set -uo pipefail
cd "$(dirname "$0")/../../.."
R=$PWD; O=$R/build/s7rows; W=$R/build/s7gd; mkdir -p "$O" logs
python3 tools/train/stage7/specs_ext.py "$O/specs.jsonl" --seed "${S7_SEED:-7}" || exit 1
git fetch -q origin genie-diag:refs/remotes/origin/genie-diag || exit 1
rm -rf "$W"; git worktree prune; git worktree add -q --detach "$W" origin/genie-diag || exit 1
GD=$(git -C "$W" rev-parse --short HEAD); echo "genie-diag at $GD"
D=$W/app/src/testDebug/java/com/solidsketchapp/app/ai; mkdir -p "$D"; cp tools/train/stage7/Stage7RowsTest.kt "$D/"
sed -i "/systemProperty 'ss.root'/a\\    System.getenv().each { k, v -> if (k.startsWith('S6_')) systemProperty k.toLowerCase().replace('_', '.'), v }" "$W/app/build.gradle"
grep -q "S6_" "$W/app/build.gradle" || { echo "build.gradle patch failed"; exit 1; }
cp local.properties "$W/" 2>/dev/null
cd "$W"
bash scripts/fetch_deps.sh > "$R/logs/s7-fetch_deps.log" 2>&1 && bash scripts/host_jni.sh > "$R/logs/s7-host_jni.log" 2>&1 \
  || { tail -20 "$R/logs/s7-fetch_deps.log" "$R/logs/s7-host_jni.log"; exit 1; }
export S6_SPECS=$O/specs.jsonl S6_OUT=$O/rows.jsonl S6_REJECTS=$O/rejects.jsonl S6_CTX=${S6_CTX:-8192}
bash scripts/gradlew.sh -q testDebugUnitTest --tests '*Stage7RowsTest.rows' > "$R/logs/s7-rows.log" 2>&1; rc=$?
grep -h "STAGE7 ROWS" "$R/logs/s7-rows.log" app/build/test-results/testDebugUnitTest/*Stage7RowsTest*.xml 2>/dev/null | head -3
if [ $rc != 0 ] || [ ! -s "$S6_OUT" ]; then echo "== recorder failed (rc $rc)"; tail -80 "$R/logs/s7-rows.log"; exit 1; fi
cd "$R"; git worktree remove --force "$W" 2>/dev/null
python3 tools/train/stage7/check.py "$O" | tee "$O/summary.txt" || exit 1
python3 tools/train/evalsets/leak_gate.py "$O/rows.jsonl" | tee -a "$O/summary.txt"; [ "${PIPESTATUS[0]}" = 0 ] || exit 1
echo "genie-diag $GD, branch $(git rev-parse --short HEAD)" >> "$O/summary.txt"
# hand the rows back on this branch (the artifact host is blocked from the work machine)
mkdir -p tools/train/stage7/out && cp "$O/specs.jsonl" "$O/summary.txt" "$O/rejects.jsonl" tools/train/stage7/out/ 2>/dev/null
gzip -9c "$O/rows.jsonl" > tools/train/stage7/out/rows.jsonl.gz
git config user.name "stage7 rows bot"; git config user.email "noreply@github.com"
git add -f tools/train/stage7/out && git commit -qm "stage 7: recorded rows (genie-diag $GD)" && git push -q origin "HEAD:${GITHUB_REF_NAME:-stage7-data}" && echo "PUSHED rows to ${GITHUB_REF_NAME:-stage7-data}"
