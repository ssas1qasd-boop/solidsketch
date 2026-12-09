#!/usr/bin/env bash
# Prints ONLY the signing certificate SHA-256 of an APK, to compare two runs. Usage: print_apk_cert.sh <apk> [apksigner]
APK="$1"; AS="${2:-$(ls -d "${ANDROID_SDK_ROOT:-$ANDROID_HOME}"/build-tools/* | sort -V | tail -1)/apksigner}"
"$AS" verify --print-certs "$APK" 2>&1 | sed -n 's/^Signer #1 certificate SHA-256 digest: \(.*\)$/signing certificate SHA-256: \1/p' | head -1
