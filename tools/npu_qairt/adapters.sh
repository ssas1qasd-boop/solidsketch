# sourced after venv.sh ($KU set). NPU_KERNELS="k1 k2" (owner 2026-12-14 06:29: stage 5 LoRAs the same way as the AI Hub model):
# each Kaggle kernel must read complete, its output adapter is downloaded, TL_MERGE_CHAIN=dir1:dir2 (h2l_graphs.py merges them into
# the base in that order, attention + mlp), AD = the last one.
CH=""
for k in $NPU_KERNELS; do
  s=$(kaggle kernels status "$KU/$k" 2>&1 | tail -1); echo "kernel $k: $s"
  echo "$s" | grep -qi 'complete' || { echo "PROBLEM: kernel $k is not complete, nothing built"; exit 1; }
  D=/mnt/q/ak/$k; [ -n "$(find "$D" -name adapter_model.safetensors 2>/dev/null)" ] || kaggle kernels output "$KU/$k" -p "$D" 2>&1 | tail -2
  A=$(find "$D" -name adapter_model.safetensors | grep -v -iE 'resume|checkpoint' | sort | head -1)
  # solidsketch-lora-s4 keeps its final adapter only under resume/ (the stage 5 role LoRAs were trained on that file)
  [ -n "$A" ] || A=$(find "$D" -path '*resume*' -name adapter_model.safetensors | grep -v -i checkpoint | sort | head -1)
  A=$(dirname "${A:-/none/x}")
  [ -s "$A/adapter_config.json" ] || { echo "PROBLEM: no adapter_model.safetensors + adapter_config.json in kernel $k output"; exit 1; }
  echo "adapter $k: $A ($(du -sh "$A/adapter_model.safetensors" | cut -f1))"; CH="${CH:+$CH:}$A"
done
export TL_MERGE_CHAIN="$CH"; AD=$A
