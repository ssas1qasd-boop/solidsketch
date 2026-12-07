#!/usr/bin/env bash
# QAIRT LoRA build path step 1b: the exact LoRA flags and documented flow of the installed SDK (help texts, LoRA docs and
# examples shipped in the zip), so steps 2-4 use this version's real options. Writes <out>/help.md.
# Usage: bash tools/npu_qairt/help.sh <sdk root> [out]
set -uo pipefail
S=$1; O=${2:-build/npu_qairt}; mkdir -p "$O"
export QAIRT_SDK_ROOT="$S" QNN_SDK_ROOT="$S" PYTHONPATH="$S/lib/python:${PYTHONPATH:-}" LD_LIBRARY_PATH="$S/lib/x86_64-linux-clang:${LD_LIBRARY_PATH:-}"
B=$S/bin/x86_64-linux-clang
{
echo "# QAIRT help ($(cat "$S/.done" 2>/dev/null))"
for t in qairt-lora-model-creator qairt-converter qairt-quantizer qairt-lora-importer; do echo; echo "## $t --help"; echo '```'; python3 "$B/$t" --help 2>&1 | head -150; echo '```'; done
for t in qnn-context-binary-generator qnn-context-binary-utility; do echo; echo "## $t --help"; echo '```'; "$B/$t" --help 2>&1 | head -120; echo '```'; done
echo; echo "## Genie configs: Gemma 4 E2B HTP and the llama3-3b LoRA one"
for f in $(find "$S/examples" -path "*Genie/configs*" \( -name "gemma4-e2b-htp.json" -o -name "gemma4-image-encoder.json" -o -name "llama3-3b-htp-loraV1.json" -o -name "*gemma4*lut*.json" \) | head -4); do echo; echo "### $f"; echo '```'; head -c 5000 "$f"; echo '```'; done
echo; echo "## Genie docs: model I/O tensor names (what the dialog engine binds)"; echo '```'
for f in $(grep -rli -E "past_key|position_ids_cos|inputs_embeds|input_embeds|per_layer_inputs|swa_attention_mask" "$S/docs" "$S/examples" --include=*.html --include=*.md --include=*.py --include=*.json --include=*.txt 2>/dev/null | grep -v -i lora | head -8); do echo "### $f"; python3 -c "import html,re,sys; t=re.sub(r'<[^>]+>','',open(sys.argv[1],errors='replace').read()); t=html.unescape(t); [print(t[max(0,m.start()-300):m.start()+500].replace('\n',' ')+'\n--') for m in list(re.finditer(r'past_key|position_ids_cos|inputs_embeds|input_embeds|per_layer',t))[:6]]" "$f"; done
echo '```'
echo; echo "## Gemma 4 E2B example tree"; echo '```'; find "$S/examples" -ipath "*gemma4*" | head -40; echo '```'
echo; echo "## LoRA docs (the SDK's LoRA pages as text)"
for f in $(find "$S/docs" -iname "*lora*.html" | head -12); do
  echo; echo "### $f"; echo '```'; python3 -c "import html,re,sys; t=open(sys.argv[1],errors='replace').read(); t=re.sub(r'(?s)<(script|style).*?</\1>','',t); t=re.sub(r'(?s)^.*?<main','<main',t); t=re.sub(r'<[^>]+>','',t); t=html.unescape(t); print(re.sub(r'\n\s*\n+','\n',t)[:9000])" "$f"; echo '```'; done
echo; echo "## LoRA v3 config keys (qti/aisw/lora sources)"; echo '```'
grep -n -E "expected_keys|\[\"[a-z_]+\"\]|\.get\(\"[a-z_]+\"|attach_point_onnx_mapping|lora_config|target_modules|safetensor|alpha" "$S"/lib/python/qti/aisw/lora/preprocessing.py "$S"/lib/python/qti/aisw/lora/helpers.py 2>/dev/null | head -80
echo '```'; echo; echo "## pre blocks of the LoRA v3 page (examples)"; echo '```'
python3 -c "import html,re,sys; t=open(sys.argv[1],errors='replace').read(); [print(html.unescape(re.sub(r'<[^>]+>','',b))[:1500]+'\n----') for b in re.findall(r'(?s)<pre>(.*?)</pre>',t)[:14]]" "$S/docs/QAIRT-Docs/QNN/general/tutorial/lora_v3_overview.html" 2>&1 | head -260
echo '```'
echo; echo "## LoraConfigParser (the YAML the model creator reads)"; echo '```'; grep -n -A60 "class LoraConfigParser" "$S/lib/python/qti/aisw/lora/preprocessing.py" 2>/dev/null | head -90; echo '```'
echo; echo "## LoRA files in the SDK"; echo '```'; find "$S" -iname "*lora*" | head -60; echo '```'
for f in $(find "$S" -maxdepth 0 \( -iname "*lora*.md" -o -iname "*lora*.txt" -o -iname "*lora*.yaml" -o -iname "*lora*.json" -o -iname "*lora*.py" -o -iname "*lora*.html" \) | head -12); do
  echo; echo "### $f"; echo '```'; sed -e 's/<[^>]*>//g' "$f" | grep -v '^\s*$' | head -120; echo '```'; done
echo; echo "## Genie / LLM examples (dirs)"; echo '```'; find "$S/examples" -maxdepth 3 -type d | grep -i -E "genie|llm|gen_ai|lora" | head -40; echo '```'
echo; echo "## Gemma mentions"; echo '```'; grep -rli gemma "$S/examples" "$S/docs" 2>/dev/null | head -20; echo '```'
echo; echo "## Python deps the converter wants"; echo '```'; python3 "$B/qairt-converter" --version 2>&1 | head -5; ls "$S/lib/python" | head; cat "$S"/bin/check-python-dependency 2>/dev/null | grep -E "==|>=" | head -40; echo '```'
} > "$O/help.md"
cat "$O/help.md"
