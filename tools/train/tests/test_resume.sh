#!/usr/bin/env bash
# resume.sh with a fake Kaggle CLI: a session that ended mid-way is pushed again on its checkpoint dataset (RESUME_DS set,
# the dataset attached); a running kernel or a finished training is left alone. Run: bash tools/train/tests/test_resume.sh
set -uo pipefail
cd "$(dirname "$0")/../../.."
T=$(mktemp -d); trap 'rm -rf "${T:?}"' EXIT
mkdir -p "$T/bin"; cat > "$T/bin/kaggle" <<'K'
#!/usr/bin/env bash
echo "kaggle $*" >> "$FAKE/calls"
case "$1 $2" in
  "kernels status") echo "u/k has status \"$(cat "$FAKE/status")\"";;
  "kernels output") d=$5; mkdir -p "$d/resume"; echo "{\"seen\": 40, \"of\": 96, \"step\": 5, \"sessions\": 1, \"done\": $(cat "$FAKE/done"), \"train_n\": 2800, \"init_ds\": \"f-final\"}" > "$d/progress.json"
                    : > "$d/resume/adapter_model.safetensors"; : > "$d/resume/opt.pt"; echo '{}' > "$d/resume/state.json";;
  "datasets status") [ -f "$FAKE/ds" ] && echo ready || { echo "404"; exit 1; };;
  "datasets create") touch "$FAKE/ds";;
  "kernels push") cp "$4/train.py" "$FAKE/pushed.py"; cp "$4/kernel-metadata.json" "$FAKE/meta.json";;
esac
K
chmod +x "$T/bin/kaggle"; printf '#!/bin/sh\n' > "$T/bin/sleep"; chmod +x "$T/bin/sleep"
export FAKE=$T PATH="$T/bin:$PATH"; ok=0; n=0
check() { n=$((n+1)); if eval "$2"; then ok=$((ok+1)); else echo "FAIL: $1"; fi; }
echo 'KernelWorkerStatus.RUNNING' > "$T/status"; echo false > "$T/done"
bash tools/train/resume.sh u ds k > "$T/out1" 2>&1
check "running: not pushed" '[ ! -f "$T/pushed.py" ] && grep -q "not resumed" "$T/out1"'
echo 'KernelWorkerStatus.COMPLETE' > "$T/status"; echo true > "$T/done"
bash tools/train/resume.sh u ds k > "$T/out2" 2>&1
check "done: not pushed" '[ ! -f "$T/pushed.py" ] && grep -q "training done" "$T/out2"'
echo false > "$T/done"
bash tools/train/resume.sh u ds k > "$T/out3" 2>&1
check "mid-way: pushed on the checkpoint" 'grep -q "^RESUME_DS = \"k-ckpt\"$" "$T/pushed.py" && grep -q "\"u/k-ckpt\"" "$T/meta.json" && grep -q "^MODE = \"full\"$" "$T/pushed.py"'
check "same rows and start adapter" 'grep -q "^TRAIN_N_SET = 2800$" "$T/pushed.py" && grep -q "^INIT_DS = \"f-final\"$" "$T/pushed.py" && grep -q "\"u/f-final\"" "$T/meta.json"'
check "checkpoint dataset made" 'grep -q "datasets create" "$T/calls"'
bash tools/train/resume.sh u ds k smoke > "$T/out4" 2>&1
check "smoke resumed as smoke" 'grep -q "^MODE = \"smoke\"$" "$T/pushed.py" && grep -q "datasets version" "$T/calls"'
rm -f push.txt; echo "resume: $ok/$n"; [ $ok = $n ]
