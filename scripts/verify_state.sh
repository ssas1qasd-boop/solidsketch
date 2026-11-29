#!/usr/bin/env bash
# Quick health check of the working tree after an interrupted session. Prints OK or PROBLEM lines.
# Usage: scripts/verify_state.sh [--no-gradle]
cd "$(dirname "$0")/.." || exit 1
p=0
problem() { echo "PROBLEM: $*"; p=1; }

echo "== git status"; git status --short | head -30
[ -n "$(git status --porcelain)" ] && echo "note: uncommitted changes (see above)"

parts=$(find . -name '*.part' -not -path './.git/*' 2>/dev/null)
[ -n "$parts" ] && problem "leftover .part downloads: $parts"

if [ -d third_party ]; then
  for d in third_party/*/; do [ -d "$d" ] || continue; case "$d" in *_downloads/) continue;; esac; if [ ! -f "$d.done" ]; then
    # a per-ABI build (third_party/occt-android/<abi>/.done) is done when every ABI folder has its marker
    subs=$(find "$d" -mindepth 1 -maxdepth 1 -type d | wc -l); marked=$(find "$d" -mindepth 2 -maxdepth 2 -name .done | wc -l)
    [ "$subs" -gt 0 ] && [ "$subs" -eq "$marked" ] || problem "dependency $d has no .done marker (delete it and rerun its script)"
  fi; done
fi

# Fix 3: the shared OpenCASCADE prefix (one per version and ABI, for every worktree)
OCC=${SS_OCC_PREFIX:-$HOME/.cache/solidsketch/occt}/V7_9_3-ndk30
for d in "$OCC"/*/; do [ -d "$d" ] || continue; [ -f "$d.done" ] || problem "OCC build $d has no .done marker (delete it, rerun scripts/build_occt.sh)"; done
[ -d "$OCC/.lock" ] && problem "OCC lock $OCC/.lock exists (a build runs, or one stopped: remove it)"

small=$(find app sscore scripts docs CLAUDE.md build.gradle settings.gradle \
  \( -name build -o -name .cxx -o -name .gradle \) -prune -o -type f \
  \( -name '*.kt' -o -name '*.java' -o -name '*.cpp' -o -name '*.h' -o -name '*.hpp' -o -name '*.c' -o -name '*.gradle' \
     -o -name '*.kts' -o -name '*.xml' -o -name '*.sh' -o -name '*.md' -o -name 'CMakeLists.txt' \) -size -20c -print 2>/dev/null)
[ -n "$small" ] && problem "zero-byte or tiny source files: $small"

ref=reference/solidsketch_v27.html; asset=app/src/main/assets/index.html
[ "$(wc -c < "$ref" 2>/dev/null || echo 0)" -gt 10000000 ] || problem "$ref missing or too small"
grep -q 'id="ss-license-gate"' "$ref" 2>/dev/null || problem "$ref has no license gate (ss-license-gate)"
grep -q "DEV · license skipped" "$ref" 2>/dev/null && problem "$ref is the dev copy (DEV · license skipped)"
cmp -s "$ref" "$asset" || problem "$asset differs from $ref"

if [ "${1:-}" != "--no-gradle" ]; then
  echo "== gradle configure (help task)"
  if bash scripts/gradlew.sh -q help > logs/verify_gradle.log 2>&1 || { mkdir -p logs; bash scripts/gradlew.sh -q help > logs/verify_gradle.log 2>&1; }; then
    echo "gradle configures"
  else problem "gradle does not configure, see logs/verify_gradle.log"; fi
fi

[ $p = 0 ] && echo "OK" || echo "PROBLEM(S) found"
exit $p
