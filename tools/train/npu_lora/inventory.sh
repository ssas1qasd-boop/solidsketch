#!/usr/bin/env bash
# NPU LoRA step 2 (1) (owner 2026-12-07): what QAIRT 2.52 gives us for LoRA on the SM8750 NPU, CPU only, on the runner.
# Writes build/npu_lora/inventory.md: licence files and their redistribution / sublicence lines, libGenie.so and the
# HTP v79 libraries, the LoRA tools (qairt-converter --lora_weight_list, qairt-lora-importer, qnn-context-binary-generator
# --adapter_weight_config, qnn-context-binary-utility), Genie LoRA examples / Gemma mentions, and whether the Maven
# com.qualcomm.qti:qnn-runtime:2.52.0 AAR (what the app ships) contains libGenie.so. Nothing is uploaded or committed.
set -uo pipefail
cd "$(dirname "$0")/../../.."
O=build/npu_lora; mkdir -p "$O"; M=$O/inventory.md
S=$(bash tools/train/npu_lora/qairt_fetch.sh build/qairt) || { echo "PROBLEM: QAIRT download"; exit 1; }
{
echo "# QAIRT 2.52 inventory for NPU LoRA ($(date -u +%FT%TZ))"; echo; echo "SDK root: \`$S\`, $(du -sh "$S" | cut -f1)"
echo; echo "## Top level"; echo '```'; ls -la "$S"; echo '```'
echo; echo "## Licence files"; echo '```'
find "$S" -maxdepth 2 -type f \( -iname "*licen*" -o -iname "*notice*" -o -iname "*eula*" -o -iname "*terms*" \) -exec ls -la {} \;
echo '```'
L="$S/LICENSE.pdf"; command -v pdftotext > /dev/null || sudo apt-get install -y -q poppler-utils > /dev/null
if [ -f "$L" ]; then pdftotext -layout "$L" "$O/LICENSE.txt"; echo; echo "### LICENSE.pdf as text ($(wc -l < "$O/LICENSE.txt") lines, title + distribution clauses)"; echo '```'
  head -15 "$O/LICENSE.txt"; echo ...; grep -n -i -B2 -A8 -E "distribut|sublicen|redistributable|end user|object code" "$O/LICENSE.txt" | head -220; echo '```'; fi
echo; echo "## Genie configs for Gemma 4"; echo '```'; ls -la "$S"/examples/Genie/configs/ | grep -i gemma; for d in "$S"/examples/Genie/configs/gemma*; do echo "$d:"; ls "$d"; done; echo '```'
for f in; do
  echo; echo "### $f (first 60 lines)"; echo '```'; head -60 "$f"; echo '```'
  echo; echo "### $f: lines on distribution / sublicence / redistributables / open source"; echo '```'
  grep -n -i -E "distribut|sublicen|redistribut|object code|application|end user|open source|evaluation|commercial|terminat" "$f" | head -80; echo '```'
done
echo; echo "## Android arm64 runtime (lib/aarch64-android)"; echo '```'; ls -la "$S/lib/aarch64-android" 2>&1 | head -80; echo '```'
echo; echo "## Hexagon v79 (SM8750)"; echo '```'; ls -la "$S"/lib/hexagon-v79/unsigned 2>&1 | head -30; echo '```'
echo; echo "## LoRA / compile tools (bin/x86_64-linux-clang)"; echo '```'
for t in qairt-converter qairt-quantizer qairt-lora-importer qnn-context-binary-generator qnn-context-binary-utility qnn-onnx-converter genie-t2t-run qnn-genai-transformer-composer; do
  p=$(find "$S/bin" -name "$t*" | head -3 | tr '\n' ' '); echo "$t: ${p:-MISSING}"; done
echo '```'
echo; echo "## Python the tools want"; echo '```'; grep -rhoE "python ?3\.[0-9]+" "$S/bin/envsetup.sh" "$S"/bin/check-python-dependency 2>/dev/null | sort | uniq -c; ls "$S"/lib/python 2>/dev/null | head; echo '```'
echo; echo "## LoRA flags (help text, best effort)"; echo '```'
export QAIRT_SDK_ROOT="$S" QNN_SDK_ROOT="$S" PYTHONPATH="$S/lib/python:${PYTHONPATH:-}" LD_LIBRARY_PATH="$S/lib/x86_64-linux-clang:${LD_LIBRARY_PATH:-}"
"$S/bin/x86_64-linux-clang/qnn-context-binary-generator" --help 2>&1 | grep -i -E -A2 "adapter|lora|binary_section" | head -20
"$S/bin/x86_64-linux-clang/qnn-context-binary-utility" --help 2>&1 | head -15
python3 "$S/bin/x86_64-linux-clang/qairt-converter" --help 2>&1 | grep -i -E -A2 "lora" | head -12
python3 "$S/bin/x86_64-linux-clang/qairt-lora-importer" --help 2>&1 | head -25
echo '```'
echo; echo "## Genie LoRA examples and Gemma mentions"; echo '```'
grep -rl -i "\"lora\"" "$S/examples" 2>/dev/null | head -10
grep -rl -i "gemma" "$S/examples" "$S/docs" 2>/dev/null | head -15
find "$S" -iname "*lora*" | head -30
echo '```'
echo; echo "## Maven com.qualcomm.qti:qnn-runtime:2.52.0 (what the app ships)"; echo '```'
for base in https://repo1.maven.org/maven2 https://dl.google.com/android/maven2; do
  u=$base/com/qualcomm/qti/qnn-runtime/2.52.0/qnn-runtime-2.52.0
  if curl -sSfL -o "$O/q.aar" "$u.aar"; then echo "from $base"; unzip -l "$O/q.aar" | grep -E "\.so|LICEN|NOTICE" | head -40
    curl -sSfL "$u.pom" | grep -i -A3 "<license" | head -10; break; else echo "not at $base"; fi; done
echo '```'
} > "$M" 2>&1
cat "$M"
grep -q "libGenie.so" "$M" && echo "OK: libGenie.so in the SDK" || echo "PROBLEM: no libGenie.so"
