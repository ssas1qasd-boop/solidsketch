#!/usr/bin/env bash
# Before a debug build on the owner's PC (owner 2026-12-03): the AI engine files are in place and the old ones are gone.
#   bash scripts/check_before_build.sh            (the APK with the model packed: needs app/src/debug/assets/model)
#   bash scripts/check_before_build.sh --no-model (the CI / emulator APK: the model is read from Download)
# Prints OK or PROBLEM lines; exit code 1 on any PROBLEM.
set -uo pipefail
cd "$(dirname "$0")/.."
fail=0
p() { echo "PROBLEM: $*"; fail=1; }
JNI=app/src/debug/jniLibs/arm64-v8a
MODEL=app/src/debug/assets/model
# 1) the old LiteRT-LM engine must be gone
old=$(find app/src/debug/assets "$JNI" -maxdepth 2 \( -name '*.litertlm' -o -name 'libQnn*.so' -o -name 'libLiteRt*.so' \
      -o -name 'liblitertlm*.so' -o -name 'libGemmaModelConstraintProvider.so' \) 2>/dev/null)
[ -z "$old" ] || p "old LiteRT-LM / QNN files still there (delete them, see docs/ai/PC-BUILD.md step 1):
$old"
[ -d app/src/debug/assets/npu ] && p "old folder app/src/debug/assets/npu still there (delete it)"
grep -q "litertlm" app/build.gradle && p "app/build.gradle still names litertlm"
# 2) GenieX libraries (scripts/fetch_geniex.sh)
if [ -f "$JNI/.done" ]; then
  for l in libllama.so libggml.so libggml-base.so libggml-cpu.so libggml-opencl.so libggml-hexagon.so libggml-htp-v79.so libggml-htp-v81.so; do
    [ -s "$JNI/$l" ] || p "$JNI/$l missing (run: bash scripts/fetch_geniex.sh)"
  done
else p "GenieX libraries not fetched (run: bash scripts/fetch_geniex.sh)"; fi
ls "$JNI"/*.part >/dev/null 2>&1 && p "half-downloaded .part files in $JNI (run fetch_geniex.sh again)"
# 3) the packed model (scripts/pack_model.sh)
if [ "${1:-}" != "--no-model" ]; then
  if [ -f "$MODEL/.done" ] && [ -f "$MODEL/manifest.tsv" ]; then
    total=0
    while IFS=$'\t' read -r kind name size sha; do
      [ "$kind" = part ] || continue
      f="$MODEL/$name"
      [ -f "$f" ] || { p "$f missing"; continue; }
      got=$(wc -c < "$f" | tr -d ' ')
      [ "$got" = "$size" ] || p "$f is $got bytes, manifest says $size"
      [ "$size" -lt 2147483648 ] || p "$f is 2 GiB or more (Android assets must stay under 2 GiB)"
      case "$name" in *.gguf) ;; *) p "$f: parts must end in .gguf (stored, not compressed)";; esac
      total=$((total + got))
    done < "$MODEL/manifest.tsv"
    want=$(awk -F'\t' '$1=="model"{print $3}' "$MODEL/manifest.tsv")
    [ "$total" = "$want" ] || p "model parts add up to $total bytes, manifest says $want"
    grep -q "gemma-4-E2B_q4_0-it.gguf" "$MODEL/manifest.tsv" || p "$MODEL/manifest.tsv is not the Gemma 4 E2B GGUF (run pack_model.sh)"
    [ "$fail" = 0 ] && echo "OK: model packed, $total bytes in $(grep -c '^part' "$MODEL/manifest.tsv") parts"
  else p "model not packed (run: bash scripts/fetch_geniex.sh --model, then bash scripts/pack_model.sh), or pass --no-model"; fi
fi
grep -q "'gguf'" app/build.gradle || p "app/build.gradle: noCompress has no 'gguf' (the parts would be compressed)"
[ "$fail" = 0 ] && echo "OK: ready to build" || exit 1
