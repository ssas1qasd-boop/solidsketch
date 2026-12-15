#!/usr/bin/env bash
# Owner 2026-12-13: the 4 stage 5 role LoRAs (worker, retry, judge, plan) on OUR stage 4 model (base stage4-e2b = Gemma 4 E2B
# with the solidsketch-lora-s4 adapter merged in), so they can be combined with the stage 4 model later. ONE Kaggle GPU kernel at a
# time, in order. Each run: per role, COMPLETE -> its eval.json is saved (s5-role-<role>.txt); RUNNING / QUEUED -> wait;
# not there yet -> push it (scored before AND after training) and wait; ERROR -> log tail, stop red. Time guard ~5.4 h: the run
# dispatches itself again (emulator.yml plan=train-s5-roles) and ends; the chain stops by itself when all 4 are COMPLETE.
# Usage: bash tools/train/stage5_roles_chain.sh <kaggle user>     (plan=train-s5-roles)
set -uo pipefail
cd "$(dirname "$0")/../.."
U=$1; B=stage4-e2b; T0=$(date +%s); LIM=$((54 * 360))
echo "== our kernels now:"; kaggle kernels list --mine --page-size 20 2>&1 | head -25
d=$(kaggle datasets status "$U/solidsketch-ai-train-s5w" 2>&1 | tail -1); echo "dataset solidsketch-ai-train-s5w: $d"; [ "$d" = ready ] || { echo "PROBLEM: the role data is not ready"; exit 1; }
again() { echo "time guard: next chain run"; gh workflow run emulator.yml --ref "$GITHUB_REF_NAME" -f plan=train-s5-roles && exit 0
  echo "PROBLEM: could not dispatch the next chain run"; exit 1; }
