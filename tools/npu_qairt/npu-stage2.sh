#!/usr/bin/env bash
# plan=qairt-npu-stage2 (owner 2026-12-07): FULL stage 2 Gemma 4 E2B for the NPU in the Genie layout. Base = Gemma 4
# E2B-it weights; the 4 role slots worker/retry/judge/plan all carry stage 2's adapter (Kaggle solidsketch-lora-z-final)
# until stage 3 trains 4 role adapters. AR-128 + AR-1, CL 8192, SWA 512, host LUTs, SHA, a16w8 calibrated on training
# rows only (solidsketch-ai-train-z2c train.jsonl) -> SM8750 / HTP v79 ctx bin + adapter sections -> flat Genie bundle.
set -uo pipefail
O=${1:-out}; S=${QAIRT_SDK:?}; H=$(cd "$(dirname "$0")" && pwd); W=/mnt/q/s2; mkdir -p "$W" "$O"; CTX=${S2_CTX:-8192}; LAY=35
step() { local n=$1; shift; echo "## $n $(date -u +%H:%M)"; set -o pipefail; "$@" 2>&1 | tee "$W/$n.log" | grep --line-buffered -E "ERROR|Error|rror:|Killed|saved|Saved|completed|calibration:|trained adapter|attach points" | cut -c1-300 | sed 's/^/  > /'; local rc=${PIPESTATUS[0]}; echo "rc=$rc $(date -u +%H:%M)"; tail -${TL:-25} "$W/$n.log" | cut -c1-600 | sed 's/^/    /'; return $rc; }
SWAP_G=${SWAP_G:-32} . "$H/venv.sh"; ( while sleep 120; do echo "$(date -u +%H:%M) $(free -m | awk '/Mem/{print "mem "$3} /Swap/{print "swap "$3}' | tr '\n' ' ') $(df -h / | awk 'NR==2{print "disk "$3}')"; done ) &  echo "kaggle user: ${KU:-?}  model: $MD"; df -h / | tail -1
AD=/mnt/q/s2ad
# S2_ADAPTER_KERNEL (owner 2026-12-12, stage 4 NPU model): the adapter comes from that Kaggle kernel's output (its adapter/ folder)
# instead of the dataset; stage 4's LoRA started from stage 2's adapter, so it replaces it in the merge
if [ -n "${S2_ADAPTER_KERNEL:-}" ]; then [ -n "$(find "$AD" -path '*adapter/adapter_model.safetensors' 2>/dev/null)" ] || kaggle kernels output "$KU/$S2_ADAPTER_KERNEL" -p "$AD" 2>&1 | tail -2
  AD=$(dirname "$(find "$AD" -path '*adapter/adapter_model.safetensors' | head -1)"); echo "adapter from kernel $S2_ADAPTER_KERNEL: $AD"
else [ -f "$AD/adapter_model.safetensors" ] || kaggle datasets download -d "$KU/${S2_ADAPTER_DS:-solidsketch-lora-z-final}" -p "$AD" --unzip 2>&1 | tail -1
  AD=$(dirname "$(find "$AD" -name adapter_model.safetensors | head -1)"); fi; cat "$AD/adapter_config.json" | head -c 600; echo
