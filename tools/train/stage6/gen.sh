#!/usr/bin/env bash
# Stage 6 plan A, rejection sampling (owner 2026-12-21): the kept stage 6 adapter (kernel solidsketch-lora-s6, step 412)
# writes 8 samples per trained turn of the stage 6 mix; the checker keeps the ones equal to the app's gold turn.
# gen-smoke: 32 turns (the 4 longest + 28 at random), to measure time and memory.
# gen (owner 2026-12-21: NEW questions of the stage 6 kinds first, rows.sh S6_GENQ=1 -> solidsketch-gen-s6-q, then every trained
# turn of solidsketch-ai-train-s6, ~72 GPU h over weeks): 6 h sessions; after each one the
# session's gen.jsonl is added to the private dataset solidsketch-gen-s6b-out, and the next session skips those turns.
# When Kaggle refuses a push (weekly GPU quota) it stops; dispatching train-s6-gen again after the quota renews goes on.
# Usage: bash tools/train/stage6/gen.sh <user> [gen-smoke|gen]
U=$1; MODE=${2:-gen-smoke}; DS=solidsketch-ai-train-s6c; KN=solidsketch-gen-s6-smoke; GO=
# owner 2026-12-28: the model to go on from is solidsketch-lora-s6b (step 113). gen-smoke = score the held-out scene-tool
# questions with it (kernel mode gen-test, one greedy answer each).
A=solidsketch-lora-s6b
[ "$MODE" = gen-smoke ] && { MODE=gen-test; DS=solidsketch-gen-s6-scenetest; KN=solidsketch-gen-s6b-test; }
phase() {   # owner 2026-12-21 ("3"): the new questions first, then every trained turn; a DONE file in an out dataset ends its phase
  if ! kaggle datasets files "$U/solidsketch-gen-s6b-out" 2>/dev/null | grep -q DONE; then DS=solidsketch-gen-s6b-q; KN=solidsketch-gen-s6b; GO=solidsketch-gen-s6b-out
  elif ! kaggle datasets files "$U/solidsketch-gen-s6b-train-out" 2>/dev/null | grep -q DONE; then DS=solidsketch-ai-train-s6c; KN=solidsketch-gen-s6b-train; GO=solidsketch-gen-s6b-train-out
  else echo "GEN DONE: both phases (new questions and every trained turn) have their samples"; exit 0; fi; echo "phase: $DS -> $GO"; }
[ "$MODE" = gen ] && phase
pushed=0; T0=$(date +%s); W=build/s6-gen-out
if [ "$MODE" = gen ]; then kaggle datasets files "$U/$DS" > /dev/null 2>&1 || { echo "PROBLEM: dataset $DS not found"; exit 1; }; fi
again() { gh workflow run emulator.yml --ref "${GITHUB_REF_NAME:-stage6}" -f plan=train-s6-gen && echo "next job dispatched" && exit 0; echo "PROBLEM: could not dispatch"; exit 1; }
out_ds() {   # $1 = a new part to add (or nothing: create the dataset with an empty part)
  rm -rf "$W"; mkdir -p "$W"
  if kaggle datasets status "$U/$GO" > /dev/null 2>&1; then
    kaggle datasets download "$U/$GO" -p "$W" -q --unzip > /dev/null 2>&1 || { echo "PROBLEM: could not read $GO"; return 1; }
    find "$W" -mindepth 2 -name '*.jsonl' -exec mv {} "$W/" \;
  else : > "$W/part-0000.jsonl"; fi
  [ -n "${1:-}" ] && cp "$1" "$W/part-$(date -u +%Y%m%d%H%M).jsonl"; [ -n "${2:-}" ] && echo done > "$W/DONE"
  printf '{"title":"%s","id":"%s/%s","licenses":[{"name":"other"}]}\n' "$GO" "$U" "$GO" > "$W/dataset-metadata.json"
  if kaggle datasets status "$U/$GO" > /dev/null 2>&1; then kaggle datasets version -p "$W" -m "gen part" -q; else kaggle datasets create -p "$W" -q; fi || { echo "PROBLEM: upload failed"; return 1; }
  for i in $(seq 1 40); do [ "$(kaggle datasets status "$U/$GO" 2>&1 | tail -1)" = ready ] && break; sleep 30; done
  echo "$GO: $(cat "$W"/part-*.jsonl | python3 -c 'import json,sys; print(len({json.loads(l)["gi"] for l in sys.stdin if l.strip()}))') turns written so far"
}
while :; do
  s=$(kaggle kernels status "$U/$KN" 2>&1 | tr -d '\r' | tail -1); echo "$(date -u +%H:%M) $KN: $s"
  case "$s" in
    *RUNNING*|*QUEUED*) [ $(( $(date +%s) - T0 )) -gt 19000 ] && { [ "$MODE" = gen ] && again; exit 0; }
      pushed=1; sleep 240; continue;;   # a session pushed by an earlier job: watch it
    *COMPLETE*|*ERROR*|*CANCEL*) if [ "$pushed" = 1 ] || { [ "$MODE" = gen ] && echo "$s" | grep -q COMPLETE; }; then   # gen: a session that ended while no job watched is merged too (a part added twice is harmless: the kernel counts each turn once)
        O=build/s6-$KN; rm -rf "$O"; mkdir -p "$O"; kaggle kernels output "$U/$KN" -p "$O" -q > /dev/null 2>&1 || true
        L=$(ls "$O"/*.log 2>/dev/null | head -1); [ -n "$L" ] && grep -E "gen:|GEN|STOP|Error|error|Traceback|started from" "$L" | tail -20
        G=$(find "$O" -name gen.jsonl | head -1)
        if [ "$MODE" = gen ]; then
          F=$(find "$O" -name gen_summary.json | head -1); left=$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1])).get("left_after"))' "$F" 2>/dev/null || echo "")
          [ -s "$G" ] && { out_ds "$G" $([ "$left" = 0 ] && echo last) || exit 1; }
          [ "$left" = 0 ] && { echo "PHASE DONE: $GO"; phase; pushed=0; continue; }
          case "$s" in *COMPLETE*) echo "left: $left turns; next session"; pushed=0;; *) echo "PROBLEM: $KN ended with $s (dispatch train-s6-gen again to restart the session)"; exit 1;; esac
        else
          [ -n "$G" ] && grep -hE "SCENE|GEN " "$L" | cut -c1-900
          case "$s" in *COMPLETE*) exit 0;; *) echo "PROBLEM: $KN ended with $s"; exit 1;; esac
        fi
      fi;;
  esac
  [ $(( $(date +%s) - T0 )) -gt 19000 ] && { [ "$MODE" = gen ] && again; exit 0; }
  kaggle kernels list --mine 2>/dev/null | grep -iE "running|queued" && { echo "another kernel is running: wait"; sleep 300; continue; }
  [ "$MODE" = gen ] && ! kaggle datasets status "$U/$GO" > /dev/null 2>&1 && { out_ds || exit 1; }
  r=$(KSRC_SET=$A INIT_DS=$A EVALSETS_DS=solidsketch-evalsets TRAIN_N_SET=0 MAXLEN_SET=4096 \
    EXTRA_DS_SET=$([ "$MODE" = gen ] && echo $GO) bash tools/train/push.sh "$U" "$DS" "$KN" "$MODE" 2>&1); rc=$?; echo "$r"
  echo "$r" | grep -qiE "quota|exceed|limit" && { echo "GPU QUOTA: Kaggle refused the session; dispatch train-s6-gen after the quota renews"; exit 0; }
  [ $rc = 0 ] || exit 1
  pushed=1; sleep 120
done
