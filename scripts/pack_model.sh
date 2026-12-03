#!/usr/bin/env bash
# Owner 2026-12-03 (Qwen3-VL-4B): puts the model AND its vision part (mmproj) into the debug APK (same output as
# scripts/pack_model.ps1).
#   bash scripts/pack_model.sh [folder]        (default: third_party/models/, from fetch_geniex.sh --model; else ~/Downloads)
#   bash scripts/pack_model.sh --fake <bytes> <part-bytes>   (a random stand-in model only, for the emulator test of the copy)
# Each file is split into parts (1 GiB; assets over 2 GiB are not safe on Android) as partNNN.gguf (stored, noCompress
# "gguf") + manifest.tsv (model / part lines with sizes and sha256): the model in app/src/debug/assets/model/, the mmproj
# in app/src/debug/assets/mmproj/. Sizes and sha256 are checked (Hugging Face unsloth/Qwen3-VL-4B-Instruct-GGUF). Safe to
# run again: writes into a temporary folder and moves it into place, .done marker last. The folders are git-ignored.
set -euo pipefail
cd "$(dirname "$0")/.."
PART=1073741824
pack() {  # name size sha out src
  local NAME=$1 SIZE=$2 SHA=$3 OUT=$4 SRC=$5 FAKE=${6:-0} got tmp p
  if [ "$FAKE" = 0 ]; then
    [ -f "$SRC" ] || { echo "PROBLEM: not found: $SRC"; exit 1; }
    got=$(wc -c < "$SRC" | tr -d " "); [ "$got" = "$SIZE" ] || { echo "PROBLEM: $SRC is $got bytes, expected $SIZE"; exit 1; }
    if [ -f "$OUT/.done" ] && grep -q "$SHA" "$OUT/.done"; then echo "$NAME already packed ($OUT/.done)"; return 0; fi
    echo "checking sha256 of $SRC (about a minute per GB)"
    got=$(sha256sum "$SRC" | cut -d' ' -f1); [ "$got" = "$SHA" ] || { echo "PROBLEM: $SRC sha256 $got, expected $SHA"; exit 1; }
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
  echo "$SHA $(date -u +%FT%TZ)$([ "$FAKE" = 1 ] && echo ' FAKE')" > "$tmp/.done"
  rm -rf "${OUT:?}"; mv "$tmp" "$OUT"
  cat "$OUT/manifest.tsv"
  echo "OK: $OUT ($(ls "$OUT" | grep -c "\.gguf$") parts)"
}
if [ "${1:-}" = "--fake" ]; then
  PART=$3; SRC=$(mktemp); head -c "$2" /dev/urandom > "$SRC"
  pack Qwen3-VL-4B-Instruct-Q4_0.gguf "$2" "$(sha256sum "$SRC" | cut -d' ' -f1)" app/src/debug/assets/model "$SRC" 1
  rm -f "$SRC"; exit 0
fi
DIR=${1:-third_party/models}
[ -f "$DIR/Qwen3-VL-4B-Instruct-Q4_0.gguf" ] || [ -n "${1:-}" ] || DIR="$HOME/Downloads"
pack Qwen3-VL-4B-Instruct-Q4_0.gguf 2375774496 09965766e92778b591ab9da5209463b843d000449b38d909055b399d8dbd3d76 \
  app/src/debug/assets/model "$DIR/Qwen3-VL-4B-Instruct-Q4_0.gguf"
pack mmproj-F16.gguf 836180640 1b9f4e92f0fbda14d7d7b58baed86039b8a980fe503d9d6a9393f25c0028f1fc \
  app/src/debug/assets/mmproj "$DIR/mmproj-F16.gguf"