for R in worker retry judge plan; do
  KN=solidsketch-s5w-$B-$R; pushed=0
  while :; do
    s=$(kaggle kernels status "$U/$KN" 2>&1 | tr -d '\r' | tail -1); echo "$(date -u +%H:%M) $KN: $s"
    case "$s" in
      *COMPLETE*)
        O=build/s5r/$R; rm -rf "$O"; mkdir -p "$O"; kaggle kernels output "$U/$KN" -p "$O" -q > /dev/null 2>&1 || true
        [ -s "$O/eval.json" ] || { echo "PROBLEM: $KN complete but no eval.json"; ls -la "$O"; exit 1; }
        cp "$O/eval.json" "s5-role-$R.txt"; [ -s "$O/progress.json" ] && cp "$O/progress.json" "s5-role-$R-progress.txt"
        D=build/s5d; if [ ! -d "$D" ]; then mkdir -p "$D"; kaggle datasets download "$U/solidsketch-ai-train-s5w" -p "$D" --unzip 2>&1 | tail -2; fi
        EV=$(find "$D" -path "*roles-gemma4-e2b/${R}_eval.jsonl" | head -1); echo "eval rows: ${EV:-not found}"
        echo "FILES $KN:"; (cd "$O" && find . -maxdepth 2 -type f | sort | head -20)
        python3 tools/train/stage5_report.py "$O/eval.json" "${EV:-none}" | tee -a s5-roles-summary.txt
        break;;
      *RUNNING*|*QUEUED*) [ $(( $(date +%s) - T0 )) -gt $LIM ] && again; sleep 300;;
      *ERROR*|*CANCEL*)
        O=build/s5r/$R; mkdir -p "$O"; kaggle kernels output "$U/$KN" -p "$O" -q > /dev/null 2>&1 || true
        ls "$O"; L=$(ls "$O"/*.log 2>/dev/null | head -1); [ -n "$L" ] && tail -c 6000 "$L" > "s5-role-$R-error.txt" && cat "s5-role-$R-error.txt"
        [ "$pushed" = 1 ] && { echo "PROBLEM: $KN ended with $s"; exit 1; }
        echo "$KN ended with ERROR before this run (older code): pushing it again once"; pushed=0;&
      *[Nn]ot\ [Ff]ound*|*404*|*"Cannot access kernel"*)
        [ "$pushed" = 1 ] && { sleep 60; continue; }
        EVAL_BEFORE=1 bash tools/train/stage5_push_worker.sh "$U" "$B" "$R" 2>&1 | tee -a s5-roles-push.txt; rc=${PIPESTATUS[0]}
        grep -q PROBLEM s5-roles-push.txt && rc=1; [ "$rc" = 0 ] || { echo "PROBLEM: push of $KN failed"; exit 1; }
        pushed=1; sleep 120;;
      *) echo "PROBLEM: unknown status for $KN"; exit 1;;
    esac
  done
done
echo "all 4 role LoRAs on the stage 4 model are COMPLETE"; cat s5-roles-summary.txt
# owner 2026-12-13: then the main stage 5 model (tools/train/stage5_main.sh), one GPU kernel at a time like the roles
KN=solidsketch-lora-s5; pushed=0
while :; do
  s=$(kaggle kernels status "$U/$KN" 2>&1 | tr -d '\r' | tail -1); echo "$(date -u +%H:%M) $KN: $s"
  case "$s" in
    *COMPLETE*)
      O=build/s5m; rm -rf "$O"; mkdir -p "$O"; kaggle kernels output "$U/$KN" -p "$O" -q > /dev/null 2>&1 || true
      [ -s "$O/eval.json" ] || { echo "PROBLEM: $KN complete but no eval.json"; ls -la "$O"; exit 1; }
      echo "FILES $KN:"; (cd "$O" && find . -maxdepth 2 -type f | sort | head -20)
      cp "$O/eval.json" s5-main-eval.txt; [ -s "$O/progress.json" ] && cp "$O/progress.json" s5-main-progress.txt
      python3 -c 'import json,sys; e=json.load(open(sys.argv[1])); t=e.get("trained") or {}; print("RESULT main:", {k: v for k, v in e.items() if k not in ("trained", "base")}, "trained exact", t.get("exact"), "of", t.get("n"), "z2c", (e.get("z2c") or t.get("z2c")))' "$O/eval.json" | tee -a s5-roles-summary.txt
      DE=build/s5e; if [ ! -d "$DE" ]; then mkdir -p "$DE"; kaggle datasets download "$U/solidsketch-evalsets" -p "$DE" --unzip 2>&1 | tail -2; fi
      DV=$(find "$DE" -name dev.jsonl | head -1); echo "dev rows: ${DV:-not found}"
      python3 tools/train/stage5_main_report.py "$O/eval.json" "${DV:-none}" | tee -a s5-roles-summary.txt
      echo "stage 5 done: 4 role LoRAs + the main model"; exit 0;;
    *RUNNING*|*QUEUED*) [ $(( $(date +%s) - T0 )) -gt $LIM ] && again; sleep 300;;
    *ERROR*|*CANCEL*)
      O=build/s5m; mkdir -p "$O"; kaggle kernels output "$U/$KN" -p "$O" -q > /dev/null 2>&1 || true
      L=$(ls "$O"/*.log 2>/dev/null | head -1); [ -n "$L" ] && tail -c 6000 "$L" > s5-main-error.txt && cat s5-main-error.txt
      echo "PROBLEM: $KN ended with $s"; exit 1;;
    *[Nn]ot\ [Ff]ound*|*404*|*"Cannot access kernel"*)
      [ "$pushed" = 1 ] && { sleep 60; continue; }
      d=$(kaggle datasets status "$U/solidsketch-ai-train-s5" 2>&1 | tail -1); [ "$d" = ready ] || { echo "PROBLEM: the stage 5 mix (plan=train-s5-main-data) is not on Kaggle: $d"; exit 1; }
      bash tools/train/stage5_main.sh "$U" 2>&1 | tee -a s5-main-push.txt; rc=${PIPESTATUS[0]}
      grep -q PROBLEM s5-main-push.txt && rc=1; [ "$rc" = 0 ] || { echo "PROBLEM: push of $KN failed"; exit 1; }
      pushed=1; sleep 120;;
    *) echo "PROBLEM: unknown status for $KN"; exit 1;;
  esac
done
