#!/usr/bin/env bash
# compare.py names the columns from SS_NAMES (stage 1 / stage 2) and keeps the v1 exam-answer note to the v1/v2 table only.
set -uo pipefail
cd "$(dirname "$0")/../../.."
T=$(mktemp -d); trap 'rm -rf "${T:?}"' EXIT
r='{"exact": 1, "n": 2, "by_kind": {"fix": [1, 2]}}'; echo "{\"base\": $r, \"trained\": $r}" > "$T/e.json"
SS_NAMES="stage 1" python3 tools/train/compare.py "$T/e.json" > "$T/o" 2>&1
ok=0; grep -q "| Kind | Base | stage 1 |" "$T/o" && ! grep -q "v1" "$T/o" && ok=1
python3 tools/train/compare.py "$T/e.json" | grep -q "v1 was trained" && ok=$((ok+1))
echo "compare names: $ok/2"; [ $ok = 2 ]
