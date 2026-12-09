#!/usr/bin/env bash
# Owner-approved fixed debug key: DEBUG_KEYSTORE_B64 (GitHub secret) -> ~/.android/debug.keystore, and its path is exported as SS_DEBUG_KEYSTORE (app/build.gradle signs debug with it; AGP itself looks in ~/.config/.android).
# Empty secret = nothing happens (AGP / the workflow makes a random key as before). Never echoes the secret or the key.
set -e
[ -n "${DEBUG_KEYSTORE_B64:-}" ] || { echo "debug key: secret DEBUG_KEYSTORE_B64 empty, a random key will be used"; exit 0; }
KS="${ANDROID_USER_HOME:-$HOME/.android}/debug.keystore"
umask 077; mkdir -p "$(dirname "$KS")"
printf '%s' "$DEBUG_KEYSTORE_B64" | base64 -d > "$KS.tmp" 2>/dev/null || { rm -f "$KS.tmp"; echo "PROBLEM: DEBUG_KEYSTORE_B64 is not valid base64"; exit 1; }
[ -s "$KS.tmp" ] || { rm -f "$KS.tmp"; echo "PROBLEM: DEBUG_KEYSTORE_B64 decoded to nothing"; exit 1; }
mv "$KS.tmp" "$KS"; chmod 600 "$KS"
keytool -list -keystore "$KS" -storepass android -alias androiddebugkey >/dev/null 2>&1 || { rm -f "$KS"; echo "PROBLEM: the keystore does not open with alias androiddebugkey / password android"; exit 1; }
echo "debug key: fixed key installed from the secret; its certificate $(keytool -list -keystore "$KS" -storepass android -alias androiddebugkey 2>/dev/null | grep -m1 -i "SHA-256\|SHA256" | sed "s/^ *//")"; ls -l "$KS" | cut -c1-10
# a copy outside ~/.android: android-emulator-runner clears ~/.android (base-only test run 48239282549: file gone)
if [ -n "${GITHUB_ENV:-}" ]; then K2="${RUNNER_TEMP:-/tmp}/ss-debug.keystore"; cp "$KS" "$K2"; chmod 600 "$K2"; echo "SS_DEBUG_KEYSTORE=$K2" >> "$GITHUB_ENV"; [ -n "${GITHUB_WORKSPACE:-}" ] && { cp "$KS" "$GITHUB_WORKSPACE/.ss-debug.keystore"; chmod 600 "$GITHUB_WORKSPACE/.ss-debug.keystore"; }; fi
