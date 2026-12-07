#!/usr/bin/env bash
# NPU LoRA (owner 2026-12-07): the full QAIRT 2.52.0.261104 SDK, the same zip ai-edge-litert-sdk-qualcomm 2.4.1 installs
# (its setup.py QAIRT_URL), so base and adapters are built with the version the app ships. Safe to rerun: downloads to
# .part, extracts to a temp dir, then moves it into place and writes .done. Prints the SDK root.
# Usage: bash tools/train/npu_lora/qairt_fetch.sh [dir]   (default build/qairt)
set -euo pipefail
V=2.52.0.261104
URL="https://softwarecenter.qualcomm.com/api/download/software/sdks/Qualcomm_AI_Runtime_Community/All/$V/v$V.zip"
D=${1:-build/qairt}; mkdir -p "$D"
if [ ! -f "$D/.done" ]; then
  rm -rf "$D/sdk" "$D/tmp"; curl -sSfL --retry 3 -o "$D/q.zip.part" "$URL"
  unzip -tq "$D/q.zip.part" > /dev/null; mv "$D/q.zip.part" "$D/q.zip"
  mkdir -p "$D/tmp"; unzip -q "$D/q.zip" -d "$D/tmp"; rm -f "$D/q.zip"
  R=$(dirname "$(find "$D/tmp" -maxdepth 4 -type d -name bin -path "*$V*" | head -1)")
  [ -d "$R/lib" ] || R=$(dirname "$(find "$D/tmp" -maxdepth 4 -type d -name lib | head -1)")
  mv "$R" "$D/sdk"; rm -rf "$D/tmp"; echo "version=$V date=$(date -u +%FT%TZ)" > "$D/.done"
fi
echo "$D/sdk"
