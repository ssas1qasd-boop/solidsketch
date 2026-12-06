#!/usr/bin/env bash
# Owner 2026-12-05: stage 2 = 2,800 Zero-to-CAD rows on top of stage 1 (2,800 factory rows, kernel solidsketch-lora-f).
# When stage 1's training is done: its last resume point (the adapter) becomes the private dataset solidsketch-lora-f-final,
# the Zero-to-CAD turns of the z2c-turns CI run (Z2C_TURNS_RUN) become the private dataset solidsketch-ai-train-z2c (mix.py,
# fixes capped as for the factory), and kernel solidsketch-lora-z is pushed on them (INIT_DS = the stage 1 adapter).
# Scored on the same 150 held-out turns as every version. Safe to run any time: nothing is pushed until stage 1 is done.
# Usage: Z2C_TURNS_RUN=<run id> bash tools/train/stage2.sh <user>     (plan=train-stage2)
set -euo pipefail
cd "$(dirname "$0")/../.."
U=$1; F=solidsketch-lora-f; INIT=$F-final; DS=solidsketch-ai-train-z2c; KN=solidsketch-lora-z
: "${Z2C_TURNS_RUN:?set Z2C_TURNS_RUN to the z2c-turns run id}"
st=$(kaggle kernels status "$U/$F" 2>&1 || true); echo "$st"
echo "$st" | grep -q 'has status "KernelWorkerStatus.COMPLETE' || { echo "stage 2 waits: stage 1 has not ended"; exit 0; }
O=build/kaggle/out-$F; rm -rf "${O:?}"; mkdir -p "$O"; kaggle kernels output "$U/$F" -p "$O" 2>&1 | tail -2
P=$(find "$O" -name progress.json | head -1); [ -n "$P" ] || { echo "PROBLEM: no progress.json in stage 1's output"; exit 1; }
python3 -c 'import json,sys; p=json.load(open(sys.argv[1])); print("stage 1:", p); sys.exit(0 if p["done"] else 1)' "$P" \
  || { echo "stage 2 waits: stage 1 is not done (plan=train-resume goes on with it)"; exit 0; }
R=$(dirname "$(find "$O" -path '*resume/state.json' | head -1)"); [ -f "$R/adapter_model.safetensors" ] || { echo "PROBLEM: no adapter in stage 1's output"; exit 1; }
up() {   # <dir> <slug>: a private dataset, created or a new version, then wait until Kaggle has it ready
  printf '{"title":"%s","id":"%s/%s","licenses":[{"name":"other"}]}\n' "$2" "$U" "$2" > "$1/dataset-metadata.json"
  if kaggle datasets status "$U/$2" > /dev/null 2>&1; then kaggle datasets version -p "$1" -m "stage 2 $(git rev-parse --short HEAD)" -q 2>&1 | tail -2
  else kaggle datasets create -p "$1" -q 2>&1 | tail -2; fi
  sleep 60; for i in $(seq 1 40); do s=$(kaggle datasets status "$U/$2" 2>&1 || true); echo "$2: $s"; [ "$s" = ready ] && break; sleep 30; done
}
A=build/kaggle/init-$F; rm -rf "${A:?}"; mkdir -p "$A"; cp "$R"/adapter_model.safetensors "$R"/adapter_config.json "$A"/; up "$A" "$INIT"
Z=build/z2c/stage2; rm -rf "${Z:?}"; mkdir -p "$Z/in" "$Z/shards"; echo '{}' > "$Z/in/systems.json"; : > "$Z/in/turns.jsonl"
gh run download "$Z2C_TURNS_RUN" -p 'z2c-turns-[0-9]*' -D "$Z/shards" || { echo "PROBLEM: z2c turns download"; exit 1; }
# owner 2026-12-05: the four new factory mistake kinds (tools/train/new_kinds.sh, NEW_KINDS_DIR) join the Zero-to-CAD turns
python3 tools/z2c/merge_turns.py "$Z/in" "$Z"/shards/z2c-turns-*/build/z2c/turns ${NEW_KINDS_DIR:+"$NEW_KINDS_DIR"}
python3 tools/z2c/turns_summary.py "$Z"/shards/z2c-turns-*/build/z2c/turns
# review 2026-12-06: the CS-4L60 exam gate of run.sh, here too (Zero-to-CAD + new kinds turns)
for x in $(grep -l "^exclude:.*CS-4L60" app/src/debug/assets/ai/skills/*/SKILL.md | xargs -n1 dirname | xargs -n1 basename); do
  grep -q "\"sample\": *\"$x\"" "$Z/in/turns.jsonl" && { echo "PROBLEM: exam gate: $x is in the stage 2 turns"; exit 1; }; done
python3 tools/train/mix.py "$Z/in" "$Z/mix" | tail -6
# owner 2026-12-05 17:48: replay ~25 % stage 1 factory rows (dataset solidsketch-ai-train-v2, train split) against
# forgetting; stage2_mix.py writes exactly N rows (Zero-to-CAD + new kinds + replay), so the kernel's pick() keeps them all
N=${STAGE2_N:-2800}; S1=build/kaggle/stage1-train; rm -rf "${S1:?}"; mkdir -p "$S1"
kaggle datasets download "$U/solidsketch-ai-train-v2" -f train.jsonl -p "$S1" -q > /dev/null 2>&1 || true
[ -f "$S1/train.jsonl.zip" ] && (cd "$S1" && unzip -q -o train.jsonl.zip && rm train.jsonl.zip)
[ -s "$S1/train.jsonl" ] || { echo "PROBLEM: stage 1 rows (solidsketch-ai-train-v2 train.jsonl) for the replay"; exit 1; }
cp "$Z/mix/mix.md" "$Z/mix.md.0"; python3 tools/train/stage2_mix.py "$Z/mix" "$S1/train.jsonl" "$Z/final" "$N" 0.25 300 || exit 1
cat "$Z/mix.md.0" "$Z/final/mix.md" > "$Z/final/mix.full.md"
python3 tools/train/evalsets/leak_gate.py "$Z/final/train.jsonl" || exit 1   # review 2026-12-06: frozen dev/test sets
n=$(wc -l < "$Z/final/train.jsonl"); [ "$n" -ge "$N" ] || echo "note: only $n rows in stage 2's mix: all of them are trained"
D=build/kaggle/data-z2c; rm -rf "${D:?}"; mkdir -p "$D"; cp "$Z"/final/train.jsonl "$Z"/mix/eval.jsonl "$D"/; cp "$Z/final/mix.full.md" "$D/mix.md"; up "$D" "$DS"
TRAIN_N_SET=$N INIT_DS=$INIT bash tools/train/push.sh "$U" "$DS" "$KN"
