#!/usr/bin/env bash
# Portable host C++ compiler (llvm-mingw, clang for Windows) for host-side native tests. Build-only, not shipped.
# Safe to rerun: .part download, sha256 check, unzip to a temp dir, .done marker last.
# Usage: scripts/fetch_host_toolchain.sh        Result: third_party/llvm-mingw/bin/clang++.exe
set -euo pipefail
cd "$(dirname "$0")/.."
V=20261006; NAME=llvm-mingw-$V-ucrt-x86_64; SUM=317492c456aa27ee607a5919f1d2d38dcdc1112516a24d0bf4b00d078f52d17a
TP=third_party; DL=$TP/_downloads; DEST=$TP/llvm-mingw
mkdir -p "$DL" logs
[ -f "$DEST/.done" ] && { echo "done already: $DEST"; exit 0; }
f=$DL/$NAME.zip
if ! { [ -f "$f" ] && echo "$SUM  $f" | sha256sum -c --status; }; then
  rm -f "$f"
  curl -fL --retry 3 --connect-timeout 30 -C - -o "$f.part" "https://github.com/mstorsjo/llvm-mingw/releases/download/$V/$NAME.zip"
  echo "$SUM  $f.part" | sha256sum -c --status || { echo "CHECKSUM MISMATCH"; rm -f "$f.part"; exit 1; }
  mv "$f.part" "$f"
fi
rm -rf "$DEST" "$DEST.tmp"; mkdir -p "$DEST.tmp"
unzip -q "$f" -d "$DEST.tmp"
mv "$DEST.tmp/$NAME" "$DEST"; rmdir "$DEST.tmp"
printf 'archive=%s\nsha256=%s\ndate=%s\n' "$NAME.zip" "$SUM" "$(date -u +%FT%TZ)" > "$DEST/.done"
echo "OK: $("$DEST/bin/clang++.exe" --version | head -1)"
