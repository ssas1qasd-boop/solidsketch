#!/usr/bin/env bash
# plan=qairt-aihub-lora-explore (owner 2026-12-16 07:04 "اختياري رقم ١", 07:24 "استنى الاختيار ١"): first look at the switchable
# role LoRA graph before building the 4 lora-<role>.bin. AR-128 only, worker role: base + stage 4 merged (attention + mlp) with the
# worker LoRA as branches on attention SHA + mlp convs (lora_graphs.py) -> qairt-lora-model-creator. Prints what the next steps
# depend on: attach-point topology and alpha input, LoRA tensor names/shapes and scaling vs the HF adapter, tensor-name overlap
# with the float graph, and how much of the AI Hub worker encodings (Kaggle dataset solidsketch-h2l-aihub-worker) map by name.
# Builds nothing for the phone.
set -uo pipefail
O=${1:-out}; S=${QAIRT_SDK:?}; H=$(cd "$(dirname "$0")" && pwd); W=/mnt/q/le; mkdir -p "$W" "$O"
step() { local n=$1; shift; echo "## $n $(date -u +%H:%M)"; "$@" > "$W/$n.log" 2>&1; local rc=$?; echo "rc=$rc $(date -u +%H:%M)"; tail -${TL:-25} "$W/$n.log" | cut -c1-600 | sed 's/^/    /'; cp "$W/$n.log" "$O/" 2>/dev/null; return $rc; }
SWAP_G=${SWAP_G:-32} . "$H/venv.sh"; echo "model: $MD"; df -h / /mnt | tail -2
export NPU_KERNELS="solidsketch-lora-s4 solidsketch-s5w-stage4-e2b-worker"; . "$H/adapters.sh"
export LG_BASE=${TL_MERGE_CHAIN%%:*} LG_ROLE=${TL_MERGE_CHAIN##*:}; echo "base adapter $LG_BASE, role adapter $LG_ROLE"
export QAIRT_SDK_ROOT="$S" QNN_SDK_ROOT="$S" PYTHONPATH="$S/lib/python:${PYTHONPATH:-}" LD_LIBRARY_PATH="$S/lib/x86_64-linux-clang:${LD_LIBRARY_PATH:-}"
B=$S/bin/x86_64-linux-clang; G=$W/g
# one export per process (two in one process lost the runner twice, cause not confirmed); memory/disk ticks like npu-stage2
( while sleep 120; do echo "$(date -u +%H:%M) $(free -m | awk '/Mem/{print "mem "$3} /Swap/{print "swap "$3}' | tr '\n' ' ') $(df -h /mnt | awk 'NR==2{print "disk "$3}')"; done ) &
LG_PART=base TL=40 step graphs_base /mnt/q/vh/bin/python -u "$H/lora_graphs.py" "$MD" "$G" 35 128 8192 || exit 1
LG_PART=role TL=20 step graphs_role /mnt/q/vh/bin/python -u "$H/lora_graphs.py" "$MD" "$G" 35 128 8192 || exit 1
df -h / /mnt | tail -2
step creator python3.12 "$B/qairt-lora-model-creator" --lora_config "$G/lora.yaml" --output_dir "$G/creator" --quant_updatable_mode none || exit 1
ls -la "$G/creator" | head -20
E=/mnt/q/le/enc; [ -f "$E/aihub_enc.json" ] || kaggle datasets download -d "$KU/solidsketch-h2l-aihub-worker" -f aihub_enc.json -p "$E" 2>&1 | tail -1
[ -f "$E/aihub_enc.json" ] || { f=$(find "$E" -name '*.zip' | head -1); [ -n "$f" ] && (cd "$E" && unzip -oq "$f"); }
TL=120 step inspect /mnt/q/vh/bin/python -u "$H/lora_explore.py" "$G" "$LG_ROLE" "$E/aihub_enc.json"
du -sh "$G"/* 2>/dev/null
