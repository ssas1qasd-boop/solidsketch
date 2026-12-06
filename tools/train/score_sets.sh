#!/usr/bin/env bash
# Review 2026-12-06 eval item f (stage 4 prep, plan=train-score-sets, NOT dispatched by the review agent): pushes the private
# Kaggle kernel solidsketch-score-sets (tools/train/kernel/score.py) that answers the frozen dev set (+ test with SCORE_TEST=1,
# final report only) with base, stage 1, 2, 3 and 4 - each stage only when its adapter datasets exist - then
# tools/train/evalsets/tables.py makes the per-kind tables from its answers/ (plan=train-pull-scores is the next step).
# Never runs while another GPU kernel of ours runs (weekly quota; the owner's rule: never two Kaggle GPU kernels at once).
# Usage: bash tools/train/score_sets.sh <user>    Env: SCORE_TEST=1, STAGE4_DS=<stage 4 adapter dataset>
set -euo pipefail
cd "$(dirname "$0")/../.."
U=$1; KN=solidsketch-score-sets
for k in solidsketch-lora-z solidsketch-lora-g solidsketch-lora-g-smoke; do
  kaggle kernels status "$U/$k" 2>&1 | grep -qE 'KernelWorkerStatus\.(RUNNING|QUEUED)' && { echo "waits: $k runs (one GPU kernel at a time)"; exit 0; }
done
kaggle datasets status "$U/solidsketch-evalsets" > /dev/null 2>&1 || { echo "PROBLEM: no dataset solidsketch-evalsets (plan=train-evalsets first)"; exit 1; }
have() { kaggle datasets status "$U/$1" > /dev/null 2>&1; }
ST='{"base": []'; SRC="\"$U/solidsketch-evalsets\""
add() {   # <stage> <dataset>...: the stage only when all its datasets exist
  local s=$1; shift; for d in "$@"; do have "$d" || { echo "skip $s: no dataset $d"; return 0; }; done
  local l; l=$(printf '"%s",' "$@"); ST="$ST, \"$s\": [${l%,}]"
  for d in "$@"; do case "$SRC" in *"/$d\""*) ;; *) SRC="$SRC,\"$U/$d\"";; esac; done
}
add stage1 solidsketch-lora-f-final
add stage2 solidsketch-lora-z-final
add stage3 solidsketch-lora-z-final solidsketch-lora-g-final
[ -z "${STAGE4_DS:-}" ] || add stage4 $STAGE4_DS
ST="$ST}"; echo "stages: $ST"
K=build/kaggle/kernel-$KN; rm -rf "${K:?}"; mkdir -p "$K"
python3 - tools/train/kernel/score.py "$K/score.py" "$ST" "${SCORE_TEST:-0}" <<'PY'
import json, sys
src, out, st, test = sys.argv[1:5]; s = open(src, encoding="utf-8").read(); json.loads(st)
assert s.count('\nSTAGES = {"base": []}') == 1 and s.count("\nSCORE_TEST = False") == 1
s = s.replace('\nSTAGES = {"base": []}', f"\nSTAGES = {st}").replace("\nSCORE_TEST = False", f"\nSCORE_TEST = {test == '1'}")
open(out, "w", encoding="utf-8").write(s)
PY
python3 -m py_compile "$K/score.py"
cat > "$K/kernel-metadata.json" <<JSON
{"id":"$U/$KN","title":"$KN","code_file":"score.py","language":"python","kernel_type":"script",
 "is_private":true,"enable_gpu":true,"enable_internet":true,"machine_shape":"NvidiaTeslaT4",
 "dataset_sources":[$SRC],"model_sources":["google/gemma-4/transformers/gemma-4-e2b-it/1"],"competition_sources":[],"kernel_sources":[]}
JSON
[ "${SCORE_SETS_DRY:-}" = 1 ] && { echo "dry run: $K"; exit 0; }
kaggle kernels push -p "$K" --accelerator NvidiaTeslaT4 2>&1 | tail -3 | tee push.txt
