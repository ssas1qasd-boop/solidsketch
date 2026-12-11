#!/usr/bin/env bash
# QAIRT LoRA build path step 1 (owner 2026-12-07 ~13:00): the QAIRT 2.52.0.261104 SDK, the same zip ai-edge-litert-sdk-
# qualcomm 2.4.1 installs (its setup.py QAIRT_URL; agent 4's tools/train/npu_lora/qairt_fetch.sh does the same), so base
# and adapters are built with the runtime version the app ships. Safe to rerun: .part download, unzip -t, extract to a temp
# dir, version gate (the libQnnHtp build id / sdk.yaml must be QAIRT_VERSION), move into place, .done (version, sha256, date).
# Writes <out>/inventory.md (tools, libGenie, HTP v79, licence files). Prints the SDK root on the last line.
# Usage: bash tools/npu_qairt/sdk.sh [out]   env: QAIRT_HOME (build/qairt-sdk), QAIRT_URL, QAIRT_VERSION
set -euo pipefail
V=${QAIRT_VERSION:-2.52.0.261104}
URL=${QAIRT_URL:-https://softwarecenter.qualcomm.com/api/download/software/sdks/Qualcomm_AI_Runtime_Community/All/$V/v$V.zip}
H=${QAIRT_HOME:-build/qairt-sdk}; O=${1:-build/npu_qairt}; mkdir -p "$O" "$(dirname "$H")"
if [ -f "$H/.done" ]; then echo "SDK already in place: $(cat "$H/.done")" >&2
else
  rm -rf "$H.tmp" "$H"; for i in 1 2 3 4 5; do curl -sSfL --http1.1 --retry 5 --retry-all-errors -C - -o "$H.zip.part" "$URL" && break; echo "SDK download try $i failed, resuming" >&2; sleep 20; done
  unzip -tq "$H.zip.part" > /dev/null || { echo "PROBLEM: the QAIRT zip is damaged" >&2; rm -f "$H.zip.part"; exit 1; }
  SHA=$(sha256sum "$H.zip.part" | cut -d' ' -f1); mkdir -p "$H.tmp"; unzip -q "$H.zip.part" -d "$H.tmp"; rm -f "$H.zip.part"
  R=$(dirname "$(find "$H.tmp" -maxdepth 5 -type d -path '*/bin/x86_64-linux-clang' | head -1)"); R=$(dirname "$R")
  [ -d "$R/lib" ] || { echo "PROBLEM: no bin/x86_64-linux-clang + lib in the zip" >&2; rm -rf "$H.tmp"; exit 1; }
  GOT=$( (grep -hoE "^ *version: *['\"]?[0-9.]+" "$R/sdk.yaml" 2>/dev/null | grep -oE "[0-9][0-9.]+"; grep -aoE "v?2\.[0-9]+\.[0-9]+\.[0-9]{6}" "$R/lib/x86_64-linux-clang/libQnnHtp.so" 2>/dev/null | tr -d v) | head -1 || true)
  # sdk.yaml may give the short version (2.52.0): the first three parts must match; messages to stderr (stdout = the root)
  [ "$(echo "$GOT" | cut -d. -f1-3)" = "$(echo "$V" | cut -d. -f1-3)" ] || { echo "PROBLEM: the zip is QAIRT ${GOT:-unknown}, want $V" >&2; rm -rf "$H.tmp"; exit 1; }
  echo "QAIRT version read: $GOT" >&2
  mv "$R" "$H"; rm -rf "$H.tmp"; echo "version=$V sha256=$SHA date=$(date -u +%FT%TZ)" > "$H/.done"
fi
set +e +o pipefail
{
  echo "# QAIRT $V inventory ($(date -u +%FT%TZ))"; echo; echo "root: $H ($(du -sh "$H" | cut -f1))"
  echo; echo "## Tools (bin/x86_64-linux-clang)"
  for t in qairt-converter qairt-quantizer qairt-lora-importer qnn-context-binary-generator qnn-context-binary-utility genie-t2t-run; do
    p=$(ls "$H/bin/x86_64-linux-clang/$t"* 2>/dev/null | head -1); echo "- $t: ${p:-MISSING}"; done
  echo; echo "## libGenie / HTP v79"; ls "$H"/lib/aarch64-android/libGenie* "$H"/lib/hexagon-v79/unsigned/* 2>/dev/null | sed 's#^#- #' | head -20
  echo; echo "## Licence files"; find "$H" -maxdepth 2 -type f \( -iname "*licen*" -o -iname "*notice*" -o -iname "*eula*" \) | sed 's#^#- #'
} > "$O/inventory.md"
echo "$H"
