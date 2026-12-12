#!/usr/bin/env bash
# plan=qairt-enc-info (owner 2026-12-12 15:35 "ابدأ لسرعة", layer check): the HTP refused --debug per-tensor dumps (run 49002564925,
# "Graph Finalize failure"), so read the per-tensor quantization ranges stored in the phone's quantized AR-128 DLC instead. Host only.
set -uo pipefail
O=${1:-out}; S=${QAIRT_SDK:?}; W=/mnt/q/qc; mkdir -p "$W" "$O"
export QAIRT_SDK_ROOT="$S" QNN_SDK_ROOT="$S" PYTHONPATH="$S/lib/python:${PYTHONPATH:-}" LD_LIBRARY_PATH="$S/lib/x86_64-linux-clang:${LD_LIBRARY_PATH:-}"
B=$S/bin/x86_64-linux-clang
A=$(gh api "repos/$GITHUB_REPOSITORY/actions/artifacts?name=qairt-npu-nolora-ar128&per_page=1" -q '.artifacts[0].workflow_run.id'); echo "quantized DLC from run $A"
gh run download "$A" -R "$GITHUB_REPOSITORY" -n qairt-npu-nolora-ar128 -D "$W/dl" || exit 1; QD=$(find "$W/dl" -name '*_q.dlc' | head -1); ls -la "$QD"
ls "$B" | grep -i -E 'dlc|info|view' ; ls "$S/lib/python/qti/aisw" 2>/dev/null | tr '\n' ' '; echo
for t in qairt-dlc-info snpe-dlc-info qnn-dlc-info; do [ -e "$B/$t" ] || continue; python3.12 "$B/$t" -i "$QD" > "$W/dlcinfo.txt" 2>&1 || "$B/$t" -i "$QD" > "$W/dlcinfo.txt" 2>&1; echo "dlcinfo via $t rc=$? lines=$(wc -l < "$W/dlcinfo.txt")"; break; done
cp "$W/dlcinfo.txt" "$O/" 2>/dev/null
echo "== head"; head -40 "$W/dlcinfo.txt" | cut -c1-300
echo "== inputs/mask/embeds lines"; grep -n -i -E 'inputs_embeds|per_layer_inputs|attention_mask|position_ids|logits' "$W/dlcinfo.txt" | head -30 | cut -c1-300
echo "== encoding-like lines (sample)"; grep -n -i -E 'min|max|delta|scale|offset|bitwidth|bw' "$W/dlcinfo.txt" | head -25 | cut -c1-300
python3.12 - "$W/dlcinfo.txt" <<'PY'
import re, sys
num = r"(-?\d+(?:\.\d+)?(?:[eE][-+]?\d+)?)"
rows = []
for i, l in enumerate(open(sys.argv[1], errors="replace")):
    mn = re.search(r"min[^0-9\-]{0,4}" + num, l, re.I); mx = re.search(r"max[^0-9\-]{0,4}" + num, l, re.I)
    if mn and mx:
        a, b = float(mn.group(1)), float(mx.group(1)); rows.append((b - a, i + 1, a, b, l.strip()[:200]))
print("== tensors with an encoding range:", len(rows))
for r in sorted(rows, reverse=True)[:40]: print("  range=%.4g line %d [%.4g, %.4g] %s" % (r[0], r[1], r[2], r[3], r[4]))
PY
