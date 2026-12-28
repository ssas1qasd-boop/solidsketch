#!/usr/bin/env bash
# Owner 2026-12-16: the 1000 role questions (tools/train/stage5/q1000/lora-1000-questions.csv.gz, the same file as the Qualcomm
# test) on Kaggle, on the stage 4 model + the 4 stage 5 role LoRAs BEFORE compression (kernel_q1000.py). One GPU kernel.
# Run: questions dataset up -> push kernel -> wait (time guard ~5.4 h: dispatches itself again) -> on COMPLETE print totals and
# the results csv (gzip + base64 between Q1000-B64 lines, the artifact host is not reachable from where it is read).
set -uo pipefail
cd "$(dirname "$0")/../.."
U=$1; DS=solidsketch-lora-1000q; KN=solidsketch-s5-q1000-bos; P=train-s5-q1000
[ "${Q_STAGE:-5}" = 6 ] && { KN=solidsketch-s6-q1000-roles; P=train-s6-q1000; }   # stage 6 (plan 6-a.3): both role sets on the stage 6 model, choice.json   # run 1 (solidsketch-s5-q1000) had no <bos> at the start of the prompt
 T0=$(date +%s); LIM=$((54 * 360))
D=build/q1000-data; rm -rf "$D"; mkdir -p "$D"; gunzip -c tools/train/stage5/q1000/lora-1000-questions.csv.gz > "$D/lora-1000-questions.csv"
echo "questions file: $(wc -c < "$D/lora-1000-questions.csv") bytes, sha256 $(sha256sum "$D/lora-1000-questions.csv" | cut -c1-16)"
if ! kaggle datasets status "$U/$DS" > /dev/null 2>&1; then
  printf '{"title":"%s","id":"%s/%s","licenses":[{"name":"other"}]}' "$DS" "$U" "$DS" > "$D/dataset-metadata.json"
  kaggle datasets create -p "$D" -q 2>&1 | tail -2
fi
for i in $(seq 30); do d=$(kaggle datasets status "$U/$DS" 2>&1 | tail -1); [ "$d" = ready ] && break; sleep 20; done
echo "dataset $DS: $d"; [ "$d" = ready ] || { echo "PROBLEM: questions dataset not ready"; exit 1; }
again() { echo "time guard: next run"; gh workflow run emulator.yml --ref "$GITHUB_REF_NAME" -f plan=$P && exit 0; echo "PROBLEM: could not dispatch"; exit 1; }
pushed=0
while :; do
  s=$(kaggle kernels status "$U/$KN" 2>&1 | tr -d '\r' | tail -1); echo "$(date -u +%H:%M) $KN: $s"
  case "$s" in
    *COMPLETE*)
      O=build/q1000; rm -rf "$O"; mkdir -p "$O"; kaggle kernels output "$U/$KN" -p "$O" -q > /dev/null 2>&1 || true
      echo "FILES:"; (cd "$O" && ls -la); [ -s "$O/q1000-results.csv" ] || { echo "PROBLEM: no results csv"; exit 1; }
      echo "TOTALS $(cat "$O/q1000-totals.json")"; [ -s "$O/choice.json" ] && echo "CHOICE $(cat "$O/choice.json")"
      echo "Q1000-B64-BEGIN"; gzip -9c "$O/q1000-results.csv" | base64 -w 0; echo; echo "Q1000-B64-END"; exit 0;;
    *RUNNING*|*QUEUED*) [ $(( $(date +%s) - T0 )) -gt $LIM ] && again; sleep 300;;
    *ERROR*|*CANCEL*)
      O=build/q1000; mkdir -p "$O"; kaggle kernels output "$U/$KN" -p "$O" -q > /dev/null 2>&1 || true
      ls -la "$O"; L=$(ls "$O"/*.log 2>/dev/null | head -1); [ -n "$L" ] && tail -c 8000 "$L"
      [ -s "$O/q1000-totals.json" ] && echo "PARTIAL $(cat "$O/q1000-totals.json")"
      [ "$pushed" = 1 ] && { echo "PROBLEM: $KN ended with $s"; exit 1; }
      echo "$KN ended with ERROR before this run (older code): pushing it again once";&
    *[Nn]ot\ [Ff]ound*|*404*|*"Cannot access kernel"*)
      [ "$pushed" = 1 ] && { sleep 60; continue; }
      kaggle kernels list --mine 2>/dev/null | grep -iE "running|queued" && { echo "another kernel is running: wait"; sleep 300; continue; }
      K=build/kaggle/kernel-$KN; rm -rf "$K"; mkdir -p "$K"; cp tools/train/stage5/kernel_q1000.py "$K/"
      KS="\"$U/solidsketch-lora-s4\""; for R in worker retry judge plan; do KS="$KS,\"$U/solidsketch-s5w-stage4-e2b-$R\""; done
      if [ "${Q_STAGE:-5}" = 6 ]; then sed -i 's/^STAGE = 5; /STAGE = 6; /' "$K/kernel_q1000.py"; grep -q "^STAGE = 6; " "$K/kernel_q1000.py" || { echo "PROBLEM: STAGE not set"; exit 1; }
        KS="\"$U/solidsketch-lora-s6b\""; for R in worker retry judge plan; do KS="$KS,\"$U/solidsketch-s5w-stage4-e2b-$R\",\"$U/solidsketch-s6w-$R\""; done; fi
      cat > "$K/kernel-metadata.json" <<JSON
{"id":"$U/$KN","title":"$KN","code_file":"kernel_q1000.py","language":"python","kernel_type":"script",
 "is_private":true,"enable_gpu":true,"enable_internet":true,"machine_shape":"NvidiaTeslaT4",
 "dataset_sources":["$U/$DS"],"model_sources":["google/gemma-4/transformers/gemma-4-e2b-it/1"],"competition_sources":[],"kernel_sources":[$KS]}
JSON
      python3 -c 'import json,sys; json.load(open(sys.argv[1]))' "$K/kernel-metadata.json" || exit 1
      kaggle kernels push -p "$K" --accelerator NvidiaTeslaT4 2>&1 | tail -3; pushed=1; sleep 120;;
    *) echo "PROBLEM: unknown status for $KN"; exit 1;;
  esac
done
