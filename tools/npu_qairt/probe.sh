#!/usr/bin/env bash
# QAIRT path: what tensor names / I/O contract Genie's Gemma 4 engine binds (owner 2026-12-07 ~16:00), cheapest sources
# first; and the creator's config parser source. Writes <out>/probe.md. Usage: QAIRT_SDK=<root> bash tools/npu_qairt/probe.sh [out]
set -uo pipefail
S=${QAIRT_SDK:?}; O=${1:-build/npu_qairt}; mkdir -p "$O"; P=$O/probe.md
{
echo "# probe"
echo "## creator: preprocessing.py 140-330"; echo '```'; sed -n 140,330p "$S/lib/python/qti/aisw/lora/preprocessing.py"; echo '```'
echo "## helpers.py 1-84"; echo '```'; sed -n 1,84p "$S/lib/python/qti/aisw/lora/helpers.py"; echo '```'
echo "## (2) strings in libGenie (tensor-name patterns)"; for f in $(find "$S/lib" -name "libGenie.so" | grep -E "x86_64-linux|aarch64-android" | head -2); do echo "### $f"; echo '```'
  strings -n 4 "$f" | grep -E "^(past_|swa_)|_cos$|_sin$|position_ids|per_layer|perlayer|ple_|inputs?_embed|input_ids|attention_mask|logits|_key|_value|kv_|lut|anchor|cache" | sort -u | head -120; echo '```'; done
echo "## (2b) libGenie: tensor-like names and name formats"; echo '```'
for f in $(find "$S/lib" -name "libGenie.so" | grep aarch64-android | head -1); do strings -n 5 "$f" | grep -E "^[a-z_]*(_in|_out|_cos|_sin|_ids|_embeds?|_mask|_inputs?|logits)$|\{\}_(in|out)|_\{\}_|per_layer|ple_|position" | sort -u | head -80; done; echo '```'
echo "## (3) SDK text files naming gemma4 / per-layer / kv"; echo '```'
grep -rIl -i -E "gemma4|gemma-4|per_layer|perlayer" "$S" --exclude-dir=lib 2>/dev/null | grep -v -E "\.(pdf|png|so)$" | head -30; echo '```'
for f in $(grep -rIl -i -E "gemma4|gemma-4" "$S/examples" "$S/docs" 2>/dev/null | grep -v -E "configs/gemma4|\.png" | head -6); do echo "### $f"; echo '```'
  python3 -c "import html,re,sys; t=html.unescape(re.sub(r'<[^>]+>','',open(sys.argv[1],errors='replace').read())); [print(t[max(0,m.start()-400):m.start()+700].replace('\n',' ')+'\n--') for m in list(re.finditer(r'(?i)gemma.?4',t))[:4]]" "$f"; echo '```'; done
echo "## genie-t2t-run (x86) help"; echo '```'; LD_LIBRARY_PATH="$S/lib/x86_64-linux-clang" "$S/bin/x86_64-linux-clang/genie-t2t-run" --help 2>&1 | head -40; echo '```'
echo "## (1) Qualcomm prebuilt Gemma bundles on Hugging Face (API)"; echo '```'
curl -sSfL "https://huggingface.co/api/models?author=qualcomm&search=gemma&limit=40" 2>&1 | python3 -c "import json,sys; [print(m['id']) for m in json.load(sys.stdin)]" 2>&1 | head -40; echo '```'
for r in qualcomm/Gemma-4-E2B-it qualcomm/Gemma-3-1B-it qualcomm/gemma-3-1b-it; do echo "### $r files"; echo '```'
  curl -sSfL "https://huggingface.co/api/models/$r/tree/main?recursive=1" 2>&1 | python3 -c "import json,sys; [print(f['path'], f.get('size')) for f in json.load(sys.stdin)]" 2>&1 | head -30; echo '```'; done
} > "$P" 2>&1
head -c 30000 "$P"; sed -n "/## (3) SDK/,$ p" "$P" | head -c 25000
