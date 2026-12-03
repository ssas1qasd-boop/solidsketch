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
  for l in libllama.so libggml.so libggml-base.so libggml-cpu.so libggml-opencl.so libggml-hexagon.so libggml-htp-v79.so libggml-htp-v81.so libmtmd.so; do
    [ -s "$JNI/$l" ] || p "$JNI/$l missing (run: bash scripts/fetch_geniex.sh)"
  done
else p "GenieX libraries not fetched (run: bash scripts/fetch_geniex.sh)"; fi
ls "$JNI"/*.part >/dev/null 2>&1 && p "half-downloaded .part files in $JNI (run fetch_geniex.sh again)"
# 3) the packed model and its vision part (scripts/pack_model.sh): Qwen3-VL-4B only, the old Gemma GGUF gone
packed() {  # folder name
  local D=$1 N=$2 total=0 kind name size sha f got want
  if [ -f "$D/.done" ] && [ -f "$D/manifest.tsv" ]; then
    while IFS=$'\t' read -r kind name size sha; do
      [ "$kind" = part ] || continue
      f="$D/$name"
      [ -f "$f" ] || { p "$f missing"; continue; }
      got=$(wc -c < "$f" | tr -d ' ')
      [ "$got" = "$size" ] || p "$f is $got bytes, manifest says $size"
      [ "$size" -lt 2147483648 ] || p "$f is 2 GiB or more (Android assets must stay under 2 GiB)"
      case "$name" in *.gguf) ;; *) p "$f: parts must end in .gguf (stored, not compressed)";; esac
      total=$((total + got))
    done < "$D/manifest.tsv"
    want=$(awk -F'\t' '$1=="model"{print $3}' "$D/manifest.tsv")
    [ "$total" = "$want" ] || p "$D: parts add up to $total bytes, manifest says $want"
    grep -q "$N" "$D/manifest.tsv" || p "$D/manifest.tsv is not $N (delete $D and run pack_model.sh)"
    echo "OK: $N packed, $total bytes in $(grep -c '^part' "$D/manifest.tsv") parts"
  else p "$N not packed (run: bash scripts/fetch_geniex.sh --model, then bash scripts/pack_model.sh), or pass --no-model"; fi
}
if [ "${1:-}" != "--no-model" ]; then
  packed "$MODEL" Qwen3-VL-4B-Instruct-Q4_0.gguf
  packed app/src/debug/assets/mmproj mmproj-F16.gguf
fi
grep -qs "gemma" "$MODEL/manifest.tsv" && p "$MODEL still holds the Gemma GGUF parts (delete the folder, see docs/ai/PC-BUILD.md)"
grep -q "'gguf'" app/build.gradle || p "app/build.gradle: noCompress has no 'gguf' (the parts would be compressed)"
[ "$fail" = 0 ] && echo "OK: ready to build" || exit 1
