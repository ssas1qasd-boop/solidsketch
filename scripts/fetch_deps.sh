#!/usr/bin/env bash
# Downloads and unpacks header-only native dependencies into third_party/<name>/.
# Safe to rerun: downloads go to *.part, are checked against sha256, then renamed; unpacking goes to a temp dir
# and is moved into place; third_party/<name>/.done is written last. A dir without .done is deleted and redone.
# Usage: scripts/fetch_deps.sh            Log: logs/fetch_deps.log
set -euo pipefail
cd "$(dirname "$0")/.."
TP=third_party; DL=$TP/_downloads
mkdir -p "$DL" logs
exec > >(tee -a logs/fetch_deps.log) 2>&1
echo "== fetch_deps $(date -u +%FT%TZ)"

download() { # url file sha256
  local url=$1 out=$DL/$2 sum=$3
  if [ -f "$out" ] && echo "$sum  $out" | sha256sum -c --status; then echo "have $2"; return; fi
  rm -f "$out"
  echo "downloading $url"
  for i in 1 2 3; do
    curl -fL --retry 3 --connect-timeout 30 -C - -o "$out.part" "$url" && break
    echo "retry $i"; sleep 5
  done
  echo "$sum  $out.part" | sha256sum -c --status || { echo "CHECKSUM MISMATCH for $2"; rm -f "$out.part"; exit 1; }
  mv "$out.part" "$out"
}

unpack() { # name file [tar member patterns...]  (strips the archive's top directory)
  local name=$1 file=$DL/$2; shift 2
  if [ -f "$TP/$name/.done" ]; then echo "done already: $name"; return; fi
  rm -rf "$TP/$name" "$TP/$name.tmp"; mkdir -p "$TP/$name.tmp"
  echo "unpacking $name"
  tar -xf "$file" -C "$TP/$name.tmp" --strip-components=1 --wildcards "$@"   # GNU tar detects xz/gz itself
  mv "$TP/$name.tmp" "$TP/$name"
  printf 'archive=%s\nsha256=%s\ndate=%s\nrepo_commit=%s\n' "$(basename "$file")" "$(sha256sum "$file" | cut -d' ' -f1)" \
    "$(date -u +%FT%TZ)" "$(git rev-parse --short HEAD 2>/dev/null)" > "$TP/$name/.done"
}

CGAL_V=6.2.1
download "https://github.com/CGAL/cgal/releases/download/v$CGAL_V/CGAL-$CGAL_V-library.tar.xz" \
  "CGAL-$CGAL_V-library.tar.xz" 8e7ce1e30e8ffcb3e69d153c3a561bb1f38bbb4becd8e6544cbaa0fb2889af62
unpack cgal "CGAL-$CGAL_V-library.tar.xz" '*'

BOOST_V=1.92.0
download "https://github.com/boostorg/boost/releases/download/boost-$BOOST_V/boost-$BOOST_V-b2-nodocs.tar.xz" \
  "boost-$BOOST_V-b2-nodocs.tar.xz" ea7b982002cc9dfbe59b0b217b206f470dc75f3de0bb2973d844118934d82411
unpack boost "boost-$BOOST_V-b2-nodocs.tar.xz" '*/boost/*' '*/LICENSE_1_0.txt'

# Manifold (milestone 4 benchmark engine): only its own sources, headers and license are unpacked
MANIFOLD_V=3.5.4
download "https://github.com/elalish/manifold/releases/download/v$MANIFOLD_V/manifold-$MANIFOLD_V.tar.gz" \
  "manifold-$MANIFOLD_V.tar.gz" db2a8e7aac6abac12fe54fa7b055d24741362b5706fee6f5c5b8f0bccd2de4ec
M=manifold-$MANIFOLD_V
unpack manifold "$M.tar.gz" "$M/src/*" "$M/include/*" "$M/LICENSE" "$M/AUTHORS"

# GitHub Actions "Build APK" job: OpenCASCADE arm64 + pending patches (step 8.5; scripts/ci_prepare.sh)
if [ "${GITHUB_ACTIONS:-}" = true ]; then bash scripts/ci_prepare.sh; fi

echo "OK: $(du -sh $TP/cgal | cut -f1) cgal, $(du -sh $TP/boost | cut -f1) boost, $(du -sh $TP/manifold | cut -f1) manifold"
