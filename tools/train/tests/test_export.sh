#!/usr/bin/env bash
# export.sh with a fake Kaggle CLI and a fake export step: nothing until stage 1 is done; then the export runs on stage 1's
# adapter and the .litertlm becomes the dataset solidsketch-model-trained; a model that does not answer on CPU is not
# uploaded; the base control needs no stage 1. Run: bash tools/train/tests/test_export.sh
set -uo pipefail
cd "$(dirname "$0")/../../.."
T=$(mktemp -d); trap 'rm -rf "${T:?}"' EXIT
mkdir -p "$T/bin"; cat > "$T/bin/kaggle" <<'K'
#!/usr/bin/env bash
echo "kaggle $*" >> "$FAKE/calls"
case "$1 $2" in
  "kernels status") echo "u/f has status \"$(cat "$FAKE/status")\"";;
  "kernels output") d=$5; mkdir -p "$d/resume"; echo "{\"seen\": 2800, \"of\": 2800, \"done\": $(cat "$FAKE/done")}" > "$d/progress.json"
                    echo A > "$d/resume/adapter_model.safetensors"; echo '{}' > "$d/resume/state.json"; echo '{}' > "$d/eval.json";;
  "datasets download") mkdir -p "$7"; echo '{}' > "$7/$5";;
  "models instances") mkdir -p "$7/x"; echo "{}" > "$7/x/config.json";;
  "datasets status") echo ready;;
  "datasets version"|"datasets create") ls "$4" > "$FAKE/ds"; grep -o '"id":"[^"]*"' "$4/dataset-metadata.json" >> "$FAKE/ds";;
