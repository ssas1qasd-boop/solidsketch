#!/usr/bin/env bash
# AI-0c (owner 2026-11-25): the Qualcomm libraries for Gemma 4 E2B on the S25 Ultra NPU (SM8750, Hexagon V79). Debug only.
#  - Set "maven" (default, the app's jniLibs): the Dispatch library comes from Maven litert-npu-runtime-qualcomm 2.4.0 (a Gradle
#    dependency). It needs a QNN System library with System API >= 1.16.0 (phone log: "Qnn System library version 1.8.0 is
#    mismatched. The minimum supported version is 1.16.0"). The official QAIRT runtime on Maven Central
#    (com.qualcomm.qti:qnn-runtime) gives System API 2.44->1.8.0, 2.45->1.9.0, 2.47->1.11.0, 2.50->1.14.0, 2.52->1.16.0
#    (scripts/qnn_system_api_version.py). So QnnSystem, QnnHtp, QnnHtpV79Skel and QnnHtpV79Stub come from qnn-runtime 2.52.0,
#    all four from the same release. The model itself was compiled with QNN v2.44.0.260225143659.
#  - Set "pr407" (assets/npu/pr407, copied to files/npu/pr407 when picked): the six files of litert-samples PR #407
#    (commit 895b13b): its own old-API Dispatch + QNN 2.44.0. Kept for comparison only.
#  - libGemmaModelConstraintProvider.so (jniLibs) comes from PR #407.
# Writes app/src/debug/assets/npu/manifest.tsv (where, name, size, sha256, source, QNN build, System API) for the AI panel.
# Git-ignored outputs. Safe to run again (.part, sha256, .done marker). Nothing is taken from the phone's /vendor.
set -euo pipefail
cd "$(dirname "$0")/.."
C=895b13bafbb45b78d732a827aa352e84a0df8ae9
BASE="https://raw.githubusercontent.com/google-ai-edge/litert-samples/$C/samples/litert/qualcomm/llm_chatbot_npu/app/src/main/jniLibs/arm64-v8a"
QV=2.52.0
QAAR_SUM=02fb79bc70368e86a27c4d26f54cb030f51575f18ee1cc9bd5f2fdf195b30f6c
QURL="https://repo1.maven.org/maven2/com/qualcomm/qti/qnn-runtime/$QV/qnn-runtime-$QV.aar"
OUT=app/src/debug/jniLibs/arm64-v8a
SET=app/src/debug/assets/npu/pr407
CACHE=third_party/qnn-runtime-$QV
mkdir -p "$OUT" "$SET" "$CACHE"
MARK="$C qnn-runtime-$QV sets3"
[ -f "$OUT/.done" ] && grep -q "$MARK" "$OUT/.done" && [ -f app/src/debug/assets/npu/manifest.tsv ] && { echo "QNN libs present ($OUT/.done)"; exit 0; }

fetch() {  # fetch <url> <dest> <sha256>
  local url=$1 dest=$2 sum=$3
  if [ -f "$dest" ] && [ "$(sha256sum "$dest" | cut -d' ' -f1)" = "$sum" ]; then return 0; fi
  echo "fetching $(basename "$dest")"
  for try in 1 2 3 4 5; do curl -sSfL -o "$dest.part" "$url" && break; sleep $((try * 5)); done
  local got; got=$(sha256sum "$dest.part" | cut -d' ' -f1)
  [ "$got" = "$sum" ] || { echo "PROBLEM: $(basename "$dest") sha256 $got, expected $sum"; rm -f "$dest.part"; exit 1; }
  mv "$dest.part" "$dest"
}

# PR #407: the five QNN-side files + its own Dispatch, all into the pr407 set
while read -r sum f; do fetch "$BASE/$f" "$SET/$f" "$sum"; done <<'LIST'
45ca57e55d52976e5d2dadfc0e874499fc0671c169a28077772c25264f9d81f6 libGemmaModelConstraintProvider.so
090e993822564851eab1405aff171643b21e644e3f696c95c96f2732aaed813a libQnnHtp.so
41f83395ed4b1bcfc43417a1b82f3f137c825747711c9ab4c9d50034ed198f98 libQnnHtpV79Skel.so
005bd3de462851ce3dde55260d7d8560d6d07dbc309f554780b1f6412e6d9df1 libQnnHtpV79Stub.so
7e69258e1278cc9b2bb62dbc6e2a52c227a100d6505a13fd6324a87993d0bba8 libQnnSystem.so
9c039e24d7b80c5a213455cb29f9c2766125dca5f135fa9111c3ef224792e95f libLiteRtDispatch_Qualcomm.so
LIST
cp "$SET/libGemmaModelConstraintProvider.so" "$OUT/"

# QAIRT 2.52.0 (official, Maven Central) for the default set
fetch "$QURL" "$CACHE/qnn-runtime-$QV.aar" "$QAAR_SUM"
tmp=$(mktemp -d)
unzip -oq "$CACHE/qnn-runtime-$QV.aar" 'jni/arm64-v8a/libQnnSystem.so' 'jni/arm64-v8a/libQnnHtp.so' \
  'jni/arm64-v8a/libQnnHtpV79Skel.so' 'jni/arm64-v8a/libQnnHtpV79Stub.so' -d "$tmp"
api=$(python3 -I scripts/qnn_system_api_version.py "$tmp/jni/arm64-v8a/libQnnSystem.so" | grep -oE '[0-9]+\.[0-9]+\.[0-9]+$')
python3 -I - "$api" <<'PY' || { echo "PROBLEM: QnnSystem System API $api < 1.16.0"; exit 1; }
import sys; v=tuple(int(x) for x in sys.argv[1].split('.')); sys.exit(0 if v >= (1,16,0) else 1)
PY
cp "$tmp"/jni/arm64-v8a/*.so "$OUT/"
rm -rf "$tmp"

# manifest for the AI panel: where each file comes from, its QNN build and System API
man=app/src/debug/assets/npu/manifest.tsv
{
  for d in "$OUT" "$SET"; do
    case $d in "$OUT") where=app;; *) where=pr407;; esac
    for f in "$d"/*.so; do
      n=$(basename "$f")
      case "$where/$n" in
        app/libGemmaModelConstraintProvider.so|pr407/*) src="litert-samples PR #407 ($C)";;
        app/*) src="Qualcomm QAIRT $QV (Maven Central com.qualcomm.qti:qnn-runtime:$QV)";;
      esac
      b=$(strings -n 6 "$f" | grep -oE 'v2\.[0-9]{2}\.[0-9]+\.[0-9]{6,}' | head -1 || true)
      s=""; case $n in libQnnSystem.so) s=$(python3 -I scripts/qnn_system_api_version.py "$f" | grep -oE '[0-9]+\.[0-9]+\.[0-9]+$');; esac
      printf '%s\t%s\t%s\t%s\t%s\t%s\t%s\n' "$where" "$n" "$(stat -c %s "$f")" "$(sha256sum "$f" | cut -d' ' -f1)" "$src" "${b:--}" "${s:--}"
    done
  done
} > "$man"
echo "$MARK $(date -u +%FT%TZ)" > "$OUT/.done"
echo "OK: default set = Maven Dispatch 2.4.0 + QAIRT $QV (System API $api); PR #407 set in $SET; manifest $man"
