#!/usr/bin/env bash
# plan=qairt-lora-docs (owner 2026-12-16 07:04 option 1): print the installed SDK's own LoRA v3 workflow text (adapter_only mode,
# per use-case quant_overrides, qairt-lora-importer, context binary with adapters, Genie lora config) into the job log.
set -uo pipefail
S=${QAIRT_SDK:?}; B=$S/bin/x86_64-linux-clang; O=${1:-out}; mkdir -p "$O"
export QAIRT_SDK_ROOT="$S" QNN_SDK_ROOT="$S" PYTHONPATH="$S/lib/python:${PYTHONPATH:-}" LD_LIBRARY_PATH="$S/lib/x86_64-linux-clang:${LD_LIBRARY_PATH:-}"
echo "## qairt-lora-importer --help"; python3.12 "$B/qairt-lora-importer" --help 2>&1 | head -120
echo "## LoRA pages"; find "$S/docs" -iname "*lora*.html" | head -20
for f in $(find "$S/docs" -iname "*lora*.html" | head -12); do
  echo; echo "### $f"
  python3 - "$f" <<'PY' | grep -v '^\s*$' | head -400
import html, re, sys
t = open(sys.argv[1], errors="replace").read(); t = re.sub(r"(?s)<(script|style).*?</\1>", "", t); t = re.sub(r"(?s)^.*?<main", "<main", t)
t = re.sub(r"<(br|/p|/li|/pre|/h[1-6]|/tr)[^>]*>", "\n", t); t = re.sub(r"<[^>]+>", "", t); print(html.unescape(t))
PY
done
echo "## importer / adapter sources"; grep -rn -E "adapter_only|quant_updatable|use_case|weights_only|encodings" "$S/lib/python/qti/aisw/lora/" 2>/dev/null | grep -v "^Binary" | cut -c1-220 | head -80