CD=/mnt/q/s2cal; [ -n "$(find "$CD" -name train.jsonl 2>/dev/null)" ] || kaggle datasets download -d "$KU/${S2_CALIB_DS:-solidsketch-ai-train-z2c}" -p "$CD" --unzip 2>&1 | tail -1
CF=$(find "$CD" -name train.jsonl | head -1); echo "calibration rows from: $CF ($(wc -l < "$CF") training rows; eval/held-out files are not read)"
[ -f "$AD/adapter_model.safetensors" ] && [ -f "$CF" ] || { echo "PROBLEM: adapter or training rows missing"; exit 1; }
export QAIRT_SDK_ROOT="$S" QNN_SDK_ROOT="$S" PYTHONPATH="$S/lib/python:${PYTHONPATH:-}" LD_LIBRARY_PATH="$S/lib/x86_64-linux-clang:${LD_LIBRARY_PATH:-}"
B=$S/bin/x86_64-linux-clang; QM=${QMODE:-none}; DL=()
# split mode (6 h job limit): S2_PHASE=dlc builds only ${S2_SEQS} and uploads its quantized DLC + role safetensors;
# S2_PHASE=ctx fetches both from the latest qairt-npu-stage2-ar128 / -ar1 artifacts and does the ctx bin + bundle
PH=${S2_PHASE:-all}
# S2_NOLORA=1 (owner 2026-12-09, phone: GenieDialog_create -1 with the LoRA ctx bin): ONE graph per AR with no LoRA ops (the stage 2
# adapter merged into the base convs), plain converter + quantizer, ctx bin without an adapter config, bundle without a lora block.
# Plans qairt-npu-nolora-ar128 / -ar1 / -ctx; artifacts are named after the plan.
NL=${S2_NOLORA:-0}; AP=qairt-npu-${S2_TAG:-$([ "$NL" = 1 ] && echo nolora || echo stage2)}   # S2_TAG: artifact prefix (s4 = stage 4)
if [ "$PH" = ctx ]; then for SEQ in 128 1; do G=ar${SEQ}_cl${CTX}; mkdir -p "$W/$G/creator"
    A=$(gh api "repos/$GITHUB_REPOSITORY/actions/artifacts?name=$AP-ar$SEQ&per_page=1" -q '.artifacts[0].workflow_run.id')
    gh run download "$A" -R "$GITHUB_REPOSITORY" -n "$AP-ar$SEQ" -D "$W/dl$SEQ" || exit 1
    mv "$W/dl$SEQ/${G}_q.dlc" "$W/"; [ "$NL" = 1 ] || mv "$W"/dl$SEQ/*.safetensors "$W/$G/creator/"; DL+=("$W/${G}_q.dlc"); done; fi
[ "$PH" = ctx ] || for SEQ in ${S2_SEQS:-128 1}; do G=ar${SEQ}_cl${CTX}; WG=$W/$G; mkdir -p "$WG"
  TL_NOLORA=$NL TL_ADAPTERS="worker=$AD,retry=$AD,judge=$AD,plan=$AD" TL_CALIB="$CF" TL_NCAL=${S2_NCAL:-32} \
    step graphs_$G /mnt/q/vh/bin/python -u "$H/trunk_lora.py" "$MD" "$WG" "$LAY" "$SEQ" "$CTX" || exit 1
  grep -E "^IO|^attach|trained adapter|calibration:" "$WG/../graphs_$G.log" 2>/dev/null | cut -c1-1500; grep -E "trained adapter|calibration:" "$W/graphs_$G.log" | head -3
  if [ "$NL" = 1 ]; then
    step convert_$G python3.12 "$B/qairt-converter" --input_network "$WG/nolora/nolora.onnx" --output_path "$W/$G.dlc" --quantization_overrides "$H/io_overrides.json" || exit 1
    step quantize_$G python3.12 "$B/qairt-quantizer" --input_dlc "$W/$G.dlc" --output_dlc "$W/${G}_q.dlc" --input_list "$WG/input_list.txt" --act_bitwidth 16 --weights_bitwidth 8 || exit 1
    rm -f "$W/$G.dlc"; rm -rf "$WG"/nolora "$WG"/base; DL+=("$W/${G}_q.dlc"); continue
  fi # nolora
  step creator_$G python3.12 "$B/qairt-lora-model-creator" --lora_config "$WG/lora.yaml" --output_dir "$WG/creator" --quant_updatable_mode "$QM" || exit 1
  python3.12 - "$WG" <<'PY'
import sys, onnx, numpy as np
W = sys.argv[1]; g = onnx.load(f"{W}/creator/base_model.onnx", load_external_data=False).graph
lines = open(f"{W}/input_list.txt").read().split("\n"); have = {t.split(":=")[0] for t in lines[0].split()}
for i in g.input:
    if i.name in have: continue
    np.ones([d.dim_value or 1 for d in i.type.tensor_type.shape.dim], np.float32).tofile(f"{W}/calib/{i.name}.raw")
    lines = [l + f" {i.name}:={W}/calib/{i.name}.raw" if l.strip() else l for l in lines]; print("alpha input:", i.name)
open(f"{W}/input_list.txt", "w").write("\n".join(lines))
PY
  rm -rf "$WG"/g0 "$WG"/base   # free disk: the creator wrote base_model.onnx + the role safetensors
  step convert_$G python3.12 "$B/qairt-converter" --input_network "$WG/creator/base_model.onnx" --output_path "$W/$G.dlc" --quantization_overrides "$H/io_overrides.json" --lora_weight_list "$WG/creator/lora_tensor_names.txt" --quant_updatable_mode "$QM" || exit 1
  step quantize_$G python3.12 "$B/qairt-quantizer" --input_dlc "$W/$G.dlc" --output_dlc "$W/${G}_q.dlc" --input_list "$WG/input_list.txt" --act_bitwidth 16 --weights_bitwidth 8 || exit 1
  rm -f "$W/$G.dlc" "$WG"/creator/base_model.*; DL+=("$W/${G}_q.dlc"); df -h / | tail -1
done
if [ "$PH" = dlc ]; then for SEQ in ${S2_SEQS}; do G=ar${SEQ}_cl${CTX}; mv "$W/${G}_q.dlc" "$O/"; [ "$NL" = 1 ] || cp "$W/$G"/creator/{worker,retry,judge,plan}.safetensors "$O/"; done; ls -la "$O"; exit 0; fi
[ "$NL" = 1 ] || /mnt/q/vh/bin/python "$H/fix_adapters.py" $(ls "$W"/ar*/creator/*.safetensors | grep -v _i32)
[ "$NL" = 1 ] || { echo "use_case:"; for r in worker retry judge plan; do for SEQ in 128 1; do G=ar${SEQ}_cl${CTX}
  printf -- "- name: %s\n  graph: %s_q\n  weights: %s\n  weights_only: true\n" "$r" "$G" "$W/$G/creator/${r}_i32.safetensors"; done; done; } > "$W/adapters.yaml"
TL=400 step cbg_help "$B/qnn-context-binary-generator" --help >/dev/null; grep -n -A6 "dlc_path\|weight_sharing\|graph_names" "$W/cbg_help.log" | head -40
printf '{"devices":[{"soc_model":69,"dsp_arch":"v79"}],"context":{"weight_sharing_enabled":true}}' > "$W/htp.json"
printf '{"backend_extensions":{"shared_library_path":"%s","config_file_path":"%s"}}' "$S/lib/x86_64-linux-clang/libQnnHtpNetRunExtensions.so" "$W/htp.json" > "$W/be.json"
N=weight_sharing_model_ar128_ar1_cl${CTX}_scl512_1_of_1.serialized
CB=("$B/qnn-context-binary-generator" --backend "$S/lib/x86_64-linux-clang/libQnnHtp.so" --model "$S/lib/x86_64-linux-clang/libQnnModelDlc.so" --output_dir "$W/bin" --config_file "$W/be.json" --binary_file "$N")
if [ "$NL" = 1 ]; then step context_noadapter "${CB[@]}" --dlc_path "$(IFS=,; echo "${DL[*]}")" || exit 1
else step context "${CB[@]}" --dlc_path "$(IFS=,; echo "${DL[*]}")" --adapter_weight_config "$W/adapters.yaml" || step context_noadapter "${CB[@]}" --dlc_path "$(IFS=,; echo "${DL[*]}")" || exit 1
fi
step utility "$B/qnn-context-binary-utility" --context_binary "$W/bin/$N.bin" --json_file "$W/bin/$N.json" || true
# Genie validateModel Check 4 (same I/O quantization in both graphs); a ctx that fails it makes GenieDialog_create return -1
step io_check python3 "$H/genie_io_check.py" check "$W/bin/$N.json" || exit 1
cp "$W/bin/$N.json" "$O/" || true
ls -la "$W/bin"; python3 -c "import json;d=json.load(open('$W/bin/$N.json'))['info'];print([(g['info']['graphName'],g['info']['numGraphInputs']) for g in d['graphs']])" 2>/dev/null
A=(); for r in worker retry judge plan; do f=$(ls "$W"/bin/*"_${r}_"* "$W"/bin/*"_${r}."* 2>/dev/null | head -1); [ -n "$f" ] && A+=("$r=$f"); done; echo "adapter bins: ${A[*]:-none}"
step bundle /mnt/q/vh/bin/python -u "$H/genie_bundle.py" "$W" "$O" "$MD" "$LAY" "$CTX" "$W/bin/$N.bin" lora_alpha "${A[@]}" || true
tail -20 "$W/bundle.log"; du -sh "$O"
