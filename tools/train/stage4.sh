#!/usr/bin/env bash
# Owner 2026-12-09 (stage 3 closed, option c): stage 4 = SFT on the stage 4 mix (private dataset solidsketch-ai-train-s4: 3,200 rows
# with skill_calls) starting from the STAGE 2 adapter (dataset solidsketch-lora-z-final, made by stage3.sh); the GRPO model is not used.
# Kernel solidsketch-lora-s4 (train.py through push.sh, both T4s). Gates before anything is pushed: the dataset is ready and its stats.json
# says 0 final overlaps, no problem, the skill_calls rows are in; the rows fit the sequence length (estimate, chars / 3).
# Full-run time guard: train.py stops at TIME_H - 30 min (6.3 h session -> training ends at 5.8 h, then eval + save) and the next session
# goes on with plan=train-resume (push.sh checkpoint dataset). MAXLEN 3584: recipe Result turns of the skill rows are about 600 tokens longer
# than the old rows (MAXLEN_SET=3072 to go back). Scored at the end by train.py: 150 held-out + Zero-to-CAD 100; then train-score-sets,
# train-export, the chat test (spot-chat) and the load_skill check (docs/ai/STAGE4-TRAIN.md).
# Usage: bash tools/train/stage4.sh <user> [full|smoke]       (plan=train-stage4)
set -euo pipefail
cd "$(dirname "$0")/../.."
U=$1; MODE=${2:-full}; DS=solidsketch-ai-train-s4; INIT=solidsketch-lora-z-final; KN=solidsketch-lora-s4; [ "$MODE" = smoke ] && KN=$KN-smoke
: "${TIME_H_SET:=6.3}" "${MAXLEN_SET:=3584}"; export TIME_H_SET MAXLEN_SET
for d in $DS $INIT; do s=$(kaggle datasets status "$U/$d" 2>&1 || true); echo "$d: $s"; [ "$s" = ready ] || { echo "stage 4 waits: dataset $d is not ready"; exit 0; }; done
G=build/kaggle/s4-gate; rm -rf "${G:?}"; mkdir -p "$G"
for f in stats.json train.jsonl; do
  kaggle datasets download "$U/$DS" -f "$f" -p "$G" -q > /dev/null 2>&1 || true
  [ -f "$G/$f.zip" ] && (cd "$G" && unzip -q -o "$f.zip" && rm "$f.zip"); [ -s "$G/$f" ] || { echo "PROBLEM: $DS/$f"; exit 1; }
done
python3 - "$G/stats.json" "$G/train.jsonl" "$MAXLEN_SET" <<'PY' || exit 1
import json, sys
st = json.load(open(sys.argv[1])); n = 0; over = 0; cont = 0; maxlen = int(sys.argv[3])
bad = []
if st.get("problems"): bad.append(f"mix problems {st['problems']}")
if st.get("leak_final_overlaps") != 0: bad.append(f"leak final overlaps {st.get('leak_final_overlaps')}")
if not (st.get("by_source") or {}).get("skill_calls"): bad.append("no skill_calls rows in the mix")
for l in open(sys.argv[2], encoding="utf-8"):
    if not l.strip(): continue
    r = json.loads(l); n += 1
    est = sum(len(m["content"]) for m in r["messages"]) / 3.0     # conservative: 3 characters per token
    if est > maxlen: over += 1; cont += r.get("kind") == "skill:continue"
print(f"stage 4 gate: {n} rows, by source {st.get('by_source')}, leak overlaps {st.get('leak_final_overlaps')}, {over} rows estimated over {maxlen} tokens ({cont} skill:continue)")
if n and over / n > 0.03: bad.append(f"{over} of {n} rows may not fit {maxlen} tokens")
if bad: print("PROBLEM: stage 4 gate: " + "; ".join(bad)); sys.exit(1)
PY
EVALSETS_DS=solidsketch-evalsets TRAIN_N_SET=0 INIT_DS=$INIT bash tools/train/push.sh "$U" "$DS" "$KN" "$MODE"
