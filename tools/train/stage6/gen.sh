#!/usr/bin/env bash
# Stage 6 plan A, rejection sampling (owner 2026-12-21): the kept stage 6 adapter (kernel solidsketch-lora-s6, step 412)
# writes 8 samples per trained turn of the stage 6 mix; the checker keeps the ones equal to the app's gold turn.
# gen-smoke: 32 turns (the 4 longest + 28 at random), about 1 h at most, to measure time and memory for the full run.
# Usage: bash tools/train/stage6/gen.sh <user> [gen-smoke|gen]
U=$1; MODE=${2:-gen-smoke}; DS=${S6_DS:-solidsketch-ai-train-s6}; KN=solidsketch-gen-s6${MODE#gen}; pushed=0; T0=$(date +%s)
while :; do
  s=$(kaggle kernels status "$U/$KN" 2>&1 | tr -d '\r' | tail -1); echo "$(date -u +%H:%M) $KN: $s"
  case "$s" in
    *RUNNING*|*QUEUED*) [ $(( $(date +%s) - T0 )) -gt 19000 ] && { echo "still running: look again later"; exit 0; }; sleep 240; continue;;
    *COMPLETE*|*ERROR*|*CANCEL*) if [ "$pushed" = 1 ]; then
        O=build/s6-$KN; rm -rf "$O"; mkdir -p "$O"; kaggle kernels output "$U/$KN" -p "$O" -q > /dev/null 2>&1 || true
        L=$(ls "$O"/*.log 2>/dev/null | head -1); [ -n "$L" ] && grep -E "gen:|GEN|STOP|Error|error|Traceback|started from" "$L" | tail -30
        G=$(find "$O" -name gen.jsonl | head -1)
        [ -n "$G" ] && python3 -c 'import json,sys
for l in list(open(sys.argv[1]))[:3]:
    r=json.loads(l); print("SAMPLE", json.dumps({"kind": r["kind"], "gold": r["gold"][:200], "ok": [s["ok"] for s in r["samples"]], "first": r["samples"][0]["t"][:200]}, ensure_ascii=False))' "$G"
        case "$s" in *COMPLETE*) exit 0;; *) echo "PROBLEM: $KN ended with $s"; exit 1;; esac
      fi;;
  esac
  kaggle kernels list --mine 2>/dev/null | grep -iE "running|queued" && { echo "another kernel is running: wait"; sleep 300; continue; }
  KSRC_SET=solidsketch-lora-s6 INIT_DS=solidsketch-lora-s6 EVALSETS_DS=solidsketch-evalsets TRAIN_N_SET=0 MAXLEN_SET=4096 \
    bash tools/train/push.sh "$U" "$DS" "$KN" "$MODE" || exit 1
  pushed=1; sleep 120
done
