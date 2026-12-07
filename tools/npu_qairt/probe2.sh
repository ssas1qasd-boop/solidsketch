#!/usr/bin/env bash
# Probe 2 (owner 2026-12-07): the I/O contract Genie's Gemma 4 engine binds. The SDK ships Genie's source as an example
# (examples/Genie/Genie/src), so the tensor names come from that source; plus Qualcomm's prebuilt E2B bundle metadata on HF.
set -uo pipefail
S=${QAIRT_SDK:?}; O=${1:-out}; mkdir -p "$O"; P=$O/probe2.md; G=$S/examples/Genie/Genie/src
{
echo "## A. qnn-htp engine files"; echo '```'; find "$G/qualla/engines/qnn-htp" -type f | sed "s#$G/##" | head -80; echo '```'
echo "## B. string literals that look like tensor names (qnn-htp engine + dialogs)"; echo '```'
grep -rhoE '"[a-zA-Z_%{}0-9]*(_in|_out|_ids|_mask|_cos|_sin|logits|embeds?|_embedding[s]?|position[a-z_]*|_index|past_[a-z_%{}0-9]*|swa_[a-z_%{}0-9]*|per_layer[a-z_]*|_scale)[a-zA-Z_%{}0-9]*"' "$G/qualla/engines/qnn-htp" "$G/qualla/dialogs" 2>/dev/null | sort | uniq -c | sort -rn | head -120; echo '```'
echo "## C. how KV tensor names are built (format / regex / suffix code)"; echo '```'
grep -rnE 'past_|_in"|_out"|regex|std::format|fmt::format|sprintf|"key"|"value"|kv_dim|cache_index|perlayer|per_layer|lut|anchor|rope|position_ids|input_ids|inputs_embeds|swa' "$G/qualla/engines/qnn-htp" 2>/dev/null | grep -vE '^\s*//' | cut -c1-260 | head -200; echo '```'
echo "## D. graph-name rules (ar/cl, weight sharing, split)"; echo '```'
grep -rnE '"ar[0-9]*|_ar|_cl|ar%|cl%|graph_name|graphName|variant|_of_' "$G/qualla/engines/qnn-htp" 2>/dev/null | cut -c1-240 | head -80; echo '```'
echo "## E. LoRA binding in the engine"; echo '```'
grep -rnE 'lora|alpha|adapter' "$G/qualla/engines/qnn-htp" 2>/dev/null | cut -c1-240 | head -80; echo '```'
echo "## F. Qualcomm Gemma-4-E2B-it on HF (inspect only, never ship)"; echo '```'
for f in release_assets.json README.md; do echo "--- $f"; curl -sL "https://huggingface.co/qualcomm/Gemma-4-E2B-it/resolve/main/$f" | head -c 9000; echo; done; echo '```'
} > "$P" 2>&1
wc -c "$P"; head -c 90000 "$P"