esac
K
cat > "$T/fake_export.sh" <<'E'
#!/usr/bin/env bash
mkdir -p "$SS_OUT"; echo "which=$SS_WHICH adapter=${SS_ADAPTER_DIR:-none} model=$SS_MODEL_DIR" > "$FAKE/export_env"
echo M > "$SS_OUT/gemma-4-E2B-it-solidsketch-$SS_WHICH${SS_TARGET:+-float}.litertlm"; echo "{\"cpu_check_rc\": $(cat "$FAKE/cpu_rc")}" > "$SS_OUT/export.json"
E
cat > "$T/fake_score.sh" <<'S'
#!/usr/bin/env bash
echo "score $*" >> "$FAKE/score_calls"; exit "$(cat "$FAKE/score_rc" 2>/dev/null || echo 0)"
S
cat > "$T/fake_npu.sh" <<'N'
#!/usr/bin/env bash
B=$(dirname "$(dirname "$1")"); { [ -e "$B/base" ] && echo base-left; [ -e "$B/tmp" ] && echo tmp-left; echo npu-ran; } > "$FAKE/npu_env"; echo N > "$3"; echo "compiled for SM8750"
N
echo V > "$T/vision.litertlm"; export SS_VISION_URL="file://$T/vision.litertlm" SS_VISION_SHA=$(sha256sum "$T/vision.litertlm" | cut -d' ' -f1)
export SS_VISION_CMD="bash $T/fake_vision.sh"; printf '#!/usr/bin/env bash\necho vision-ran >> "$FAKE/npu_env"; echo grafted; cp "$1" "$3"\n' > "$T/fake_vision.sh"
chmod +x "$T/bin/kaggle" "$T/fake_export.sh" "$T/fake_score.sh" "$T/fake_npu.sh"; printf '#!/bin/sh\n' > "$T/bin/sleep"; chmod +x "$T/bin/sleep"
export FAKE=$T PATH="$T/bin:$PATH" SS_EXPORT_CMD="bash $T/fake_export.sh" SS_SCORE_CMD="bash $T/fake_score.sh"; ok=0; n=0
check() { n=$((n+1)); if eval "$2"; then ok=$((ok+1)); else echo "FAIL: $1"; fi; }
rm -rf build/export; echo 0 > "$T/cpu_rc"
echo 'KernelWorkerStatus.RUNNING' > "$T/status"; echo false > "$T/done"
bash tools/train/export.sh u > "$T/o1" 2>&1; check "stage 1 running: waits" '[ ! -f "$T/export_env" ] && grep -q "export waits" "$T/o1"'
echo 'KernelWorkerStatus.COMPLETE' > "$T/status"
bash tools/train/export.sh u > "$T/o2" 2>&1; check "not done: waits" '[ ! -f "$T/export_env" ]'
echo true > "$T/done"
bash tools/train/export.sh u > "$T/o3" 2>&1 || cat "$T/o3"
check "trained: export on stage 1's adapter, base model in place" 'grep -q "which=trained adapter=build/export/out-solidsketch-lora-f/resume model=build/export/base" "$T/export_env" && [ -f build/export/base/config.json ]'
check "uploaded as solidsketch-model-trained" 'grep -q litertlm "$T/ds" && grep -q "u/solidsketch-model-trained" "$T/ds"'
check "trained: the exported file scored on held-out turns with the stage's eval.json" 'grep -q "eval-v1/eval.jsonl .*eval.json .*score-export.json 20" "$T/score_calls"'
rm -f "$T/ds" "$T/export_env"; echo 1 > "$T/cpu_rc"
bash tools/train/export.sh u > "$T/o4" 2>&1; check "no CPU answer: not uploaded" '[ ! -f "$T/ds" ] && grep -q "does not answer on CPU" "$T/o4"'
echo 0 > "$T/cpu_rc"; echo 'KernelWorkerStatus.RUNNING' > "$T/status"
rm -f "$T/score_calls"; bash tools/train/export.sh u base > "$T/o5" 2>&1 || cat "$T/o5"
check "base control: no stage 1, not scored" 'grep -q "which=base adapter=none" "$T/export_env" && grep -q "u/solidsketch-model-base" "$T/ds" && [ ! -f "$T/score_calls" ]'
rm -f "$T/ds" "$T/score_calls"; echo 4 > "$T/score_rc"; echo 'KernelWorkerStatus.COMPLETE' > "$T/status"
bash tools/train/export.sh u > "$T/o7" 2>&1; check "training lost in the export: not uploaded" '[ ! -f "$T/ds" ] && grep -q "failed the held-out check" "$T/o7"'
echo 0 > "$T/score_rc"; rm -f "$T/ds" "$T/export_env"
bash tools/train/export.sh u final > "$T/o6" 2>&1 || cat "$T/o6"
check "final: stage 2's adapter (both stages), dataset solidsketch-model-final" 'grep -q "which=final adapter=build/export/out-solidsketch-lora-z/resume" "$T/export_env" && grep -q "u/solidsketch-model-final" "$T/ds" && grep -q "kernels status u/solidsketch-lora-z" "$T/calls"'
# owner 2026-12-05: the NPU build needs ~40 GB (float bundle + its unpacked copy): the base shards and the export's tmp go first
rm -f "$T/ds"; mkdir -p build/export/tmp; SS_TARGET=npu SS_DROP_BASE=1 SS_CALIB_CMD=true SS_NPU_CMD="bash $T/fake_npu.sh" bash tools/train/export.sh u base > "$T/o8" 2>&1 || cat "$T/o8"
check "npu: base shards and tmp freed before the NPU build, npu file uploaded" 'grep -q npu-ran "$T/npu_env" && ! grep -q left "$T/npu_env" && grep -q "u/solidsketch-model-base-npu" "$T/ds"'
# owner 2026-12-06 04:43: SS_LOCAL=1 (Kaggle TPU export kernel): mounted inputs, no kaggle CLI, no upload
I=$T/in; mkdir -p "$I/out/resume" "$I/base" "$I/data/solidsketch-ai-train" "$I/data/solidsketch-ai-train-v2"
echo '{"seen": 2783, "of": 2783, "done": true}' > "$I/out/progress.json"; echo A > "$I/out/resume/adapter_model.safetensors"; echo '{}' > "$I/out/resume/state.json"
echo '{}' > "$I/out/eval.json"; echo '{}' > "$I/base/config.json"; for f in train eval; do echo '{}' > "$I/data/solidsketch-ai-train/$f.jsonl"; echo '{}' > "$I/data/solidsketch-ai-train-v2/$f.jsonl"; done
rm -rf build/export; rm -f "$T/ds" "$T/calls" "$T/score_calls" "$T/npu_env"; export SS_IN_OUT=$I/out SS_IN_BASE=$I/base SS_IN_DATA=$I/data
SS_LOCAL=1 bash tools/train/export.sh u final > "$T/o9" 2>&1 || cat "$T/o9"
check "local final: mounted adapter and base, scored, no kaggle call, no upload" 'grep -q "which=final adapter=build/export/out-solidsketch-lora-z/resume model=$I/base" "$T/export_env" && grep -q "eval-v1/eval.jsonl" "$T/score_calls" && [ ! -f "$T/calls" ] && [ ! -f "$T/ds" ] && grep -q "local export done" "$T/o9" && [ -f "$I/out/progress.json" ]'
SS_LOCAL=1 SS_TARGET=npu SS_CALIB_CMD=true SS_NPU_CMD="bash $T/fake_npu.sh" bash tools/train/export.sh u final > "$T/o10" 2>&1 || cat "$T/o10"
check "local npu final: NPU build + vision parts, no kaggle call, no upload" 'grep -q npu-ran "$T/npu_env" && grep -q vision-ran "$T/npu_env" && [ ! -f "$T/calls" ] && [ ! -f "$T/ds" ] && ls build/export/model-final | grep -q npu-sm8750.litertlm && grep -q "local export done" "$T/o10"'
rm -f "$I/base/config.json"; SS_LOCAL=1 bash tools/train/export.sh u final > "$T/o11" 2>&1
check "local: no base model mounted stops" 'grep -q "PROBLEM: no base model" "$T/o11" && [ ! -f "$T/calls" ]'
rm -rf build/export
echo "export: $ok/$n"; [ $ok = $n ]
# export.py merges the LoRA for every model but the base control (trained and final), and frees the base shards as it goes
grep -q 'if WHICH != "base":' tools/train/export/export.py && grep -q 'SS_DROP_BASE' tools/train/export/export.py \
  && echo "merge for trained and final: 1/1" || { echo "FAIL: merge for trained and final"; exit 1; }
