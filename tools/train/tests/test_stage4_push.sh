#!/usr/bin/env bash
# stage4.sh (owner 2026-12-09): waits when a dataset is not ready, refuses a mix with overlaps / no skill rows / rows too long, and pushes
# kernel solidsketch-lora-s4 on the s4 dataset from the stage 2 adapter with TIME_H 6.3 and MAXLEN 3584. Fake Kaggle CLI.
# Run: bash tools/train/tests/test_stage4_push.sh
set -uo pipefail
cd "$(dirname "$0")/../../.."
T=$(mktemp -d); trap 'rm -rf "${T:?}" build/kaggle/s4-gate build/kaggle/kernel-solidsketch-lora-s4 build/kaggle/kernel-solidsketch-lora-s4-smoke push.txt' EXIT
mkdir -p "$T/bin" "$T/ds"
mk() { python3 - "$T/ds" "$1" "$2" "$3" <<'PY'
import json, sys
d, ov, sk, long = sys.argv[1], int(sys.argv[2]), int(sys.argv[3]), int(sys.argv[4])
json.dump({"rows": 3200, "problems": [], "leak_final_overlaps": ov, "by_source": {"replay": 616, **({"skill_calls": 300} if sk else {})}}, open(f"{d}/stats.json", "w"))
rows = [{"messages": [{"role": "system", "content": "S" * 3000}, {"role": "user", "content": "u"}, {"role": "assistant", "content": "a"}], "kind": "right"} for _ in range(100)]
for i in range(long): rows[i]["messages"][0]["content"] = "S" * 12000
open(f"{d}/train.jsonl", "w").write("".join(json.dumps(r) + "\n" for r in rows))
PY
}
cat > "$T/bin/kaggle" <<'K'
#!/usr/bin/env bash
case "$1 $2" in
  "datasets status") [ -f "$FAKE/notready" ] && echo running || echo ready;;
  "datasets download") f=$5; cp "$FAKE/ds/$f" "$7/$f";;
  "kernels push") rm -rf "$FAKE/pushed"; cp -r "$4" "$FAKE/pushed"; echo pushed;;
esac
K
printf '#!/bin/sh\n' > "$T/bin/sleep"; chmod +x "$T/bin/kaggle" "$T/bin/sleep"
export PATH="$T/bin:$PATH" FAKE=$T
ok=0; n=0; check() { n=$((n+1)); if eval "$2"; then ok=$((ok+1)); echo "ok   $1"; else echo "FAIL $1"; fi; }
mk 0 1 0; bash tools/train/stage4.sh u > "$T/o1" 2>&1; r1=$?
check "clean mix: pushed, exit 0" '[ $r1 = 0 ] && [ -d "$T/pushed" ]'
check "kernel is solidsketch-lora-s4 on the s4 dataset, evalsets and v1 eval, stage 2 adapter" 'grep -q "u/solidsketch-lora-s4" $T/pushed/kernel-metadata.json && grep -q "u/solidsketch-ai-train-s4" $T/pushed/kernel-metadata.json && grep -q "u/solidsketch-lora-z-final" $T/pushed/kernel-metadata.json && grep -q "u/solidsketch-ai-train\"" $T/pushed/kernel-metadata.json && grep -q "u/solidsketch-evalsets" $T/pushed/kernel-metadata.json'
check "train.py: TRAIN_DS s4, INIT_DS stage 2, all rows, TIME_H 6.3, MAXLEN 3584, full mode" 'grep -q "^TRAIN_DS = \"solidsketch-ai-train-s4\"" $T/pushed/train.py && grep -q "^INIT_DS = \"solidsketch-lora-z-final\"" $T/pushed/train.py && grep -q "^TRAIN_N_SET = 0" $T/pushed/train.py && grep -q "\"TIME_H\": 6.3," $T/pushed/train.py && grep -q "^MAXLEN = 3584;" $T/pushed/train.py && grep -q "^MODE = \"full\"" $T/pushed/train.py'
check "the GRPO adapter (lora-g) is not a source" '! grep -q "lora-g" $T/pushed/kernel-metadata.json'
rm -rf "$T/pushed"; mk 3 1 0; bash tools/train/stage4.sh u > "$T/o2" 2>&1; r2=$?
check "overlaps in the mix: PROBLEM, nothing pushed" '[ $r2 != 0 ] && [ ! -d "$T/pushed" ] && grep -q "leak final overlaps 3" $T/o2'
mk 0 0 0; bash tools/train/stage4.sh u > "$T/o3" 2>&1; r3=$?
check "no skill_calls rows: PROBLEM, nothing pushed" '[ $r3 != 0 ] && [ ! -d "$T/pushed" ] && grep -q "no skill_calls" $T/o3'
mk 0 1 10; bash tools/train/stage4.sh u > "$T/o4" 2>&1; r4=$?
check "10 % of the rows too long: PROBLEM, nothing pushed" '[ $r4 != 0 ] && [ ! -d "$T/pushed" ] && grep -q "may not fit" $T/o4'
mk 0 1 0; touch "$T/notready"; bash tools/train/stage4.sh u > "$T/o5" 2>&1; r5=$?
check "dataset not ready: waits (exit 0), nothing pushed" '[ $r5 = 0 ] && [ ! -d "$T/pushed" ] && grep -q "waits" $T/o5'
rm -f "$T/notready"; MAXLEN_SET=3072 TIME_H_SET=5 bash tools/train/stage4.sh u smoke > "$T/o6" 2>&1
check "MAXLEN_SET / TIME_H_SET override; smoke kernel name" 'grep -q "^MAXLEN = 3072;" $T/pushed/train.py && grep -q "\"TIME_H\": 5," $T/pushed/train.py && grep -q "lora-s4-smoke" $T/pushed/kernel-metadata.json'
echo "stage4 push: $ok/$n"; [ $ok = $n ]
