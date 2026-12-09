#!/usr/bin/env bash
# Prints ONLY the signing certificate SHA-256 of an APK, to compare two runs. Usage: print_apk_cert.sh <apk> [apksigner]
APK="$1"; AS="${2:-$(ls "${ANDROID_SDK_ROOT:-$ANDROID_HOME}"/build-tools/*/apksigner 2>/dev/null | sort -V | tail -1)}"
[ -x "$AS" ] || { echo "cert: no apksigner found (${AS:-none})"; exit 0; }
[ -f "$APK" ] || { echo "cert: no APK at $APK"; exit 0; }
OUT=$("$AS" verify --print-certs "$APK" 2>&1)
L=$(printf '%s\n' "$OUT" | grep -m1 -i "certificate SHA-256 digest" | sed 's/.*SHA-256 digest: *//')
if [ -n "$L" ]; then echo "signing certificate SHA-256: $L"; else echo "cert: apksigner printed no SHA-256 line: $(printf '%s' "$OUT" | head -c 300 | tr '\n' ' ')"; fi
