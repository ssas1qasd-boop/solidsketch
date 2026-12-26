#!/usr/bin/env bash
# Before the stage 7 app check goes into genie-diag (owner 2026-12-22 "انقله"): the app's AI unit tests on genie-diag as it
# is and on genie-diag + the check (APPCHECK_NEW, default gd-merge), test by test; plus the factory maps (clean maps 24/24).
# Nothing is uploaded. No GPU. Prints APPCHECK OK only when the new ref fails no test that passes on the base.
set -uo pipefail
cd "$(dirname "$0")/../../.."
R=$PWD; NEW=${APPCHECK_NEW:-stage6-scene}; mkdir -p logs; sudo apt-get install -y -q poppler-utils > /dev/null
for ref in genie-diag "$NEW"; do
  W=$R/build/ac-$ref; git fetch -q origin "$ref:refs/remotes/origin/$ref" || exit 1
  rm -rf "$W"; git worktree prune; git worktree add -q --detach "$W" "origin/$ref" || exit 1
  echo "$ref at $(git -C "$W" rev-parse --short HEAD)"; cp local.properties "$W/" 2>/dev/null
  ( cd "$W" && bash scripts/fetch_deps.sh > "$R/logs/ac-$ref-deps.log" 2>&1 && bash scripts/host_jni.sh > "$R/logs/ac-$ref-jni.log" 2>&1 ) || { tail -20 "$R/logs/ac-$ref-deps.log" "$R/logs/ac-$ref-jni.log"; exit 1; }
  ( cd "$W" && bash scripts/gradlew.sh -q testDebugUnitTest --continue --tests 'com.solidsketchapp.app.ai.*' > "$R/logs/ac-$ref-tests.log" 2>&1 ); echo "$ref tests rc $?"; grep -E "^e:|error:|What went wrong" -A2 "$R/logs/ac-$ref-tests.log" | head -40
  rm -rf "$R/build/ac-$ref-xml"; cp -r "$W/app/build/test-results/testDebugUnitTest" "$R/build/ac-$ref-xml" 2>/dev/null; grep -E " FAILED$" "$R/logs/ac-$ref-tests.log" | head -20
  ( cd "$W" && AI_MISTAKES=tests/ai/factory AI_MISTAKES_OUT=build/acf bash scripts/gradlew.sh -q testDebugUnitTest --rerun --tests '*AiMistakeFactoryTest.synthetic' -i > "$R/logs/ac-$ref-factory.log" 2>&1 ); echo "$ref factory rc $?"
  grep -h "synthetic mistake" "$R/logs/ac-$ref-factory.log" | tail -1
  python3 - "$R/build/ac-$ref-xml" "$R/build/ac-$ref.json" <<'PY'
import sys, glob, json, xml.etree.ElementTree as ET
res = {}
for f in glob.glob(sys.argv[1] + "/*.xml"):
    for tc in ET.parse(f).getroot().iter("testcase"):
        k = tc.get("classname") + "." + tc.get("name")
        res[k] = "skip" if tc.find("skipped") is not None else ("fail" if tc.find("failure") is not None or tc.find("error") is not None else "pass")
json.dump(res, open(sys.argv[2], "w"))
c = {s: list(res.values()).count(s) for s in ("pass", "fail", "skip")}; print("tests", c)
PY
done
python3 - "$R/build/ac-genie-diag.json" "$R/build/ac-$NEW.json" <<'PY'
import sys, json
a, b = json.load(open(sys.argv[1])), json.load(open(sys.argv[2]))
worse = [k for k in b if b[k] == "fail" and a.get(k) == "pass"]; better = [k for k in b if b[k] == "pass" and a.get(k) == "fail"]
print("base fails:", [k for k in a if a[k] == "fail"][:20])
print("new fails that pass on base:", worse); print("fixed:", better)
print("APPCHECK OK" if not worse and len(b) >= len(a) and len(a) > 5 else "PROBLEM: the check breaks tests")
PY
