#!/usr/bin/env bash
# stage4_data.sh glue with a fake Kaggle CLI and ready turn dirs (S4_TEST_TURNS): downloads stages 1-2 rows and the 150
# held-out turns, builds the mix, uploads solidsketch-ai-train-s4 with train.jsonl / grpo_pool.jsonl / mix.md; a missing
# input or a failed gate uploads nothing. Run: bash tools/train/tests/test_stage4_data.sh
set -uo pipefail
cd "$(dirname "$0")/../../.."
T=$(mktemp -d); trap 'rm -rf "${T:?}" build/s4 build/s4-in build/ai_train_s4howto stage4-mix.md stage4-mix.txt' EXIT
python3 - "$T" <<'PY'
import json, os, sys
T = sys.argv[1]
def turn(s, k, i): return {"sample": s, "split": "train", "kind": k, "sys": "s1", "prompt": f"{s} {k} {i}", "answer": f'{{"a":"{s}{i}"}}'}
ts = [turn(f"plate/{k:03d}", "right", i) for k in range(200) for i in range(3)] + [turn(f"z2c/u{k:04d}", "right", i) for k in range(900) for i in range(3)]
os.makedirs(f"{T}/turns"); json.dump({"s1": "SYS"}, open(f"{T}/turns/systems.json", "w"))
open(f"{T}/turns/turns.jsonl", "w").write("".join(json.dumps(t) + "\n" for t in ts))
m = lambda t: {"messages": [{"role": "user", "content": "SYS\n\n" + t["prompt"]}, {"role": "assistant", "content": t["answer"]}], "kind": t["kind"], "sample": t["sample"]}
os.makedirs(f"{T}/ds")
open(f"{T}/ds/v2.jsonl", "w").write("".join(json.dumps(m(t)) + "\n" for t in ts[:300]))
open(f"{T}/ds/z2c.jsonl", "w").write("".join(json.dumps(m(t)) + "\n" for t in ts[600:900]))
open(f"{T}/ds/eval.jsonl", "w").write("".join(json.dumps(m(t)) + "\n" for t in ts[300:330]))
for f in ("dev.jsonl", "test.jsonl"): open(f"{T}/ds/{f}", "w").write("".join(json.dumps(m(t)) + "\n" for t in ts[330:340]))
PY
mkdir -p "$T/bin"; cat > "$T/bin/kaggle" <<'K'
#!/usr/bin/env bash
case "$1 $2" in
  "datasets download") src=""; case "$3" in */solidsketch-ai-train-v2) src=v2.jsonl;; */solidsketch-ai-train-z2c) src=z2c.jsonl;; */solidsketch-ai-train) src=eval.jsonl;; */solidsketch-evalsets) src=$5;; esac
                       [ -n "$src" ] && [ ! -f "$FAKE/missing-$src" ] && cp "$FAKE/ds/$src" "$7/$5";;
  "datasets status") echo ready;;
  "datasets version"|"datasets create") ls "$4" > "$FAKE/uploaded"; grep -o '"id":"[^"]*"' "$4/dataset-metadata.json" >> "$FAKE/uploaded";;
esac
K
printf '#!/bin/sh\n' > "$T/bin/sleep"; chmod +x "$T/bin/kaggle" "$T/bin/sleep"
export PATH="$T/bin:$PATH" FAKE=$T Z2C_TURNS_RUN=1 S4_TEST_TURNS="$T/turns"
ok=0; n=0; check() { n=$((n+1)); if eval "$2"; then ok=$((ok+1)); echo "ok   $1"; else echo "FAIL $1"; fi; }
bash tools/train/stage4_data.sh u > "$T/o1" 2>&1; r1=$?
check "builds and uploads solidsketch-ai-train-s4" '[ $r1 = 0 ] && grep -q "u/solidsketch-ai-train-s4" "$T/uploaded"'
check "upload holds train, grpo pool, mix.md, stats, config" 'for f in train.jsonl grpo_pool.jsonl mix.md stats.json config.json weak_kinds.json; do grep -qx $f "$T/uploaded" || exit 1; done'
check "mix.md in the artifact" '[ -s stage4-mix.md ] && grep -q "Stage 4 training mix" stage4-mix.md'
check "leak gate ran" 'grep -q "leak gate: OK" "$T/o1"'
check "leak report with 0 overlaps (dev / test texts used)" 'grep -q "final check: 0 overlaps" "$T/o1" && grep -q "dev 300" "$T/o1"'
rm -f "$T/uploaded"; touch "$T/missing-z2c.jsonl"
bash tools/train/stage4_data.sh u > "$T/o2" 2>&1; r2=$?
check "a missing input stops, nothing uploaded" '[ $r2 != 0 ] && [ ! -f "$T/uploaded" ] && grep -q "PROBLEM: solidsketch-ai-train-z2c/train.jsonl" "$T/o2"'
echo "stage4 data: $ok/$n"; [ $ok = $n ]
