#!/usr/bin/env bash
# AI plan Phase 1: DeepCAD data (MIT, https://github.com/ChrisWu1997/DeepCAD; docs/LICENSES.md) for factory tests only.
# Downloads data.tar to .part, checks the size, extracts into a temporary folder, moves it to tests/ai/factory/deepcad/data,
# writes .done last. Safe to run again. Never committed, never in the APK.
set -euo pipefail
cd "$(dirname "$0")/.."
URL=http://www.cs.columbia.edu/cg/deepcad/data.tar; SIZE=208074561
OUT=tests/ai/factory/deepcad/data; TAR=build/deepcad/data.tar
[ -f "$OUT/.done" ] && { echo "DeepCAD data already here ($OUT/.done)"; exit 0; }
mkdir -p build/deepcad
if [ "$(stat -c %s "$TAR" 2>/dev/null || echo 0)" != "$SIZE" ]; then
  for i in 1 2 3 4; do curl -fL --retry 3 -C - -o "$TAR.part" "$URL" && break || sleep $((i * 5)); done
  got=$(stat -c %s "$TAR.part"); [ "$got" = "$SIZE" ] || { echo "PROBLEM: $TAR.part is $got bytes, expected $SIZE"; exit 1; }
  mv "$TAR.part" "$TAR"
fi
tmp="$OUT.tmp"; rm -rf "${tmp:?}"; mkdir -p "$tmp"
tar -xf "$TAR" -C "$tmp"
tar -xzf "$tmp/data/cad_json.tar.gz" -C "$tmp" && rm -f "$tmp/data/cad_json.tar.gz" "$tmp/data/cad_vec.tar.gz"
rm -rf "${OUT:?}"; mv "$tmp" "$OUT"
echo "$(git rev-parse --short HEAD) $(date -u +%FT%TZ) $URL $SIZE" > "$OUT/.done"
echo "OK: $(find "$OUT" -name '*.json' | wc -l) json files in $OUT"
