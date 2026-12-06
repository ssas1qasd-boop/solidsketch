#!/usr/bin/env bash
# Owner 2026-12-05: after stage 1, before stage 2: stage 1's LoRA merged into Gemma 4 E2B-it and exported to a CPU .litertlm
# (tools/train/export/export.py), uploaded as the private Kaggle dataset solidsketch-model-<which>; plan=spot-chat-* with
# model=solidsketch-model-<which> serves it on the emulator runs. Runs on the GitHub runner (train.yml train-export*: 16 GB
# RAM + a large swap file): a Kaggle CPU kernel (30 GB) was killed building the per-layer embedder (2026-12-05).
# which = trained (default; stage 1, nothing until it is done), final (stage 2, whose LoRA continues stage 1's: both
# stages; owner 2026-12-05 "wait for stage 2") or base (the same export of the untrained model, a control).
# Usage: bash tools/train/export.sh <user> [trained|final|base]
set -euo pipefail
cd "$(dirname "$0")/../.."
# owner 2026-12-06 04:43: SS_LOCAL=1 = inside the Kaggle TPU export kernel (tools/train/kernel/export_tpu.py, host RAM only):
# the same steps on inputs already mounted there, no kaggle CLI and no upload (GitHub pulls the kernel output).
# SS_IN_OUT = the stage kernel's output, SS_IN_BASE = the base model, SS_IN_DATA = <dataset>/{train,eval}.jsonl
L=${SS_LOCAL:-}
U=$1; W=${2:-trained}; F=solidsketch-lora-f; [ "$W" = final ] && F=solidsketch-lora-z; [ "$W" = grpo ] && F=solidsketch-lora-g; DS=solidsketch-model-$W${SS_TARGET:+-$SS_TARGET}; B=build/export; mkdir -p "$B"
if [ "$W" != base ]; then
  O=$B/out-$F; rm -rf "${O:?}"; mkdir -p "$O"
  if [ -n "$L" ]; then cp -r "${SS_IN_OUT:?}"/. "$O"/
  else st=$(kaggle kernels status "$U/$F" 2>&1 || true); echo "$st"
    echo "$st" | grep -q 'has status "KernelWorkerStatus.COMPLETE' || { echo "export waits: $F has not ended"; exit 0; }
    kaggle kernels output "$U/$F" -p "$O" 2>&1 | tail -2; fi
  P=$(find "$O" -name progress.json | head -1); [ -n "$P" ] || { echo "PROBLEM: no progress.json in $F's output"; exit 1; }
  python3 -c 'import json,sys; p=json.load(open(sys.argv[1])); print("stage 1:", {k: p[k] for k in ("seen", "of", "done")}); sys.exit(0 if p["done"] else 1)' "$P" \
    || { echo "export waits: $F is not done (plan=train-resume)"; exit 0; }
  R=$(dirname "$(find "$O" -path '*resume/state.json' | head -1)"); [ -f "$R/adapter_model.safetensors" ] || { echo "PROBLEM: no adapter"; exit 1; }
  find "$O" -type f ! -name "adapter_*" ! -name progress.json ! -name state.json ! -name eval.json -delete   # opt.pt, logs: disk for the merge
  SE=$(find "$O" -name eval.json | head -1); [ -n "$SE" ] || { echo "PROBLEM: no eval.json in $F's output"; exit 1; }
  export SS_ADAPTER_DIR=$R
  # stage 3 (grpo) learned a fresh LoRA on stage 2 merged in: merge stage 2's adapter (kept in the kernel output) first
  if [ "$W" = grpo ]; then S2=$(dirname "$(find "$O" -path '*stage2_adapter/adapter_model.safetensors' | head -1)")
    [ -f "$S2/adapter_config.json" ] || { echo "PROBLEM: stage 3 output has no stage2_adapter"; exit 1; }; export SS_ADAPTER_DIR="$S2:$R"; fi
