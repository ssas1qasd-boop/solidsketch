#!/usr/bin/env bash
# Stage 6 main LoRA (owner 2026-12-17, /mnt/project-files plan stage6-kaggle-training-plan.md): starts from the stage 4 adapter
# (private dataset solidsketch-lora-s4-final), lr 5e-5, MAXLEN 4096, 5 scored checkpoints (dev 300 + Zero-to-CAD 100 each),
# the best one kept; gate 269 / 76 (GATE.txt FAIL = nothing after it runs). One Kaggle GPU kernel at a time.
# smoke: 96 rows of the stage 6 mix, small eval, no gate, rows that do not fit are reported (checks the kernel code).
# full:  the stage 6 mix (S6_DS, default solidsketch-ai-train-s6), any row longer than MAXLEN stops the run before training.
# dpo-smoke / dpo (stage 6 plan B, owner 2026-12-21): DPO on the gen pairs from the kept stage 6 adapter (kernel output
# solidsketch-lora-s6), lr 1e-5, beta 0.1; kept only if its best checkpoint reaches the stage 6 result (263 / 78, the s6b result the owner accepted 2026-12-28).
# Usage: bash tools/train/stage6/lora.sh <user> [smoke|full|dpo-smoke|dpo]
set -uo pipefail
cd "$(dirname "$0")/../../.."
U=$1; MODE=${2:-smoke}; INIT=solidsketch-lora-s4-final
LR=5e-5; unset KSRC_SET EXTRA_DS_SET
if [ "$MODE" = smoke ]; then DS=${S6_DS:-solidsketch-ai-train-s6}; KN=solidsketch-lora-s6-smoke; GD=0; GZ=0; LF=0
elif [ "$MODE" = full ]; then DS=${S6_DS:-solidsketch-ai-train-s6c}; KN=solidsketch-lora-s6c; GD=269; GZ=76; LF=1
  # owner 2026-12-26 (scene tools): go on from the stage 6 adapter (kept kernel output, dev 272 / z2c 79)
  INIT=solidsketch-lora-s6; export KSRC_SET=solidsketch-lora-s6
else DS=solidsketch-ai-train-s6c; KN=solidsketch-$MODE-s6; KN=${KN/dpo-smoke-s6/dpo-s6-smoke}; INIT=solidsketch-lora-s6b; LR=1e-5; LF=0
  GD=263; GZ=78; [ "$MODE" = dpo-smoke ] && { GD=0; GZ=0; }; export KSRC_SET=solidsketch-lora-s6b EXTRA_DS_SET=""
  for d in solidsketch-gen-s6b-q solidsketch-gen-s6b-out solidsketch-gen-s6b-train-out; do kaggle datasets status "$U/$d" > /dev/null 2>&1 && EXTRA_DS_SET="$EXTRA_DS_SET $d"; done
  echo "dpo inputs:$EXTRA_DS_SET"; fi
