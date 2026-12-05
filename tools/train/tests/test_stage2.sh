#!/usr/bin/env bash
# stage2.sh with fake Kaggle and gh CLIs: nothing is pushed while stage 1 runs or is not done; once it is done the stage 1
# adapter and the Zero-to-CAD mix become datasets and solidsketch-lora-z is pushed with 2,800 rows from that adapter.
# Run: bash tools/train/tests/test_stage2.sh
set -uo pipefail
cd "$(dirname "$0")/../../.."
T=$(mktemp -d); trap 'rm -rf "${T:?}"' EXIT
mkdir -p "$T/bin"; cat > "$T/bin/kaggle" <<'K'
#!/usr/bin/env bash
echo "kaggle $*" >> "$FAKE/calls"
case "$1 $2" in
  "kernels status") echo "u/f has status \"$(cat "$FAKE/status")\"";;
  "kernels output") d=$5; mkdir -p "$d/resume"; echo "{\"seen\": 2800, \"of\": 2800, \"step\": 350, \"sessions\": 1, \"done\": $(cat "$FAKE/done")}" > "$d/progress.json"
                    echo A > "$d/resume/adapter_model.safetensors"; echo '{}' > "$d/resume/adapter_config.json"; echo '{}' > "$d/resume/state.json";;
  "datasets status") echo ready;;
  "datasets download") d=$7; mkdir -p "$d"; for i in 1 2 3 4 5 6 7 8; do echo "{\"messages\": [{\"role\": \"user\", \"content\": \"s1-$i\"}, {\"role\": \"assistant\", \"content\": \"a\"}], \"kind\": \"right\", \"sample\": \"plate/$i\"}"; done > "$d/train.jsonl";;
  "datasets version"|"datasets create") echo "$4" >> "$FAKE/datasets"; ls "$4" > "$FAKE/ds-$(basename "$4")";;
  "kernels push") cp "$4/train.py" "$FAKE/pushed.py"; cp "$4/kernel-metadata.json" "$FAKE/meta.json";;
esac
K
cat > "$T/bin/gh" <<'G'
#!/usr/bin/env bash
d=${@: -1}; for i in 0 1; do o="$d/z2c-turns-$i/build/z2c/turns"; mkdir -p "$o"; echo '{"s1": "SYS"}' > "$o/systems.json"; : > "$o/ops.tsv"; echo "1 factory maps, 1 accepted" > "$o/clean_maps.txt"
  for k in 1 2 3; do echo "{\"sample\": \"z2c/a$i$k\", \"split\": \"train\", \"kind\": \"right\", \"sys\": \"s1\", \"prompt\": \"p\", \"answer\": \"{}\"}"; done > "$o/turns.jsonl"; done
G
chmod +x "$T/bin/kaggle" "$T/bin/gh"; printf '#!/bin/sh\n' > "$T/bin/sleep"; chmod +x "$T/bin/sleep"
export FAKE=$T PATH="$T/bin:$PATH" Z2C_TURNS_RUN=1 STAGE2_N=8; ok=0; n=0
check() { n=$((n+1)); if eval "$2"; then ok=$((ok+1)); else echo "FAIL: $1"; fi; }
echo 'KernelWorkerStatus.RUNNING' > "$T/status"; echo false > "$T/done"
bash tools/train/stage2.sh u > "$T/o1" 2>&1; check "stage 1 running: waits" '[ ! -f "$T/pushed.py" ] && grep -q "stage 2 waits" "$T/o1"'
echo 'KernelWorkerStatus.COMPLETE' > "$T/status"
bash tools/train/stage2.sh u > "$T/o2" 2>&1; check "stage 1 not done: waits" '[ ! -f "$T/pushed.py" ] && grep -q "not done" "$T/o2"'
echo true > "$T/done"
bash tools/train/stage2.sh u > "$T/o3" 2>&1 || cat "$T/o3"
check "pushed from the stage 1 adapter, 2,800 rows" 'grep -q "^INIT_DS = \"solidsketch-lora-f-final\"$" "$T/pushed.py" && grep -q "^TRAIN_N_SET = 8$" "$T/pushed.py" && grep -q "^TRAIN_DS = \"solidsketch-ai-train-z2c\";" "$T/pushed.py"'
check "both datasets attached" 'grep -q "\"u/solidsketch-lora-f-final\"" "$T/meta.json" && grep -q "\"u/solidsketch-ai-train-z2c\"" "$T/meta.json"'
check "adapter dataset holds the adapter, data dataset the mix" 'grep -q adapter_model "$T/ds-init-solidsketch-lora-f" && grep -q train.jsonl "$T/ds-data-z2c" && [ "$(wc -l < build/kaggle/data-z2c/train.jsonl)" = 8 ]'
check "replay: 2 of 8 rows are stage 1 rows, counts in mix.md" '[ "$(grep -c "\"src\": \"replay\"" build/kaggle/data-z2c/train.jsonl)" = 2 ] && grep -q "replay of stage 1 | 2" build/kaggle/data-z2c/mix.md'
rm -f push.txt; rm -rf build/kaggle/data-z2c build/kaggle/init-solidsketch-lora-f build/kaggle/out-solidsketch-lora-f build/z2c/stage2 build/kaggle/stage1-train
echo "stage2: $ok/$n"; [ $ok = $n ]
