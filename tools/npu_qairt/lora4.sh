#!/usr/bin/env bash
# plans qairt-lora4-ar128 / qairt-lora4-ar1 (owner 2026-12-16 07:04 "اختياري رقم ١"): base model (Gemma 4 E2B + stage 4 merged,
# attention + mlp) with the 4 stage 5 role LoRAs (worker/retry/judge/plan) the app switches through Genie. LoRA v3, no-updateable
# quantization (one set of encodings for every role, Qualcomm docs read in run 49781881757):
#   lora_graphs.py base + worker branch graph -> qairt-lora-model-creator (template) ; lora4_sft.py: the 4 role safetensors
#   h2l_graphs.py (H2_NOEXPORT=1): calibration on training rows + graph I/O encodings of base + stage 4
#   lora4_enc.py: AI Hub stage 4 ranges widened by the 4 AI Hub merged-role models, branch float16 -> converter + quantizer
# Artifact (= plan name): ar<seq>_cl8192_q.dlc + worker/retry/judge/plan.safetensors, read by plan qairt-lora4-ctx.
set -uo pipefail
O=${1:-out}; S=${QAIRT_SDK:?}; H=$(cd "$(dirname "$0")" && pwd); SEQ=${L4_SEQ:?}; CTX=8192; G=ar${SEQ}_cl${CTX}
W=/mnt/q/l4; GD=$W/g; mkdir -p "$W" "$O" "$GD"; P=/mnt/q/vh/bin/python
step() { local n=$1; shift; echo "## $n $(date -u +%H:%M)"; "$@" > "$W/$n.log" 2>&1; local rc=$?; echo "rc=$rc $(date -u +%H:%M)"; tail -${TL:-15} "$W/$n.log" | cut -c1-500 | sed 's/^/    /'; cp "$W/$n.log" "$O/" 2>/dev/null; [ "$n" = "${L4_STOP:-}" ] && { echo "L4_STOP=$n: diagnostic stop"; exit $rc; }; return $rc; }
SWAP_G=${SWAP_G:-36} . "$H/venv.sh"; echo "model: $MD"; df -h / /mnt | tail -2
( while sleep 120; do echo "$(date -u +%H:%M) $(free -m | awk '/Mem/{print "mem "$3} /Swap/{print "swap "$3}' | tr '\n' ' ') $(df -h /mnt | awk 'NR==2{print "disk "$3}')"; done ) &
RS="worker retry judge plan"; export NPU_KERNELS="solidsketch-lora-s4$(for r in $RS; do printf ' solidsketch-s5w-stage4-e2b-%s' "$r"; done)"; EB=s4; EP=""
if [ "${L4_STAGE:-4}" = 6 ]; then   # stage 6 (plans qairt-lora4s6-*): base = the stage 6 best checkpoint, each role LoRA as s6_roles.txt picks it
  export NPU_KERNELS="solidsketch-lora-s6$(for r in $RS; do printf ' %s' "$(awk -v r="$r" '$1 == r {print $2}' "$H/s6_roles.txt")"; done)"; EB=s6; EP=s6
  echo "stage 6: kernels $NPU_KERNELS"; fi
. "$H/adapters.sh"; IFS=: read -r S4 RW RR RJ RP <<< "$TL_MERGE_CHAIN"; [ -n "$RP" ] || { echo "PROBLEM: expected 5 adapters, got $TL_MERGE_CHAIN"; exit 1; }
declare -A RA=([worker]=$RW [retry]=$RR [judge]=$RJ [plan]=$RP); unset TL_MERGE_CHAIN
EN=/mnt/q/l4enc; for k in $EB $(for r in $RS; do printf ' %s%s' "$EP" "$r"; done); do E=$EN/$k; [ -f "$E/aihub_enc.json" ] || kaggle datasets download -d "$KU/solidsketch-h2l-aihub-$k" -f aihub_enc.json -p "$E" 2>&1 | tail -1
  [ -f "$E/aihub_enc.json" ] || { f=$(find "$E" -name '*.zip' | head -1); [ -n "$f" ] && (cd "$E" && unzip -oq "$f"); }
  [ -f "$E/aihub_enc.json" ] || { echo "PROBLEM: no aihub_enc.json in private Kaggle dataset solidsketch-h2l-aihub-$k"; exit 1; }; done
