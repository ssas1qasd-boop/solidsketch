#!/usr/bin/env bash
# Owner 2026-12-06 04:43: the Kaggle TPU export kernel. push_export_tpu.sh fills the kernel's parameters, embeds the
# export tools and asks for TPU v5e-8 with the stage output, base model and datasets mounted; the kernel checks the
# host RAM first, runs the same export.sh (SS_LOCAL=1) on the mounts and leaves the .litertlm in /kaggle/working/out.
# Run: bash tools/train/tests/test_export_tpu.sh
set -uo pipefail
cd "$(dirname "$0")/../../.."
T=$(mktemp -d); trap 'rm -rf "${T:?}"' EXIT; ok=0; n=0
check() { n=$((n+1)); if eval "$2"; then ok=$((ok+1)); else echo "FAIL: $1"; fi; }
mkdir -p "$T/bin"; printf '#!/usr/bin/env bash\necho "kaggle $*" >> "%s/calls"\n' "$T" > "$T/bin/kaggle"; chmod +x "$T/bin/kaggle"
PATH="$T/bin:$PATH" bash tools/train/push_export_tpu.sh u final npu > "$T/p1" 2>&1 || cat "$T/p1"
K=build/kaggle/kernel-solidsketch-export-tpu-final-npu; M=$K/kernel-metadata.json
check "pushed on TPU v5e-8" 'grep -q "kernels push -p $K --accelerator TpuV5E8" "$T/calls" && grep -q "\"machine_shape\":\"TpuV5E8\"" $M && grep -q "\"enable_tpu\":true" $M && grep -q "\"enable_gpu\":false" $M'
check "stage 2 output, base model and datasets mounted" 'grep -q "\"kernel_sources\":\[\"u/solidsketch-lora-z\"\]" $M && grep -q "gemma-4-e2b-it/1" $M && grep -q "u/solidsketch-ai-train-z2c" $M'
check "parameters filled, tools embedded" 'grep -q "^WHICH = \"final\"$" $K/export_tpu.py && grep -q "^TARGET = \"npu\"$" $K/export_tpu.py && grep -q "^STAGE_KERNEL = \"solidsketch-lora-z\"$" $K/export_tpu.py && python3 -c "import ast,sys; ast.parse(open(sys.argv[1]).read())" $K/export_tpu.py'
PATH="$T/bin:$PATH" bash tools/train/push_export_tpu.sh u base > /dev/null 2>&1
check "base control: no stage kernel mounted, CPU target" 'grep -q "\"kernel_sources\":\[\]" build/kaggle/kernel-solidsketch-export-tpu-base/kernel-metadata.json && grep -q "^TARGET = \"\"$" build/kaggle/kernel-solidsketch-export-tpu-base/export_tpu.py'
# the pushed kernel itself, on a fake Kaggle mount, with the fake export step of test_export.sh
PATH="$T/bin:$PATH" bash tools/train/push_export_tpu.sh u final > /dev/null 2>&1; KF=build/kaggle/kernel-solidsketch-export-tpu-final/export_tpu.py
I=$T/input; mkdir -p "$I/notebooks/u/solidsketch-lora-z/resume" "$I/models/gemma-4/transformers/gemma-4-e2b-it/1" "$I/datasets/u/solidsketch-ai-train" "$I/datasets/u/solidsketch-ai-train-v2"
echo '{"seen": 2783, "of": 2783, "done": true}' > "$I/notebooks/u/solidsketch-lora-z/progress.json"; echo '{}' > "$I/notebooks/u/solidsketch-lora-z/eval.json"
echo A > "$I/notebooks/u/solidsketch-lora-z/resume/adapter_model.safetensors"; echo '{}' > "$I/notebooks/u/solidsketch-lora-z/resume/state.json"
echo '{}' > "$I/models/gemma-4/transformers/gemma-4-e2b-it/1/config.json"; echo W > "$I/models/gemma-4/transformers/gemma-4-e2b-it/1/model.safetensors"
for d in solidsketch-ai-train solidsketch-ai-train-v2; do echo '{}' > "$I/datasets/u/$d/train.jsonl"; echo '{}' > "$I/datasets/u/$d/eval.jsonl"; done
cat > "$T/fake_export.sh" <<'E'
#!/usr/bin/env bash
mkdir -p "$SS_OUT"; echo "which=$SS_WHICH adapter=${SS_ADAPTER_DIR:-none} model=$SS_MODEL_DIR" > "$FAKE/export_env"
echo M > "$SS_OUT/gemma-4-E2B-it-solidsketch-$SS_WHICH.litertlm"; echo '{"cpu_check_rc": 0}' > "$SS_OUT/export.json"
E
export FAKE=$T SS_KAGGLE_INPUT=$I SS_KAGGLE_TMP=$T/tmp SS_KAGGLE_SETUP="" SS_EXPORT_CMD="bash $T/fake_export.sh" SS_SCORE_CMD=true
SS_KAGGLE_WORK=$T/w1 SS_MIN_RAM_GB=100000 PATH="$T/bin:$PATH" python3 "$KF" > "$T/k1" 2>&1
check "host RAM checked first: too little stops before anything runs" 'grep -q "\"ok\": false" $T/w1/export_tpu.json && grep -q "host RAM" $T/w1/export_tpu.json && [ ! -f "$T/export_env" ]'
rm -f "$T/calls"; SS_KAGGLE_WORK=$T/w2 SS_MIN_RAM_GB=0 PATH="$T/bin:$PATH" python3 "$KF" > "$T/k2" 2>&1 || cat "$T/k2"
check "export on the mounts: stage 2 adapter, mounted base, scored, no kaggle CLI" 'grep -q "which=final adapter=build/export/out-solidsketch-lora-z/resume model=$I/models/gemma-4/transformers/gemma-4-e2b-it/1" "$T/export_env" && [ ! -f "$T/calls" ]'
check "the .litertlm left in /kaggle/working/out, result ok" '[ -f $T/w2/out/gemma-4-E2B-it-solidsketch-final.litertlm ] && grep -q "\"ok\": true" $T/w2/export_tpu.json'
mv "$I/notebooks" "$T/nb"; SS_KAGGLE_WORK=$T/w3 SS_MIN_RAM_GB=0 python3 "$KF" > /dev/null 2>&1
check "no stage output mounted: not ok" 'grep -q "no stage output" $T/w3/export_tpu.json'
rm -rf build/kaggle/kernel-solidsketch-export-tpu-*
# pull_export_tpu.sh: waits while the kernel runs; ok -> artifact dir + dataset; not ok -> no dataset
cat > "$T/bin/kaggle" <<'K'
#!/usr/bin/env bash
echo "kaggle $*" >> "$FAKE/calls"
case "$1 $2" in
  "kernels status") echo "u/k has status \"$(cat "$FAKE/kstatus")\"";;
  "kernels output") cp -r "$FAKE/kout"/. "$5"/;;
  "datasets status") echo ready;;
  "datasets version"|"datasets create") ls "$4" > "$FAKE/ds"; grep -o '"id":"[^"]*"' "$4/dataset-metadata.json" >> "$FAKE/ds";;
