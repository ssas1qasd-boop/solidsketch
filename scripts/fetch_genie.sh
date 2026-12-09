#!/usr/bin/env bash
# NPU LoRA per role (owner 2026-12-07), DEBUG builds only: Qualcomm Genie from the QAIRT 2.52.0.261104 SDK (the version the
# app ships: qnn-runtime 2.52.0). Licence "AI Stack License" (LICENSE.pdf in the SDK): object code only, inside our app,
# never standalone; keep Qualcomm's notices. Writes (git-ignored):
#   third_party/genie/include/*.h          Genie headers (ss_genie_jni.cpp builds only when third_party/genie/.done exists)
#   third_party/genie/{LICENSE.pdf,NOTICE.txt}, examples/ (the SDK's gemma4 / gemma3 / llama3-3b LoRA Genie configs)
#   app/src/debug/jniLibs/arm64-v8a/libGenie.so
# Safe to rerun: .part download, zip test, extract to a temp dir, .done last. Prints libGenie.so's NEEDED libraries.
set -euo pipefail
cd "$(dirname "$0")/.."
V=2.52.0.261104
URL="https://softwarecenter.qualcomm.com/api/download/software/sdks/Qualcomm_AI_Runtime_Community/All/$V/v$V.zip"
G=third_party/genie; J=app/src/debug/jniLibs/arm64-v8a
if [ -f "$G/.done" ] && grep -q "$V" "$G/.done" && [ -f "$J/libGenie.so" ]; then echo "Genie present ($G/.done)"; exit 0; fi
mkdir -p third_party "$J"; Z=third_party/qairt-$V.zip
[ -f "$Z" ] || { curl -sSfL --http1.1 --retry 5 --retry-all-errors --retry-delay 5 -C - -o "$Z.part" "$URL"; unzip -tq "$Z.part" > /dev/null; mv "$Z.part" "$Z"; }
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
unzip -q "$Z" '*/include/Genie/*' '*/lib/aarch64-android/libGenie.so' '*/lib/aarch64-android/libQnnHtpNetRunExtensions.so' '*/examples/Genie/configs/htp_backend_ext_config.json' '*/LICENSE.pdf' '*/NOTICE.txt' \
  '*/examples/Genie/configs/gemma4/*' '*/examples/Genie/configs/gemma3/*' '*/examples/Genie/configs/llama3-3b/llama3-3b-htp-loraV1.json' -d "$T"
R=$(dirname "$(dirname "$(find "$T" -path '*/include/Genie' -type d | head -1)")")
[ -f "$R/lib/aarch64-android/libGenie.so" ] || { echo "PROBLEM: no libGenie.so in the zip"; exit 1; }
rm -rf "$G.tmp"; mkdir -p "$G.tmp/include" "$G.tmp/examples"
cp "$R"/include/Genie/*.h "$G.tmp/include/"; cp "$R/LICENSE.pdf" "$R/NOTICE.txt" "$G.tmp/" 2>/dev/null || true
cp -r "$R"/examples/Genie/configs/* "$G.tmp/examples/" 2>/dev/null || true
cp "$R/lib/aarch64-android/libGenie.so" "$J/libGenie.so"
# libGenie.so loads this one by name when backend.extensions is set (strings: "Unable to load backend extensions lib"); the Maven qnn-runtime AAR has no copy
[ -f "$R/lib/aarch64-android/libQnnHtpNetRunExtensions.so" ] && cp "$R/lib/aarch64-android/libQnnHtpNetRunExtensions.so" "$J/libQnnHtpNetRunExtensions.so" || echo "PROBLEM: no libQnnHtpNetRunExtensions.so in the SDK zip"
[ -f "$R/examples/Genie/configs/htp_backend_ext_config.json" ] && cp "$R/examples/Genie/configs/htp_backend_ext_config.json" "$G.tmp/htp_backend_ext_config.json" || true
rm -rf "$G"; mv "$G.tmp" "$G"
echo "version=$V date=$(date -u +%FT%TZ) sha256=$(sha256sum "$J/libGenie.so" | cut -d' ' -f1)" > "$G/.done"
echo "Genie $V: $(ls "$G/include" | tr '\n' ' ')"; echo "libGenie.so $(stat -c %s "$J/libGenie.so") bytes, NEEDED:"
(readelf -d "$J/libGenie.so" 2>/dev/null || true) | grep NEEDED | sed 's/.*\[/  /; s/\]//'
# owner 2026-12-09: every QNN/Genie lib in jniLibs must say the SAME QAIRT build as the SDK this script took libGenie from. Evidence 2026-12-09
# (SDK zip v2.52.0.261104 vs Maven qnn-runtime 2.52.0 AAR): libQnnHtp / V79Stub / System carry "v2.52.0.261104115025" in both, with different
# bytes (the AAR's V79Skel is the 20 MB signed one, the SDK's unsigned one is 13.6 MB: do NOT swap it in). libGenie.so has no version string.
for f in libQnnHtp.so libQnnSystem.so libQnnHtpV79Stub.so libQnnHtpNetRunExtensions.so; do
  [ -f "$J/$f" ] || continue
  v=$(strings -n 8 "$J/$f" | grep -oE '2\.[0-9]{2}\.[0-9]+\.[0-9]{6,}' | sort -u | tr '\n' ' ' || true)
  case "$v" in "") echo "  $f: no version string";; "${V%.*}"*|*"${V}"*) echo "  $f: $v";; *) echo "PROBLEM: $f says '$v', the Genie SDK is $V"; exit 1;; esac
done
