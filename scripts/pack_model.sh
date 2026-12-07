#!/usr/bin/env bash
# AI-0d (owner 2026-11-26): puts the Gemma model into the debug APK (same output as scripts/pack_model.ps1).
#   bash scripts/pack_model.sh [model.litertlm] [part-bytes]
#   bash scripts/pack_model.sh --fake <bytes> <part-bytes>   (a random stand-in, for the emulator test of the copy)
#   bash scripts/pack_model.sh --any <model.litertlm> [part-bytes]   (owner 2026-12-06 13:10 Cairo: a stage build, e.g. the
#     QAIRT 2.52 NPU model; name, size and sha256 taken from the file; header must be LITERTLM). PACK_OUT overrides the folder.
# Splits the model into parts (default 1 GiB, assets over 2 GiB are not safe on Android) in app/src/debug/assets/model/
# as partNNN.litertlm (stored, noCompress) + manifest.tsv (model / part lines with sizes and sha256). Checks the real model's
# size and sha256 (Hugging Face litert-community/gemma-4-E2B-it-litert-lm, commit 6b78abd0). Safe to run again: writes into
# a temporary folder and moves it into place, .done marker last. The folder is git-ignored.
set -euo pipefail
cd "$(dirname "$0")/.."
NAME=gemma-4-E2B-it_qualcomm_sm8750.litertlm
SIZE=3016294400
SHA=41dd675fbe735b6029012b5576a5716bac614fd8156de0128db4c9dff3cebd4e
OUT=${PACK_OUT:-app/src/debug/assets/model}
PART=1073741824
if [ "${1:-}" = "--fake" ]; then
  FAKE=1; SIZE=$2; PART=$3; SRC=$(mktemp); head -c "$SIZE" /dev/urandom > "$SRC"; SHA=$(sha256sum "$SRC" | cut -d' ' -f1)
elif [ "${1:-}" = "--any" ]; then
  FAKE=0; SRC=${2:-}; PART=${3:-$PART}
  [ -f "$SRC" ] || { echo "PROBLEM: model not found: $SRC"; exit 1; }
  # NPU LoRA APK (owner 2026-12-07): or the Genie bundle genie.tar (ustar, stored; ai-genie unpacks it on the phone)
  case "$SRC" in *.tar) tar -tf "$SRC" > /dev/null || { echo "PROBLEM: $SRC is not a tar"; exit 1; };;
    *) [ "$(head -c 8 "$SRC")" = LITERTLM ] || { echo "PROBLEM: $SRC is not a LiteRT-LM model (no LITERTLM header)"; exit 1; };; esac
  NAME=$(basename "$SRC"); SIZE=$(stat -c %s "$SRC")
  echo "checking sha256 of $SRC ($SIZE bytes)"; SHA=$(sha256sum "$SRC" | cut -d' ' -f1)
else
  FAKE=0; SRC=${1:-"$HOME/Downloads/$NAME"}; PART=${2:-$PART}
  [ -f "$SRC" ] || { echo "PROBLEM: model not found: $SRC"; exit 1; }
  got=$(stat -c %s "$SRC"); [ "$got" = "$SIZE" ] || { echo "PROBLEM: $SRC is $got bytes, expected $SIZE"; exit 1; }
  [ -f "$OUT/.done" ] && grep -q "$SHA" "$OUT/.done" && { echo "model already packed ($OUT/.done)"; exit 0; }
  echo "checking sha256 of $SRC (3 GB, about a minute)"
  got=$(sha256sum "$SRC" | cut -d' ' -f1); [ "$got" = "$SHA" ] || { echo "PROBLEM: sha256 $got, expected $SHA"; exit 1; }
fi
tmp="$OUT.tmp"; rm -rf "$tmp"; mkdir -p "$tmp"
split -b "$PART" -d -a 3 "$SRC" "$tmp/part"
{
  printf 'model\t%s\t%s\t%s\n' "$NAME" "$SIZE" "$SHA"
  for p in "$tmp"/part[0-9][0-9][0-9]; do
    mv "$p" "$p.litertlm"
    printf 'part\t%s\t%s\t%s\n' "$(basename "$p").litertlm" "$(stat -c %s "$p.litertlm")" "$(sha256sum "$p.litertlm" | cut -d' ' -f1)"
  done
} > "$tmp/manifest.tsv"
[ "$FAKE" = 1 ] && rm -f "$SRC"
echo "$SHA $(date -u +%FT%TZ)$([ "$FAKE" = 1 ] && echo ' FAKE')" > "$tmp/.done"
rm -rf "$OUT"; mv "$tmp" "$OUT"
cat "$OUT/manifest.tsv"
echo "OK: $OUT ($(ls "$OUT" | grep -c litertlm) parts)"
