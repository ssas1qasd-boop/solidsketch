#!/usr/bin/env bash
# Stage 6 role LoRAs (owner 2026-12-17, plan section 5 and 6-a): worker, retry, judge, plan on the stage 6 model (the
# solidsketch-lora-s6b best checkpoint merged), each going on from its stage 5 LoRA, on solidsketch-ai-train-s6-roles
# (roles_data.sh), 5 scored checkpoints on the role's eval rows, the best kept. ONE Kaggle GPU kernel at a time, in order;
# then the 1000 questions with both role sets (stage5_q1000.sh, Q_STAGE=6) and choice.json (the fallback rule).
# Time guard ~5.4 h: dispatches itself again (plan=train-s6-roles). Usage: bash tools/train/stage6/roles_chain.sh <user>
set -uo pipefail
cd "$(dirname "$0")/../../.."
U=$1; T0=$(date +%s); LIM=$((54 * 360))
d=$(kaggle datasets status "$U/solidsketch-ai-train-s6-roles" 2>&1 | tail -1); echo "dataset solidsketch-ai-train-s6-roles: $d"; [ "$d" = ready ] || { echo "PROBLEM: the role data is not ready (plan=train-s6-roles-data)"; exit 1; }
again() { echo "time guard: next chain run"; gh workflow run emulator.yml --ref "${GITHUB_REF_NAME:-stage6}" -f plan=train-s6-roles && exit 0; echo "PROBLEM: could not dispatch"; exit 1; }
for R in worker retry judge plan; do
  KN=solidsketch-s6w-$R; pushed=0
  while :; do
    s=$(kaggle kernels status "$U/$KN" 2>&1 | tr -d '\r' | tail -1); echo "$(date -u +%H:%M) $KN: $s"
    case "$s" in
      *COMPLETE*) O=build/s6r/$R; rm -rf "$O"; mkdir -p "$O"; kaggle kernels output "$U/$KN" -p "$O" -q > /dev/null 2>&1 || true
        [ -s "$O/eval.json" ] || { echo "PROBLEM: $KN complete but no eval.json"; exit 1; }
        python3 -c 'import json,sys; e=json.load(open(sys.argv[1])); print("ROLE", e["role"], e["exact"], "of", e["of"], "checkpoints", e.get("ckpts"))' "$O/eval.json"; break;;
      *RUNNING*|*QUEUED*) [ $(( $(date +%s) - T0 )) -gt $LIM ] && again; sleep 300;;
      *ERROR*|*CANCEL*) O=build/s6r/$R; mkdir -p "$O"; kaggle kernels output "$U/$KN" -p "$O" -q > /dev/null 2>&1 || true
        L=$(ls "$O"/*.log 2>/dev/null | head -1); [ -n "$L" ] && tail -c 6000 "$L"
        [ "$pushed" = 1 ] && { echo "PROBLEM: $KN ended with $s"; exit 1; }; echo "$KN ended with $s before this run: pushing it again once";&
      *[Nn]ot\ [Ff]ound*|*404*|*"Cannot access kernel"*)
        [ "$pushed" = 1 ] && { sleep 60; continue; }
        kaggle kernels list --mine 2>/dev/null | grep -iE "running|queued" && { echo "another kernel is running: wait"; sleep 300; continue; }
        bash tools/train/stage5_push_worker.sh "$U" stage6-e2b "$R" || { echo "PROBLEM: push of $KN failed"; exit 1; }
        pushed=1; sleep 120;;
      *) echo "PROBLEM: unknown status for $KN"; exit 1;;
    esac
  done
done
echo "all 4 stage 6 role LoRAs are COMPLETE: the 1000 questions with both role sets"
Q_STAGE=6 bash tools/train/stage5_q1000.sh "$U"