CD=/mnt/q/s2cal; [ -n "$(find "$CD" -name train.jsonl 2>/dev/null)" ] || kaggle datasets download -d "$KU/solidsketch-ai-train-z2c" -p "$CD" --unzip 2>&1 | tail -1
CF=$(find "$CD" -name train.jsonl | head -1); [ -f "$CF" ] || { echo "PROBLEM: training rows missing"; exit 1; }; echo "calibration from: $CF (training rows only)"
export QAIRT_SDK_ROOT="$S" QNN_SDK_ROOT="$S" PYTHONPATH="$S/lib/python:${PYTHONPATH:-}" LD_LIBRARY_PATH="$S/lib/x86_64-linux-clang:${LD_LIBRARY_PATH:-}"; B=$S/bin/x86_64-linux-clang
# one E2B export per process (two in one process lost the runner twice, runs 49744508728 / 49758024519, cause not confirmed)
export LG_BASE=$S4 LG_ROLE=$RW
LG_PART=base TL=6 step graphs_base $P -u "$H/lora_graphs.py" "$MD" "$GD" 35 "$SEQ" "$CTX" || exit 1
LG_PART=role TL=6 step graphs_role $P -u "$H/lora_graphs.py" "$MD" "$GD" 35 "$SEQ" "$CTX" || exit 1
df -h /mnt | tail -1
TL=6 step creator python3.12 "$B/qairt-lora-model-creator" --lora_config "$GD/lora.yaml" --output_dir "$GD/creator" --quant_updatable_mode none || exit 1
ls -la "$GD/creator" | head; T=$(ls "$GD"/creator/role*.safetensors 2>/dev/null | head -1); [ -f "$T" ] || { echo "PROBLEM: creator wrote no role safetensors"; exit 1; }
rm -rf "$GD/g0"; find "$GD/base" -type f ! -name base.onnx -delete; df -h /mnt | tail -1   # disk: keep only the base graph proto (names)
mkdir -p "$W/sft"; TL=12 step sft $P -u "$H/lora4_sft.py" "$T" "$W/sft" $(for r in $RS; do printf ' %s=%s' "$r" "${RA[$r]}"; done) || exit 1
TL_NOLORA=1 TL_MERGE_CHAIN=$S4 TL_CALIB="$CF" TL_NCAL=${L4_NCAL:-32} H2_NOEXPORT=1 TL=10 step calib $P -u "$H/h2l_graphs.py" "$MD" "$GD" 35 "$SEQ" "$CTX" || exit 1
TL=8 step enc $P -u "$H/lora4_enc.py" "$GD/creator/base_model.onnx" "$GD/io_overrides.json" "$GD/base/base.onnx" "$W/ov.json" $(for k in $EB $(for r in $RS; do printf ' %s%s' "$EP" "$r"; done); do printf ' %s' "$EN/$k/aihub_enc.json"; done) || exit 1
python3.12 - "$GD" <<'PY'
import sys, onnx, numpy as np
W = sys.argv[1]; g = onnx.load(f"{W}/creator/base_model.onnx", load_external_data=False).graph
lines = open(f"{W}/input_list.txt").read().split("\n"); have = {t.split(":=")[0] for t in lines[0].split()}
for i in g.input:
    if i.name in have: continue
    np.ones([d.dim_value or 1 for d in i.type.tensor_type.shape.dim], np.float32).tofile(f"{W}/calib/{i.name}.raw")
    lines = [l + f" {i.name}:={W}/calib/{i.name}.raw" if l.strip() else l for l in lines]; print("alpha input (calibrated at 1.0):", i.name)
open(f"{W}/input_list.txt", "w").write("\n".join(lines))
PY
step convert python3.12 "$B/qairt-converter" --input_network "$GD/creator/base_model.onnx" --output_path "$W/$G.dlc" --quantization_overrides "$W/ov.json" \
  --lora_weight_list "$GD/creator/lora_tensor_names.txt" --quant_updatable_mode none || exit 1
rm -rf "$GD/creator"/base_model.* "$GD/base"; df -h /mnt | tail -1
step quantize python3.12 "$B/qairt-quantizer" --input_dlc "$W/$G.dlc" --output_dlc "$O/${G}_q.dlc" --input_list "$GD/input_list.txt" \
  --act_bitwidth 16 --weights_bitwidth 8 --float_bitwidth 16 --use_per_channel_quantization || exit 1
# evidence that the branch stayed float16 and the base is int: data types the quantized DLC reports for a few branch / base tensors
DI=$(ls "$B"/qairt-dlc-info "$B"/snpe-dlc-info 2>/dev/null | head -1)
[ -n "$DI" ] && { python3.12 "$DI" -i "$O/${G}_q.dlc" > "$W/dlcinfo.txt" 2>&1; echo "dlc-info: $(wc -l < "$W/dlcinfo.txt") lines"
  grep -iE "lora" "$W/dlcinfo.txt" | head -6 | cut -c1-300; grep -iE "mlp.*down|o_proj" "$W/dlcinfo.txt" | head -3 | cut -c1-300; }
rm -f "$W/$G.dlc"; cp "$W"/sft/{worker,retry,judge,plan}.safetensors "$W/ov.json" "$O/"; ls -la "$O"