FULLISH=0; { [ "$MODE" = full ] || [ "$MODE" = dpo ]; } && FULLISH=1
T0=$(date +%s); LIM=$((54 * 360)); pushed=0
while :; do
  s=$(kaggle kernels status "$U/$KN" 2>&1 | tr -d '\r' | tail -1); echo "$(date -u +%H:%M) $KN: $s"
  case "$s" in
    *COMPLETE*|*ERROR*|*CANCEL*)
      if [ "$pushed" = 0 ] && [ -z "${S6_PULL_ONLY:-}" ] && { [ "$FULLISH" = 0 ] || ! echo "$s" | grep -q COMPLETE; }; then echo "older $KN run ($s): pushing again"; s=new; fi   # full: an older run that ended in ERROR/CANCEL (e.g. the Dec 18 length stop) starts over; a COMPLETE one resumes
      if [ "$s" != new ]; then
        O=build/s6-$KN; rm -rf "$O"; mkdir -p "$O"; kaggle kernels output "$U/$KN" -p "$O" -q > /dev/null 2>&1 || true
        find "$O" -path '*/resume' -prune -o -name '*.safetensors' -print | head -3
        echo "== GATE"; cat "$O/GATE.txt" 2>/dev/null || echo "(no GATE.txt)"
        echo "== LOG (training rows, checkpoints, errors)"; L=$(ls "$O"/*.log 2>/dev/null | head -1)
        [ -n "$L" ] && grep -E "training rows|too long|checkpoint|GATE|STOP|Error|error|Traceback|File |eval |s/step|done" "$L" | tail -60
        [ -n "$L" ] && echo "== LOG TAIL" && tail -c 3000 "$L"
        [ -s "$O/eval.json" ] && python3 -c 'import json,sys; r=json.load(open(sys.argv[1])); print("EVAL", json.dumps({k: r.get(k) for k in ("ckpts","best","rows","steps","train_s_per_step")}))' "$O/eval.json"
        B=$(find "$O" -path '*/best/eval_best.json' | head -1)   # stage 7 learns from stage 6 (README 5): every miss of the kept checkpoint, test data, never trained on
        [ -n "$B" ] && python3 - "$B" <<'PY'
import json, sys
def same(a, b):
    try: return json.loads(a) == json.loads(b)
    except Exception: return a.strip() == b.strip()
e = json.load(open(sys.argv[1]))
for part in ("dev", "z2c"):
    rows = (e.get(part) or {}).get("rows") or []; miss = [r for r in rows if not same(r["got"], r["want"])]
    print(f"S6MISS-COUNT {part} {len(miss)} of {len(rows)} (step {e.get('step')})")
    for i, r in enumerate(rows):
        if not same(r["got"], r["want"]): print("S6MISS", json.dumps({"set": part, "i": i, **r}, ensure_ascii=False))
PY
        if [ "$FULLISH" = 1 ] && [ ! -s "$O/GATE.txt" ] && echo "$s" | grep -q COMPLETE; then   # session ended, training not done
          export EVALSETS_DS=solidsketch-evalsets MAXLEN_SET=4096 LR_SET=$LR TIME_H_SET=6.3 CKPTS_SET=5 GATE_DEV_SET=$GD GATE_Z2C_SET=$GZ LEN_FAIL_SET=$LF
          bash tools/train/resume.sh "$U" "$DS" "$KN" "$MODE" || exit 1; pushed=1; sleep 120; continue
        fi
        case "$s" in *COMPLETE*) exit 0;; *) echo "PROBLEM: $KN ended with $s"; exit 1;; esac
      fi;&
    *[Nn]ot\ [Ff]ound*|*404*|*"Cannot access kernel"*|new)
      [ "$pushed" = 1 ] && { sleep 60; continue; }
      kaggle kernels list --mine 2>/dev/null | grep -iE "running|queued" && { echo "another kernel is running: wait"; sleep 300; continue; }
      for d in $DS solidsketch-evalsets; do echo "$d: $(kaggle datasets status "$U/$d" 2>&1 | tail -1)"; done
      EVALSETS_DS=solidsketch-evalsets TRAIN_N_SET=0 INIT_DS=$INIT MAXLEN_SET=4096 LR_SET=$LR TIME_H_SET=6.3 \
        SMOKE_TIME_H_SET=1.25 CKPTS_SET=5 GATE_DEV_SET=$GD GATE_Z2C_SET=$GZ LEN_FAIL_SET=$LF bash tools/train/push.sh "$U" "$DS" "$KN" "$MODE" || exit 1
      pushed=1; sleep 120;;
    *RUNNING*|*QUEUED*) [ $(( $(date +%s) - T0 )) -gt $LIM ] && { P=train-s6-full; [ "$MODE" = smoke ] && P=train-s6-smoke-pull; [ "${MODE#dpo}" != "$MODE" ] && P=train-s6-$MODE
      echo "time guard: next run $P"; gh workflow run emulator.yml --ref "${GITHUB_REF_NAME:-stage6}" -f plan=$P && exit 0; echo "PROBLEM: could not dispatch"; exit 1; }; sleep 240;;
    *) echo "PROBLEM: unknown status for $KN"; exit 1;;
  esac
done