esac
K
printf '#!/bin/sh\n' > "$T/bin/sleep"; chmod +x "$T/bin/kaggle" "$T/bin/sleep"; mkdir -p "$T/kout"; cp -r "$T/w2"/. "$T/kout"/
rm -f "$T/ds"; echo KernelWorkerStatus.RUNNING > "$T/kstatus"; PATH="$T/bin:$PATH" bash tools/train/pull_export_tpu.sh u final > "$T/q1" 2>&1
check "pull: waits while the kernel runs" 'grep -q "tpu export waits" "$T/q1" && [ ! -f "$T/ds" ]'
echo KernelWorkerStatus.COMPLETE > "$T/kstatus"; PATH="$T/bin:$PATH" bash tools/train/pull_export_tpu.sh u final > "$T/q2" 2>&1 || cat "$T/q2"
check "pull ok: .litertlm in build/export/model-final, dataset solidsketch-model-final" '[ -f build/export/model-final/gemma-4-E2B-it-solidsketch-final.litertlm ] && grep -q "u/solidsketch-model-final" "$T/ds" && grep -q "kernels status u/solidsketch-export-tpu-final" "$T/calls"'
rm -f "$T/ds"; rm -rf "$T/kout"; mkdir -p "$T/kout"; cp -r "$T/w3"/. "$T/kout"/; PATH="$T/bin:$PATH" bash tools/train/pull_export_tpu.sh u final npu > "$T/q3" 2>&1
check "pull not ok: no dataset, fails" '[ ! -f "$T/ds" ] && grep -q "did not pass" "$T/q3" && grep -q "solidsketch-export-tpu-final-npu" "$T/calls"'
rm -rf build/export
echo "export tpu: $ok/$n"; [ $ok = $n ]
