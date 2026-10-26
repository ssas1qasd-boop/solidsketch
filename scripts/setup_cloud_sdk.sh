#!/usr/bin/env bash
# Linux cloud sessions only (the owner's Windows PC already has the SDK): installs the Android SDK pieces this
# project needs into ~/android-sdk and writes local.properties (git-ignored). Same versions as on the PC:
# platform 35, build-tools 34.0.0, NDK 30.0.16248370, CMake 4.1.2.
# Safe to rerun: .part download + rename, .done marker written last.
# Usage: bash scripts/setup_cloud_sdk.sh      Log: logs/setup_cloud_sdk.log (when run with redirect)
set -euo pipefail
cd "$(dirname "$0")/.."
SDK=${ANDROID_SDK_ROOT:-$HOME/android-sdk}
TOOLS=commandlinetools-linux-14742923_latest.zip
mkdir -p "$SDK" logs
if [ ! -f "$SDK/.done" ]; then
  if [ ! -x "$SDK/cmdline-tools/latest/bin/sdkmanager" ]; then
    curl -fL --retry 3 -o "$SDK/$TOOLS.part" "https://dl.google.com/android/repository/$TOOLS"
    mv "$SDK/$TOOLS.part" "$SDK/$TOOLS"
    rm -rf "$SDK/cmdline-tools" "$SDK/ct.tmp"; mkdir -p "$SDK/ct.tmp"
    unzip -q "$SDK/$TOOLS" -d "$SDK/ct.tmp"
    mkdir -p "$SDK/cmdline-tools"; mv "$SDK/ct.tmp/cmdline-tools" "$SDK/cmdline-tools/latest"; rmdir "$SDK/ct.tmp"
    rm -f "$SDK/$TOOLS"
  fi
  yes | "$SDK/cmdline-tools/latest/bin/sdkmanager" --sdk_root="$SDK" --licenses > /dev/null || true
  "$SDK/cmdline-tools/latest/bin/sdkmanager" --sdk_root="$SDK" \
    "platform-tools" "platforms;android-35" "build-tools;34.0.0" "ndk;30.0.16248370" "cmake;4.1.2"
  date -u +%FT%TZ > "$SDK/.done"
fi
echo "sdk.dir=$SDK" > local.properties
echo "OK: $SDK"
