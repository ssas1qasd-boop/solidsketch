#!/usr/bin/env bash
# export.sh with a fake Kaggle CLI: nothing until stage 1 is done; then stage 1's adapter becomes a dataset and the CPU
# export kernel is pushed on it; the base control needs no stage 1. Run: bash tools/train/tests/test_export.sh
set -uo pipefail
cd "$(dirname "$0")/../../.."
T=$(mktemp -d); trap 'rm -rf "${T:?}"' EXIT
mkdir -p "$T/bin"; cat > "$T/bin/kaggle" <<'K'
#!/usr/bin/env bash
echo "kaggle $*" >> "$FAKE/calls"
case "$1 $2" in
  "kernels status") echo "u/f has status \"$(cat "$FAKE/status")\"";;
  "kernels output") d=$5; mkdir -p "$d/resume"; echo "{\"seen\": 2800, \"of\": 2800, \"done\": $(cat "$FAKE/done")}" > "$d/progress.json"
                    echo A > "$d/resume/adapter_model.safetensors"; echo '{}' > "$d/resume/adapter_config.json"; echo '{}' > "$d/resume/state.json";;
  "datasets status") echo ready;;
  "datasets version"|"datasets create") ls "$4" > "$FAKE/ds";;
  "kernels push") cp "$4/export.py" "$FAKE/pushed.py"; cp "$4/kernel-metadata.json" "$FAKE/meta.json";;
esac
K
chmod +x "$T/bin/kaggle"; printf '#!/bin/sh\n' > "$T/bin/sleep"; chmod +x "$T/bin/sleep"
export FAKE=$T PATH="$T/bin:$PATH"; ok=0; n=0
check() { n=$((n+1)); if eval "$2"; then ok=$((ok+1)); else echo "FAIL: $1"; fi; }
echo 'KernelWorkerStatus.RUNNING' > "$T/status"; echo false > "$T/done"
bash tools/train/export.sh u > "$T/o1" 2>&1; check "stage 1 running: waits" '[ ! -f "$T/pushed.py" ] && grep -q "export waits" "$T/o1"'
echo 'KernelWorkerStatus.COMPLETE' > "$T/status"
bash tools/train/export.sh u > "$T/o2" 2>&1; check "not done: waits" '[ ! -f "$T/pushed.py" ]'
echo true > "$T/done"
bash tools/train/export.sh u > "$T/o3" 2>&1 || cat "$T/o3"
check "trained export pushed on the adapter, CPU" 'grep -q "^WHICH = \"trained\"$" "$T/pushed.py" && grep -q "\"u/solidsketch-lora-f-final\"" "$T/meta.json" && grep -q "\"enable_gpu\":false" "$T/meta.json" && grep -q adapter_model "$T/ds"'
rm -f "$T/pushed.py"; echo 'KernelWorkerStatus.RUNNING' > "$T/status"
bash tools/train/export.sh u base > "$T/o4" 2>&1 || cat "$T/o4"
check "base control: no stage 1 needed" 'grep -q "^WHICH = \"base\"$" "$T/pushed.py" && grep -q "\"dataset_sources\":\[\]" "$T/meta.json" && grep -q "solidsketch-export-base" "$T/meta.json"'
rm -f push.txt; rm -rf build/kaggle/out-solidsketch-lora-f build/kaggle/init-solidsketch-lora-f build/kaggle/kernel-solidsketch-export-*
echo "export: $ok/$n"; [ $ok = $n ]