fi
M=$B/base; [ -n "$L" ] && M=${SS_IN_BASE:?}; [ -n "$L" ] && [ ! -f "$M/config.json" ] && { echo "PROBLEM: no base model in $M"; exit 1; }
if [ ! -f "$M/config.json" ]; then
  rm -rf "${M:?}"; kaggle models instances versions download google/gemma-4/transformers/gemma-4-e2b-it/1 -p "$M" --untar 2>&1 | tail -2
  C=$(find "$M" -name config.json | head -1); [ -n "$C" ] || { echo "PROBLEM: the base model did not download"; exit 1; }
  [ "$(dirname "$C")" = "$M" ] || mv "$(dirname "$C")"/* "$M"/; rm -f "$M"/*.tar.gz
fi
D=$B/model-$W; rm -rf "${D:?}" "$B/tmp"
# SS_DROP_BASE=1 (CI) frees the base shards during the merge: the base must be downloaded again next time
[ "${SS_DROP_BASE:-}" = 1 ] && [ "$W" != base ] && trap 'rm -f "$M/config.json"' EXIT; df -h "$B" | tail -1
SS_TARGET=${SS_TARGET:-} SS_WHICH=$W SS_MODEL_DIR=$M SS_OUT=$D SS_TMP=$B/tmp ${SS_EXPORT_CMD:-python3 tools/train/export/export.py} || { mkdir -p logs; cp "$D/export-tool.log" logs/ 2>/dev/null; tail -60 "$D/export-tool.log" 2>/dev/null; exit 1; }
python3 -c 'import json,sys; j=json.load(open(sys.argv[1])); print(j); sys.exit(0 if j["cpu_check_rc"] == 0 else 1)' "$D/export.json" \
  || { echo "PROBLEM: the .litertlm does not answer on CPU (export.json)"; exit 1; }
# owner 2026-12-05: the exported file itself on 20 of the 150 held-out turns, against the stage's training score; a file
# near the base score lost the training in the export and is not uploaded (tools/train/export/score_export.py)
# owner 2026-12-05: SS_TARGET=npu = the phone's compressed build (tools/train/export/npu.py): calibration rows from the
# training data only (tools/train/npu/calib.py gate), static int8/int16, AOT for SM8750. It cannot run on this x86 runner,
# so the held-out check is the CPU export's; the phone test is the owner's.
if [ "${SS_TARGET:-}" = npu ]; then
  CD=$B/calib; mkdir -p "$CD"; T=(); E=()
  for ds in solidsketch-ai-train solidsketch-ai-train-v2 solidsketch-ai-train-z2c; do
    mkdir -p "$CD/$ds"; for f in train.jsonl eval.jsonl; do
      if [ -n "$L" ]; then cp "${SS_IN_DATA:?}/$ds/$f" "$CD/$ds/" 2>/dev/null || true; continue; fi
      kaggle datasets download "$U/$ds" -f $f -p "$CD/$ds" -q > /dev/null 2>&1 || true
      [ -f "$CD/$ds/$f.zip" ] && (cd "$CD/$ds" && unzip -q -o $f.zip && rm $f.zip); done
    [ -f "$CD/$ds/eval.jsonl" ] && E+=("$CD/$ds/eval.jsonl")
    [ "$ds" != solidsketch-ai-train ] && [ -f "$CD/$ds/train.jsonl" ] && T+=("$CD/$ds/train.jsonl")   # v1 had exam rows
  done
  [ ${#T[@]} -gt 0 ] && [ ${#E[@]} -gt 0 ] || { echo "PROBLEM: no training/eval rows for the calibration"; exit 1; }
  ${SS_CALIB_CMD:-python3 tools/train/npu/calib.py} "$CD/ALL.jsonl" "${SS_CALIB_N:-32}" "${T[@]}" --eval "${E[@]}" || exit 1
  FL=$D/$(ls "$D" | grep -- '-float.litertlm' | head -1); NP=${FL%-float.litertlm}-npu-sm8750.litertlm
  # owner 2026-12-05: the NPU stages need ~40 GB (the float bundle + its unpacked copy; run 47536842487 filled the disk):
  # the export's tmp and, on CI, the base shards are no longer needed
  rm -rf "${B:?}/tmp"; [ "${SS_DROP_BASE:-}" = 1 ] && rm -rf "${M:?}"; df -h "$B" | tail -1
  ${SS_NPU_CMD:-python3 tools/train/export/npu.py} "$FL" "$CD/ALL.jsonl" "$NP" "$B/npu-work" "${SS_NPU_CACHE:-4096}" 2>&1 | tee "$D/npu.log" | grep -vE "^Processing example|^Result:" | tail -60
  [ ${PIPESTATUS[0]} = 0 ] && [ -f "$NP" ] || { echo "PROBLEM: the NPU build failed (npu.log)"; exit 1; }
  rm -f "$FL"
  # owner 2026-12-05 21:39 "with pictures": the vision parts from Google's NPU bundle of the same base model (add_vision.py)
  # review 2026-12-06: pinned to one commit of the repo and checked by sha256 (main could change under us); both values are
  # the Hugging Face API's (tree/<commit>, lfs.oid), read 2026-12-06; tools/train/tests/test_vision_pin.sh
  GV=$B/google-npu-uncompiled.litertlm; GV_REV=2e12bfd869b2962984f97a1f2a26807316d534cc
  GV_SHA=b4f86de05f54bda24e8633ef20375b81b3fcc5dace7c6ac9f4269644267ca4aa
  GV_URL=${SS_VISION_URL:-https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/$GV_REV/gemma-4-E2B-it_NPU_Uncompiled.litertlm}
  [ -s "$GV" ] || { curl -sfL -o "$GV.part" "$GV_URL" && [ -s "$GV.part" ] && mv "$GV.part" "$GV"; } || true
  [ -s "$GV" ] || { echo "PROBLEM: could not download Google's NPU bundle for the vision parts"; exit 1; }
  got=$(sha256sum "$GV" | cut -d' ' -f1)
  [ "$got" = "${SS_VISION_SHA:-$GV_SHA}" ] || { echo "PROBLEM: Google's NPU bundle sha256 $got is not the pinned one"; rm -f "$GV"; exit 1; }
  rm -rf "$B/npu-work"; ${SS_VISION_CMD:-python3 tools/train/export/add_vision.py} "$NP" "$GV" "$NP.vision" "$B/vision-work" 2>&1 | grep -v jinja_prompt | tail -6
  [ ${PIPESTATUS[0]} = 0 ] && [ -s "$NP.vision" ] || { echo "PROBLEM: adding the vision parts failed"; exit 1; }
  mv "$NP.vision" "$NP"; rm -rf "$B/vision-work" "$GV"; ls -la "$D"
elif [ "$W" != base ]; then
  EV=$B/eval-v1; mkdir -p "$EV"; [ -n "$L" ] && cp "${SS_IN_DATA:?}/solidsketch-ai-train/eval.jsonl" "$EV/"; [ -f "$EV/eval.jsonl" ] || kaggle datasets download "$U/solidsketch-ai-train" -f eval.jsonl -p "$EV" --unzip -q
  [ -f "$EV/eval.jsonl" ] || { [ -f "$EV/eval.jsonl.zip" ] && (cd "$EV" && unzip -q -o eval.jsonl.zip); }
  ${SS_SCORE_CMD:-python3 tools/train/export/score_export.py} "$D/$(ls "$D" | grep litertlm | head -1)" "$EV/eval.jsonl" "$SE" "$D/score-export.json" 20 \
    || { echo "PROBLEM: the exported file failed the held-out check (score-export.json): not uploaded"; exit 1; }
fi
rm -rf "${B:?}/tmp"
[ -n "$L" ] && { echo "local export done: $D"; ls -la "$D"; exit 0; }
printf '{"title":"%s","id":"%s/%s","licenses":[{"name":"other"}]}\n' "$DS" "$U" "$DS" > "$D/dataset-metadata.json"
if kaggle datasets status "$U/$DS" > /dev/null 2>&1; then kaggle datasets version -p "$D" -m "export $W $(git rev-parse --short HEAD)" -q 2>&1 | tail -2
else kaggle datasets create -p "$D" -q 2>&1 | tail -2; fi
sleep 60; for i in $(seq 1 60); do s=$(kaggle datasets status "$U/$DS" 2>&1 || true); echo "$DS: $s"; [ "$s" = ready ] && break; sleep 30; done
