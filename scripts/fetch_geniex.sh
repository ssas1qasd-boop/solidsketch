#!/usr/bin/env bash
# AI engine (debug builds only, owner 2026-12-03): llama.cpp + the GGML Hexagon backend, as built in Qualcomm AI Hub
# GenieX 0.12.0 (Android AAR on Maven Central, BSD-3-Clause; the .so files carry the Qualcomm terms in docs/LICENSES.md).
# Takes 8 libraries out of the AAR into app/src/debug/jniLibs/arm64-v8a/ (git-ignored). Safe to run again:
# download to .part, sha256 check, then rename; every library size + sha256 checked; .done marker written last.
# Optional: --model  also downloads the Gemma 4 E2B QAT Q4_0 GGUF (3.35 GB) to third_party/models/ (for pack_model.sh).
set -euo pipefail
cd "$(dirname "$0")/.."
VER=0.12.0
AAR_URL="https://repo1.maven.org/maven2/com/qualcomm/qti/geniex-android/$VER/geniex-android-$VER.aar"
AAR_SHA=a758c08c5a5e6ad93cead3ff933c91fb64ff13bb8dd91054c3238ebe6da4b645
MODEL_URL="https://huggingface.co/google/gemma-4-E2B-it-qat-q4_0-gguf/resolve/main/gemma-4-E2B_q4_0-it.gguf"
MODEL_NAME=gemma-4-E2B_q4_0-it.gguf
MODEL_SIZE=3349516256
MODEL_SHA=fa401b55b07ee70a54c6dae3903c783a6e65064312529ea57175cb5f8dec6634
OUT=app/src/debug/jniLibs/arm64-v8a
CACHE=third_party/geniex
# name size sha256
LIBS="libllama.so 4265600 e1ad3f2823f3db000ae1c141cd34095557308f80853decea88f4653fb2f426e4
libggml.so 30464 deb46c2a9ab56691ac680014eba771c8c18d8bbf90668bf33e7e8bf495d2f49f
libggml-base.so 1043016 be1c454389d5f156c6d0ed15c15d224be53c16fb32c385e90830c0d653ede2be
libggml-cpu.so 874312 90337cf6867012ee27cce8fce6daa79c1933738896ad55500d87565da7a136cc
libggml-opencl.so 4503720 7a2df28577fb55fa36641358817ae3e5b8fe6ec44c56815a1bfd1d954ceb89fe
libggml-hexagon.so 1036328 61bb650ae7ef205a4279cd318a56ec94026b0a3dd1c64de561893bce14456051
libggml-htp-v79.so 951184 bdf408aa124a57a282440358d77adb0760ec915a96d3ea2a75a25bbbaa2b99c6
libggml-htp-v81.so 967572 82144b0bd100faeba0e86797b37befc52d0b77e51f0945cb442217ded73fa71b"

sha() { if command -v sha256sum >/dev/null; then sha256sum "$1" | cut -c1-64; else shasum -a 256 "$1" | cut -c1-64; fi; }
size() { wc -c < "$1" | tr -d ' '; }
get() {  # url file sha [size]
  local url=$1 f=$2 want=$3 n
  if [ -f "$f" ] && [ "$(sha "$f")" = "$want" ]; then return 0; fi
  for n in 1 2 3 4; do
    echo "downloading $url (try $n)"
    if curl -fL --retry 3 -C - -o "$f.part" "$url"; then break; fi
    sleep $((n * 5))
  done
  [ -f "$f.part" ] || { echo "PROBLEM: download failed: $url"; exit 1; }
  local got; got=$(sha "$f.part")
  if [ "$got" != "$want" ]; then echo "PROBLEM: $f.part sha256 $got, expected $want (removed)"; rm -f "$f.part"; exit 1; fi
  mv "$f.part" "$f"
}

check_libs() {
  local ok=0 name sz sh
  while read -r name sz sh; do
    [ -f "$OUT/$name" ] && [ "$(size "$OUT/$name")" = "$sz" ] && [ "$(sha "$OUT/$name")" = "$sh" ] || ok=1
  done <<< "$LIBS"
  return $ok
}

if [ -f "$OUT/.done" ] && check_libs; then
  echo "OK: GenieX $VER libraries already in $OUT"
else
  mkdir -p "$CACHE" "$OUT"
  rm -f "$OUT/.done"
  get "$AAR_URL" "$CACHE/geniex-android-$VER.aar" "$AAR_SHA"
  TMP="$CACHE/x.tmp"; rm -rf "${TMP:?}"; mkdir -p "$TMP"
  # unzip, else the JDK's jar (Git Bash on Windows may have no unzip)
  NAMES=$(while read -r name sz sh; do printf 'jni/arm64-v8a/%s ' "$name"; done <<< "$LIBS")
  if command -v unzip >/dev/null; then (cd "$TMP" && unzip -q "../geniex-android-$VER.aar" $NAMES)
  else (cd "$TMP" && jar xf "../geniex-android-$VER.aar" $NAMES); fi
  while read -r name sz sh; do
    f="$TMP/jni/arm64-v8a/$name"
    [ -f "$f" ] || { echo "PROBLEM: $name missing in the AAR"; exit 1; }
    [ "$(size "$f")" = "$sz" ] || { echo "PROBLEM: $name is $(size "$f") bytes, expected $sz"; exit 1; }
    [ "$(sha "$f")" = "$sh" ] || { echo "PROBLEM: $name sha256 differs"; exit 1; }
    cp "$f" "$OUT/$name.part" && mv "$OUT/$name.part" "$OUT/$name"
  done <<< "$LIBS"
  rm -rf "${TMP:?}"
  # the old LiteRT-LM / QNN libraries must not be packed any more
  rm -f "$OUT"/libQnn*.so "$OUT"/libLiteRt*.so "$OUT"/libGemmaModelConstraintProvider.so "$OUT"/liblitertlm*.so
  check_libs || { echo "PROBLEM: libraries do not match after copying"; exit 1; }
  echo "geniex-android $VER $(date -u +%F)" > "$OUT/.done"
  echo "OK: GenieX $VER libraries in $OUT"
fi

if [ "${1:-}" = "--model" ]; then
  mkdir -p third_party/models
  M=third_party/models/$MODEL_NAME
  if [ -f "$M" ] && [ "$(size "$M")" = "$MODEL_SIZE" ] && [ -f "$M.done" ]; then echo "OK: model already in $M"
  else
    get "$MODEL_URL" "$M" "$MODEL_SHA"
    [ "$(size "$M")" = "$MODEL_SIZE" ] || { echo "PROBLEM: $M size"; exit 1; }
    echo "$MODEL_SHA $(date -u +%F)" > "$M.done"
    echo "OK: model in $M"
  fi
fi
