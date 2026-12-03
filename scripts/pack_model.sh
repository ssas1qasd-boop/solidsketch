#!/usr/bin/env bash
# AI-0d (owner 2026-11-26): puts the Gemma model into the debug APK (same output as scripts/pack_model.ps1).
#   bash scripts/pack_model.sh [model.gguf] [part-bytes]   (default: third_party/models/, from fetch_geniex.sh --model)
#   bash scripts/pack_model.sh --fake <bytes> <part-bytes>   (a random stand-in, for the emulator test of the copy)
# Splits the model into parts (default 1 GiB, assets over 2 GiB are not safe on Android) in app/src/debug/assets/model/
# as partNNN.gguf (stored, noCompress "gguf") + manifest.tsv (model / part lines with sizes and sha256). Checks the real
# model's size and sha256 (Hugging Face google/gemma-4-E2B-it-qat-q4_0-gguf, owner 2026-12-03). Safe to run again: writes into
# a temporary folder and moves it into place, .done marker last. The folder is git-ignored.
set -euo pipefail
cd "$(dirname "$0")/.."
NAME=gemma-4-E2B_q4_0-it.gguf
SIZE=3349516256
SHA=fa401b55b07ee70a54c6dae3903c783a6e65064312529ea57175cb5f8dec6634
OUT=app/src/debug/assets/model
PART=1073741824
if [ "${1:-}" = "--fake" ]; then
  FAKE=1; SIZE=$2; PART=$3; SRC=$(mktemp); head -c "$SIZE" /dev/urandom > "$SRC"; SHA=$(sha256sum "$SRC" | cut -d' ' -f1)
else
  FAKE=0; SRC=${1:-third_party/models/$NAME}; [ -f "$SRC" ] || [ -n "${1:-}" ] || SRC="$HOME/Downloads/$NAME"; PART=${2:-$PART}
  [ -f "$SRC" ] || { echo "PROBLEM: model not found: $SRC"; exit 1; }
  got=$(wc -c < "$SRC" | tr -d " "); [ "$got" = "$SIZE" ] || { echo "PROBLEM: $SRC is $got bytes, expected $SIZE"; exit 1; }
  [ -f "$OUT/.done" ] && grep -q "$SHA" "$OUT/.done" && { echo "model already packed ($OUT/.done)"; exit 0; }
  echo "checking sha256 of $SRC (3.3 GB, about a minute)"
  got=$(sha256sum "$SRC" | cut -d' ' -f1); [ "$got" = "$SHA" ] || { echo "PROBLEM: sha256 $got, expected $SHA"; exit 1; }
fi
tmp="$OUT.tmp"; rm -rf "${tmp:?}"; mkdir -p "$tmp"
split -b "$PART" -d -a 3 "$SRC" "$tmp/part"
{
  printf 'model\t%s\t%s\t%s\n' "$NAME" "$SIZE" "$SHA"
  for p in "$tmp"/part[0-9][0-9][0-9]; do
    mv "$p" "$p.gguf"
    printf 'part\t%s\t%s\t%s\n' "$(basename "$p").gguf" "$(wc -c < "$p.gguf" | tr -d " ")" "$(sha256sum "$p.gguf" | cut -d' ' -f1)"
  done
} > "$tmp/manifest.tsv"
[ "$FAKE" = 1 ] && rm -f "$SRC"
echo "$SHA $(date -u +%FT%TZ)$([ "$FAKE" = 1 ] && echo ' FAKE')" > "$tmp/.done"
rm -rf "${OUT:?}"; mv "$tmp" "$OUT"
cat "$OUT/manifest.tsv"
echo "OK: $OUT ($(ls "$OUT" | grep -c "\.gguf$") parts)"
