#!/usr/bin/env bash
# Owner 2026-12-05: after stage 1, before stage 2: stage 1's adapter -> private dataset solidsketch-lora-f-final, then the
# private CPU kernel solidsketch-export-<which> (tools/train/export/export.py: merge, litert-torch export, CPU check).
# which = trained (default) or base (the same export of the untrained model, a control). Nothing is pushed until stage 1
# is done. The .litertlm is the kernel's output; plan=spot-chat-* with model=<kernel> serves it on the emulator runs.
# Usage: bash tools/train/export.sh <user> [trained|base]     (plan=train-export / train-export-base)
set -euo pipefail
cd "$(dirname "$0")/../.."
U=$1; W=${2:-trained}; F=solidsketch-lora-f; INIT=$F-final; KN=solidsketch-export-$W
SRC=""
if [ "$W" = trained ]; then
  st=$(kaggle kernels status "$U/$F" 2>&1 || true); echo "$st"
  echo "$st" | grep -q 'has status "KernelWorkerStatus.COMPLETE' || { echo "export waits: stage 1 has not ended"; exit 0; }
  O=build/kaggle/out-$F; rm -rf "${O:?}"; mkdir -p "$O"; kaggle kernels output "$U/$F" -p "$O" 2>&1 | tail -2
  P=$(find "$O" -name progress.json | head -1); [ -n "$P" ] || { echo "PROBLEM: no progress.json in stage 1's output"; exit 1; }
  python3 -c 'import json,sys; p=json.load(open(sys.argv[1])); print("stage 1:", p); sys.exit(0 if p["done"] else 1)' "$P" \
    || { echo "export waits: stage 1 is not done (plan=train-resume)"; exit 0; }
  R=$(dirname "$(find "$O" -path '*resume/state.json' | head -1)"); [ -f "$R/adapter_model.safetensors" ] || { echo "PROBLEM: no adapter"; exit 1; }
  A=build/kaggle/init-$F; rm -rf "${A:?}"; mkdir -p "$A"; cp "$R"/adapter_model.safetensors "$R"/adapter_config.json "$A"/
  printf '{"title":"%s","id":"%s/%s","licenses":[{"name":"other"}]}\n' "$INIT" "$U" "$INIT" > "$A/dataset-metadata.json"
  if kaggle datasets status "$U/$INIT" > /dev/null 2>&1; then kaggle datasets version -p "$A" -m "stage 1 adapter" -q 2>&1 | tail -2
  else kaggle datasets create -p "$A" -q 2>&1 | tail -2; fi
  sleep 60; for i in $(seq 1 40); do s=$(kaggle datasets status "$U/$INIT" 2>&1 || true); echo "$INIT: $s"; [ "$s" = ready ] && break; sleep 30; done
  SRC="\"$U/$INIT\""
fi
K=build/kaggle/kernel-$KN; rm -rf "${K:?}"; mkdir -p "$K"
sed 's/^WHICH = "trained"$/WHICH = "'$W'"/' tools/train/export/export.py > "$K/export.py"; grep -q "^WHICH = \"$W\"$" "$K/export.py" || { echo "PROBLEM: WHICH not set"; exit 1; }
cat > "$K/kernel-metadata.json" <<JSON
{"id":"$U/$KN","title":"$KN","code_file":"export.py","language":"python","kernel_type":"script",
 "is_private":true,"enable_gpu":false,"enable_internet":true,
 "dataset_sources":[$SRC],"model_sources":["google/gemma-4/transformers/gemma-4-e2b-it/1"],
 "competition_sources":[],"kernel_sources":[]}
JSON
kaggle kernels push -p "$K" 2>&1 | tail -3 | tee push.txt
