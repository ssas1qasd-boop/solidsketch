#!/usr/bin/env bash
# Step 6.6e diagnostic (owner's "new approach"): builds the owner's case (6 x 5 x 5 box, R 1.118 hole near one wall,
# made as the app makes it), lifts the hole 1.5 mm then 0.6 mm, undoes; writes a per-face report and renders each body
# with the app's normals and shading from four angles (into the hole, near and far top edges, bottom edges).
# Usage: bash tools/diag/run_lift_case.sh <out_dir> [hole x 1.5] [R 1.118] [box height 5] [first lift 1.5] [hole y 2.5]
# Needs: the host toolchain and deps of scripts/host_tests.sh (run it once), python3 with numpy and Pillow.
set -euo pipefail
cd "$(dirname "$0")/../.."
OUT=${1:?out dir}; shift
mkdir -p "$OUT" build/host/diag
DEFS=(-DCGAL_DISABLE_GMP=1 -DSS_HOST_TESTS -DMANIFOLD_PAR=-1 -DMANIFOLD_NO_IOSTREAM -DMANIFOLD_NO_FILESYSTEM)
INC=(-Isscore/include -isystem third_party/cgal/include -isystem third_party/boost -isystem third_party/manifold/include)
OBJS=()
for src in sscore/src/*.cpp; do
  o=build/host/diag/$(basename "${src%.cpp}").o
  if [ ! -f "$o" ] || [ -n "$(find sscore -newer "$o" -type f | head -1)" ]; then
    clang++ -std=c++17 -O2 "${DEFS[@]}" "${INC[@]}" -c "$src" -o "$o"
  fi
  OBJS+=("$o")
done
clang++ -std=c++17 -O2 -Isscore/include tools/diag/lift_case.cpp "${OBJS[@]}" build/host/manifold/*.o -o build/host/diag/lift_case
build/host/diag/lift_case "$OUT" "$@" | tee "$OUT/report.txt"
for st in $(ls "$OUT"/*.rd | xargs -n1 basename | sed 's/\.rd$//'); do
  sel=$(grep "== $st:" "$OUT/report.txt" | sed 's/.*selected //')
  python3 -I tools/diag/shade.py "$OUT" "$st" "${st}_hole.png" 1.5 -1.5 13 1.5 2.5 3 75 "$sel" &
  python3 -I tools/diag/shade.py "$OUT" "$st" "${st}_top.png" 9 -7 11 3 2.5 4 55 "$sel" &
  python3 -I tools/diag/shade.py "$OUT" "$st" "${st}_far.png" -6 11 10 3 2.5 4 55 "$sel" &
  python3 -I tools/diag/shade.py "$OUT" "$st" "${st}_bottom.png" 9 -7 -6 3 2.5 1 55 "$sel" &
  wait
done
echo "report: $OUT/report.txt, images: $OUT/*.png"
