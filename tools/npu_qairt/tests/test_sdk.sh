#!/usr/bin/env bash
# sdk.sh (owner 2026-12-07 ~13:00, QAIRT LoRA build path step 1): downloads the QAIRT SDK zip to .part, checks it, unpacks
# into a temp dir and moves it into place, writes .done (version, sha256, date) only after success; refuses a version
# other than the wanted one; a second run with .done does nothing; lists tools / libGenie / licence into inventory.md.
# Fake zip, no network. Run: bash tools/npu_qairt/tests/test_sdk.sh
set -uo pipefail
cd "$(dirname "$0")/../../.."
T=$(mktemp -d); trap 'rm -rf "${T:?}"' EXIT
ok=0; n=0; check() { n=$((n+1)); if eval "$2"; then ok=$((ok+1)); echo "ok   $1"; else echo "FAIL $1"; fi; }
mk() {  # <version> <zip>
  local d="$T/src/qairt/$1"; rm -rf "$T/src"; mkdir -p "$d/bin/x86_64-linux-clang" "$d/lib/x86_64-linux-clang" "$d/lib/aarch64-android" "$d/lib/hexagon-v79/unsigned"
  for t in qairt-converter qairt-quantizer qairt-lora-importer qnn-context-binary-generator qnn-context-binary-utility; do printf '#!/bin/sh\necho %s\n' "$t" > "$d/bin/x86_64-linux-clang/$t"; chmod +x "$d/bin/x86_64-linux-clang/$t"; done
  echo "QAIRT build v$1" > "$d/lib/x86_64-linux-clang/libQnnHtp.so"; : > "$d/lib/aarch64-android/libGenie.so"; : > "$d/lib/hexagon-v79/unsigned/libQnnHtpV79Skel.so"
  echo "QUALCOMM LICENSE TEXT" > "$d/LICENSE.pdf.txt"; printf 'version: %s\n' "$1" > "$d/sdk.yaml"
  (cd "$T/src" && zip -qr "$2" qairt)
}
mk 2.52.0.261104 "$T/q.zip"
export QAIRT_URL="file://$T/q.zip" QAIRT_VERSION=2.52.0.261104 QAIRT_HOME="$T/sdk"
bash tools/npu_qairt/sdk.sh "$T/out" > "$T/o1" 2>&1; r1=$?
check "downloads, unpacks, .done written" '[ $r1 = 0 ] && [ -f "$T/sdk/.done" ] && grep -q "2.52.0.261104" "$T/sdk/.done" && grep -q sha256 "$T/sdk/.done"'
check "no .part left, tools in place" '! ls "$T"/sdk*.part "$T/out"/*.part 2>/dev/null | grep -q . && [ -x "$T/sdk/bin/x86_64-linux-clang/qairt-lora-importer" ]'
check "inventory lists tools, libGenie, HTP v79, licence" 'grep -q qnn-context-binary-generator "$T/out/inventory.md" && grep -q libGenie "$T/out/inventory.md" && grep -q -i v79 "$T/out/inventory.md" && grep -q -i licen "$T/out/inventory.md"'
bash tools/npu_qairt/sdk.sh "$T/out" > "$T/o2" 2>&1; r2=$?
r4=$(bash tools/npu_qairt/sdk.sh "$T/out" 2>/dev/null | tail -1)
check "second run: .done there, nothing downloaded" '[ $r2 = 0 ] && grep -q "already" "$T/o2"'
check "stdout last line = the SDK root (messages on stderr)" '[ "$r4" = "$T/sdk" ]'
mk 2.50.0.260828 "$T/old.zip"; rm -rf "$T/sdk2"
QAIRT_URL="file://$T/old.zip" QAIRT_HOME="$T/sdk2" bash tools/npu_qairt/sdk.sh "$T/out2" > "$T/o3" 2>&1; r3=$?
check "wrong version refused, no .done" '[ $r3 != 0 ] && grep -q PROBLEM "$T/o3" && [ ! -f "$T/sdk2/.done" ]'
echo "qairt sdk: $ok/$n"; [ $ok = $n ]
