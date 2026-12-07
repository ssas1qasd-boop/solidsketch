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
# SolidSketch patch (2026-12-04, found by Zero-to-CAD): CreateLevelSet read vertPos[-1] when its table filled before any
# vert moved (a thin shell crashed the app). Applied once; the marker line says it is in (also on an existing unpack).
if ! grep -q "SolidSketch patch (2026-12-04)" "$TP/manifold/src/sdf.cpp"; then
  patch -p1 -d "$TP/manifold" < scripts/patches/manifold-3.5.4-levelset-empty.patch || { echo "PROBLEM: Manifold patch"; exit 1; }
fi

# Clipper2 (M10 Fix 2, owner 2026-11-29; Boost Software License 1.0): the commit Manifold 3.5.4 pins for its CrossSection
# (cmake/manifoldDeps.cmake GIT_TAG), so the APK holds one Clipper2 for Manifold and skycore. Only CPP/Clipper2Lib + LICENSE.
# (GitHub's tarball download is refused through this network; a git checkout of the exact commit is checked instead.)
CLIPPER2_COMMIT=46f639177fe418f9689e8ddb74f08a870c71f5b4
if [ ! -f "$TP/clipper2/.done" ]; then
  rm -rf "$TP/clipper2" "$TP/clipper2.tmp" "$DL/clipper2.git"
  git clone -q --filter=blob:none --no-checkout https://github.com/AngusJohnson/Clipper2.git "$DL/clipper2.git"
  git -C "$DL/clipper2.git" checkout -q $CLIPPER2_COMMIT -- CPP/Clipper2Lib/include CPP/Clipper2Lib/src LICENSE
  [ "$(git -C "$DL/clipper2.git" rev-parse $CLIPPER2_COMMIT^{commit})" = $CLIPPER2_COMMIT ] || { echo "CLIPPER2 COMMIT MISMATCH"; exit 1; }
  mkdir -p "$TP/clipper2.tmp"
  cp -r "$DL/clipper2.git/CPP/Clipper2Lib/include" "$DL/clipper2.git/CPP/Clipper2Lib/src" "$DL/clipper2.git/LICENSE" "$TP/clipper2.tmp/"
  rm -rf "$DL/clipper2.git"
  mv "$TP/clipper2.tmp" "$TP/clipper2"
  printf 'commit=%s\ndate=%s\nrepo_commit=%s\n' $CLIPPER2_COMMIT "$(date -u +%FT%TZ)" "$(git rev-parse --short HEAD 2>/dev/null)" > "$TP/clipper2/.done"
else echo "done already: clipper2"; fi

# llama.cpp (MIT; stage 5 LoRA per role, owner 2026-12-07): the workers' small model with run-time role adapters, linked
# into libss_llama.so in DEBUG builds only (app/src/main/cpp/CMakeLists.txt, SSCORE_EDITOR). The tag v1.1.1 commit, the
# library parts only (no models, tools, examples, web UI).
LLAMA_COMMIT=1579b02545274244eb159d204218d8dfab37baf0
if [ ! -f "$TP/llama.cpp/.done" ]; then
  rm -rf "$TP/llama.cpp" "$TP/llama.cpp.tmp" "$DL/llama.git"
  git clone -q --filter=blob:none --no-checkout https://github.com/ggml-org/llama.cpp.git "$DL/llama.git"
  git -C "$DL/llama.git" checkout -q $LLAMA_COMMIT -- CMakeLists.txt cmake ggml include src vendor LICENSE licenses common
  [ "$(git -C "$DL/llama.git" rev-parse $LLAMA_COMMIT^{commit})" = $LLAMA_COMMIT ] || { echo "LLAMA COMMIT MISMATCH"; exit 1; }
  mkdir -p "$TP/llama.cpp.tmp"
  (cd "$DL/llama.git" && cp -r CMakeLists.txt cmake ggml include src vendor LICENSE licenses common "$OLDPWD/$TP/llama.cpp.tmp/")
  rm -rf "$DL/llama.git"
  mv "$TP/llama.cpp.tmp" "$TP/llama.cpp"
  printf 'commit=%s\ndate=%s\nrepo_commit=%s\n' $LLAMA_COMMIT "$(date -u +%FT%TZ)" "$(git rev-parse --short HEAD 2>/dev/null)" > "$TP/llama.cpp/.done"
else echo "done already: llama.cpp"; fi

echo "OK: $(du -sh $TP/clipper2 | cut -f1) clipper2, $(du -sh $TP/cgal | cut -f1) cgal, $(du -sh $TP/boost | cut -f1) boost, $(du -sh $TP/manifold | cut -f1) manifold"
