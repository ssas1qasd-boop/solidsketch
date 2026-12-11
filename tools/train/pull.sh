#!/usr/bin/env bash
# AI plan Phase 10 (CI runner, plan=train-pull): the private kernel's status, and its output when it has finished
# (train.log, eval.json; the adapter is uploaded as a CI artifact, never committed). Nothing of the token is printed.
set -uo pipefail
cd "$(dirname "$0")/../.."
U=$(python3 -c 'from kaggle.api.kaggle_api_extended import KaggleApi as K; a=K(); a.authenticate(); print(a.config_values.get("username") or "")')
# owner 2026-12-04: version 1 (solidsketch-lora, trained on data with 6 CS-4L60 exam-answer turns: never for the CS-4L60
# demo, never shipped) and version 2 (solidsketch-lora-v2, clean), side by side on the same 150 held-out turns
for KN in solidsketch-lora solidsketch-lora-v2 solidsketch-lora-f solidsketch-lora-z solidsketch-lora-smoke solidsketch-lora-g-smoke solidsketch-lora-g solidsketch-lora-s4-smoke solidsketch-lora-s4; do  # -g = stage 3 GRPO, -s4 = stage 4 SFT
  echo "== $KN"; kaggle kernels status "$U/$KN" 2>&1 | tee -a status.txt
  # owner 2026-12-04: a running kernel's live log (steps done / total, time left); the CLI's logs command, last 8 KB
  if grep -Eq "/$KN has status \"KernelWorkerStatus.RUNNING" status.txt; then
    timeout 90 kaggle kernels logs -f "$U/$KN" > "live-$KN.raw" 2>&1; tail -c 8000 "live-$KN.raw" > "live-log-$KN.txt"; rm -f "live-$KN.raw"
  fi
  if grep -Eq "/$KN has status \"KernelWorkerStatus.(COMPLETE|ERROR)" status.txt; then
    mkdir -p "kaggle-out/$KN"; kaggle kernels output "$U/$KN" -p "kaggle-out/$KN" 2>&1 | tail -2
    [ -f "kaggle-out/$KN/train.log" ] && tail -40 "kaggle-out/$KN/train.log" > "train-log-$KN.txt"
    [ -f "kaggle-out/$KN/eval.json" ] && cp "kaggle-out/$KN/eval.json" "eval-$KN.txt" && python3 tools/train/samples.py "kaggle-out/$KN/eval.json" > "samples-$KN.txt"
    [ -f "kaggle-out/$KN/curve.json" ] && cp "kaggle-out/$KN/curve.json" "curve-$KN.txt"   # stage 3 GRPO reward curve
    [ -f "kaggle-out/$KN/progress.json" ] && cp "kaggle-out/$KN/progress.json" "progress-$KN.txt"   # resume point (sessions)
    rm -rf "kaggle-out/$KN/resume" kaggle-out/$KN/*.litertlm   # checkpoints and models stay on Kaggle, not in the CI artifact
    for f in export.log export.json export-tool.log; do [ -f "kaggle-out/$KN/$f" ] && cp "kaggle-out/$KN/$f" "$KN-$f.txt"; done   # the checkpoint goes to Kaggle (resume.sh), not into the CI artifact
    [ -f "kaggle-out/$KN/eval_base.json" ] && cp "kaggle-out/$KN/eval_base.json" "eval-base-$KN.txt"   # -> tools/train/eval_base.json
    L="kaggle-out/$KN/$KN.log"; [ -f "$L" ] && python3 -c "import json,sys; d=json.load(open(sys.argv[1])); print(''.join(e.get('data','') for e in d)[-6000:])" "$L" > "kernel-log-$KN.txt" 2>/dev/null
    # a failed kernel: its log tail in the run log itself (the artifact is not always reachable)
    grep -Eq "/$KN has status \"KernelWorkerStatus.ERROR" status.txt && [ -s "kernel-log-$KN.txt" ] && { echo "-- $KN ERROR, error lines:"; python3 -c "import json,sys,re; t=''.join(e.get('data','') for e in json.load(open(sys.argv[1]))); print('\\n'.join([l for l in t.splitlines() if re.search(r'Error|STOP|PROBLEM|Exception', l) and 'elastic' not in l][:40]))" "$L"; echo "-- $KN progress lines:"; python3 -c "import json,sys,re; t=''.join(e.get('data','') for e in json.load(open(sys.argv[1]))); print('\\n'.join([l[:700] for l in t.splitlines() if re.match(r'\\[ *[0-9.]+ min\\]', l)][:60]))" "$L"; echo "-- $KN kernel log tail:"; tail -c 4000 "kernel-log-$KN.txt"; echo; }
    # a finished stage 3 GRPO kernel: its result in the run log too (train.log tail, else the kernel log tail)
    case "$KN" in solidsketch-lora-g*|solidsketch-lora-s4*) grep -Eq "/$KN has status \"KernelWorkerStatus.COMPLETE" status.txt && {
      echo "-- $KN COMPLETE, outputs: $(ls "kaggle-out/$KN" | tr '\n' ' ')"
      if [ -s "train-log-$KN.txt" ]; then echo "-- $KN train.log tail:"; cat "train-log-$KN.txt"; fi
      for f in progress curve; do [ -s "$f-$KN.txt" ] && { echo "-- $KN $f:"; tail -c 1500 "$f-$KN.txt"; echo; }; done
      [ -s "kernel-log-$KN.txt" ] && { echo "-- $KN kernel log tail:"; tail -c 4000 "kernel-log-$KN.txt"; echo; }; };; esac
  fi
done
python3 tools/train/compare.py kaggle-out/solidsketch-lora/eval.json kaggle-out/solidsketch-lora-v2/eval.json | tee compare.txt
# owner 2026-12-05: the smoke run (50 turns, base scored again) on its own table
# owner 2026-12-05: base -> after 2,800 factory rows -> after 2,800 Zero-to-CAD rows on top
[ -f kaggle-out/solidsketch-lora-f/eval.json ] && SS_NAMES="stage 1,stage 2" python3 tools/train/compare.py kaggle-out/solidsketch-lora-f/eval.json $( [ -f kaggle-out/solidsketch-lora-z/eval.json ] && echo kaggle-out/solidsketch-lora-z/eval.json) | tee compare-stages.txt || true
[ -f kaggle-out/solidsketch-lora-smoke/eval.json ] && SS_NAMES="smoke" python3 tools/train/compare.py kaggle-out/solidsketch-lora-smoke/eval.json | tee compare-smoke.txt || true
# owner 2026-12-11: the stage 4 result in the run log itself (the artifact host is not reachable from every session)
[ -f kaggle-out/solidsketch-lora-s4/eval.json ] && { echo "-- stage 4 eval:"; SS_NAMES="stage 4" python3 tools/train/compare.py kaggle-out/solidsketch-lora-s4/eval.json | tee compare-s4.txt; } || true
