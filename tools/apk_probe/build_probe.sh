#!/usr/bin/env bash
# Zip64 probe (owner 2026-12-06 14:35): builds the tiny probe app (aapt2 + javac + d8, no Gradle), the model-like parts and
# the APK variants for the emulator check (tools/apk_probe/emu_probe.sh). Results in $O/build.txt. Test only.
# Usage: bash tools/apk_probe/build_probe.sh <work dir> <out dir> [parts] [part MiB]
set -euo pipefail
W=$1; O=$2; NP=${3:-18}; MB=${4:-256}; mkdir -p "$W" "$O"; R=$(cd "$(dirname "$0")/../.." && pwd)
BT=$(ls -d "$ANDROID_SDK_ROOT"/build-tools/* | sort -V | tail -1); PL=$(ls -d "$ANDROID_SDK_ROOT"/platforms/android-* | sort -V | tail -1)
log() { echo "$*" | tee -a "$O/build.txt"; }
log "build-tools $BT, platform $PL"; "$BT/apksigner" --version | sed 's/^/apksigner /' | tee -a "$O/build.txt"
KS=$W/debug.p12; rm -f "$KS"
keytool -genkeypair -keystore "$KS" -storetype PKCS12 -storepass android -keypass android -alias androiddebugkey -keyalg RSA \
  -keysize 2048 -validity 3650 -dname "CN=Android Debug,O=Android,C=US" > /dev/null 2>&1
app() {   # <targetSdk> <out.apk>
  local T=$W/app$1; rm -rf "$T"; mkdir -p "$T/c" "$T/d"
  cat > "$T/AndroidManifest.xml" <<M
<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="com.solidsketchapp.z64probe">
  <application android:label="z64probe" android:hasCode="true">
    <activity android:name=".Main" android:exported="true">
      <intent-filter><action android:name="android.intent.action.MAIN"/><category android:name="android.intent.category.LAUNCHER"/></intent-filter>
    </activity>
  </application>
</manifest>
M
  "$BT/aapt2" link -o "$T/base.apk" -I "$PL/android.jar" --manifest "$T/AndroidManifest.xml" --min-sdk-version 24 --target-sdk-version "$1" --version-code 1
  javac -source 8 -target 8 -bootclasspath "$PL/android.jar" -d "$T/c" "$R/tools/apk_probe/Main.java" 2> /dev/null
  "$BT/d8" --min-api 24 --lib "$PL/android.jar" --output "$T/d" $(find "$T/c" -name '*.class')
  (cd "$T/d" && zip -q -0 "$T/base.apk" classes.dex)
  "$BT/zipalign" -f -p 4 "$T/base.apk" "$2"
}
app 35 "$W/app35.apk"; app 29 "$W/app29.apk"
mkdir -p "$W/parts"; python3 - "$W/parts" "$NP" "$MB" <<'PY'
import hashlib, os, sys
d, n, mb = sys.argv[1], int(sys.argv[2]), int(sys.argv[3]); seed = os.urandom(1 << 20)
for i in range(n):
    p = f"{d}/part{i:03d}.bin"
    with open(p, "wb") as f:
        for k in range(mb): f.write(hashlib.sha256(seed + bytes([i % 256, k % 256, k // 256])).digest() * 32768)
PY
LAST=$(ls "$W"/parts/*.bin | sort | tail -1); log "parts: $NP x $MB MiB; last $(basename "$LAST") sha256 $(sha256sum "$LAST" | cut -d' ' -f1)"
sha256sum "$LAST" | cut -d' ' -f1 > "$O/last.sha256"; sha256sum "$W/parts/part000.bin" | cut -d' ' -f1 > "$O/first.sha256"
SIGN() { python3 "$R/tools/train/export/apk_sign64.py" sign --ks "$KS" --ks-pass android --alias androiddebugkey --in "$1" --out "$2"; }
# control: small, not Zip64 (one part): ours vs stock apksigner, byte for byte; apksigner verifies ours
python3 "$R/tools/train/export/apk_zip64.py" "$W/app35.apk" "$W/small.apk" "$W/parts/part000.bin" > /dev/null
SIGN "$W/small.apk" "$O/small-ours.apk" | tee -a "$O/build.txt"
"$BT/apksigner" sign --ks "$KS" --ks-key-alias androiddebugkey --ks-pass pass:android --key-pass pass:android --v1-signing-enabled false \
  --v2-signing-enabled true --v3-signing-enabled true --v4-signing-enabled false --in "$W/small.apk" --out "$W/small-stock.apk" 2>&1 | tee -a "$O/build.txt" || true
cmp "$O/small-ours.apk" "$W/small-stock.apk" > /dev/null 2>&1 && log "BYTE COMPARE small (non-Zip64): ours == apksigner" || log "BYTE COMPARE small (non-Zip64): DIFFERENT ($(cmp "$O/small-ours.apk" "$W/small-stock.apk" 2>&1 | head -1))"
python3 "$R/tools/apk_probe/blocks.py" "$O/small-ours.apk" "$W/small-stock.apk" | tee -a "$O/build.txt" || true
"$BT/apksigner" verify -v "$O/small-ours.apk" 2>&1 | head -8 | sed 's/^/stock apksigner verify ours: /' | tee -a "$O/build.txt"
if [ "${ZIP64:-0}" = 1 ]; then   # run 47650469461 answered this: v2/v3 Zip64 refused by Android; kept for re-checks
# the Zip64 APK (all parts, offsets past 4 GiB)
python3 "$R/tools/train/export/apk_zip64.py" "$W/app35.apk" "$W/big.apk" "$W"/parts/*.bin | tee -a "$O/build.txt"
log "stock apksigner sign on the Zip64 APK:"; "$BT/apksigner" sign --ks "$KS" --ks-key-alias androiddebugkey --ks-pass pass:android --key-pass pass:android \
  --in "$W/big.apk" --out "$W/big-stock.apk" 2>&1 | head -5 | tee -a "$O/build.txt" || true; rm -f "$W/big-stock.apk"
SIGN "$W/big.apk" "$W/big-ours.apk" | tee -a "$O/build.txt"; rm -f "$W/big.apk"
python3 "$R/tools/train/export/apk_sign64.py" verify "$W/big-ours.apk" | tee -a "$O/build.txt"
"$BT/apksigner" verify -v "$W/big-ours.apk" 2>&1 | head -4 | sed 's/^/stock apksigner verify big-ours: /' | tee -a "$O/build.txt" || true
# fallback probe: v1 only (jarsigner), targetSdk 29
python3 "$R/tools/train/export/apk_zip64.py" "$W/app29.apk" "$W/big29.apk" "$W"/parts/*.bin > /dev/null
jarsigner -keystore "$KS" -storepass android -sigalg SHA256withRSA -digestalg SHA-256 -signedjar "$W/big29-v1.apk" "$W/big29.apk" androiddebugkey 2>&1 | tail -2 | tee -a "$O/build.txt" || true
fi
# owner decision (PIPELINE 40b9be1a): split APKs. Base = the probe app signed by stock apksigner; model splits < 4 GiB
"$BT/apksigner" sign --ks "$KS" --ks-key-alias androiddebugkey --ks-pass pass:android --key-pass pass:android --in "$W/app35.apk" --out "$W/base.apk"
python3 "$R/tools/train/export/apk_splits.py" --package com.solidsketchapp.z64probe --version-code 1 --android-jar "$PL/android.jar" \
  --build-tools "$BT" --ks "$KS" --ks-pass android --alias androiddebugkey --out "$W/splits" "$W"/parts/*.bin | grep -v "^OK:" | tee -a "$O/build.txt"
for f in "$W"/splits/*.apk; do "$BT/apksigner" verify "$f" > /dev/null 2>&1 && log "$(basename "$f"): apksigner verify OK" || log "$(basename "$f"): apksigner verify FAILED"; done
rm -f "$W/big29.apk" "$W/big.apk"; rm -rf "$W/parts"; ls -l "$W"/*.apk "$W"/splits/*.apk "$O"/*.apk | tee -a "$O/build.txt"; df -h "$W" | tail -1
