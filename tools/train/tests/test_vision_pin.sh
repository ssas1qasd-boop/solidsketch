#!/usr/bin/env bash
# Review 2026-12-06: Google's vision bundle is fetched from a pinned commit and refused when its sha256 differs.
# Runs export.sh's own download + check lines on a local file (no network). Run: bash tools/train/tests/test_vision_pin.sh
set -u
cd "$(dirname "$0")/../../.."
blk=$(sed -n '/GV=\$B\/google-npu-uncompiled.litertlm/,/is not the pinned one/p' tools/train/export.sh)
ok=0; n=0; check() { n=$((n+1)); if eval "$2"; then ok=$((ok+1)); echo "ok   $1"; else echo "FAIL $1"; fi; }
check "URL names a commit, not main" 'echo "$blk" | grep -q "resolve/\$GV_REV/" && ! echo "$blk" | grep -q "resolve/main"'
check "commit is 40 hex" 'echo "$blk" | grep -qE "GV_REV=[0-9a-f]{40}$"'
check "sha256 is 64 hex" 'echo "$blk" | grep -qE "GV_SHA=[0-9a-f]{64}$"'
T=$(mktemp -d); echo good > "$T/src"; SHA=$(sha256sum "$T/src" | cut -d' ' -f1)
run() { ( B=$T/b; mkdir -p "$B"; SS_VISION_URL="file://$T/src"; SS_VISION_SHA=$1; eval "$blk"; echo PASSED ) 2>&1; }
check "right sha256 passes" 'run "$SHA" | grep -q PASSED'
check "wrong sha256 stops and deletes the file" 'run 0000 | grep -q "not the pinned one" && [ ! -f "$T/b/google-npu-uncompiled.litertlm" ]'
echo "vision pin: $ok/$n"; [ $ok = $n ]
