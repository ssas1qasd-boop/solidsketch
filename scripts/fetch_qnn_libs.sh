#!/usr/bin/env bash
# AI-0 (owner 2026-11-24): the Qualcomm QNN runtime for Gemma 4 E2B on the S25 Ultra NPU (SM8750, Hexagon V79), QAIRT 2.44.0,
# from google-ai-edge/litert-samples PR #407 (commit 895b13b, samples/litert/qualcomm/llm_chatbot_npu, the sample that ran
# gemma-4-E2B-it_qualcomm_sm8750.litertlm on an S25 Ultra). The Dispatch library comes from Maven
# (com.google.ai.edge.litert:litert-npu-runtime-qualcomm, the same build as litertlm-android), not from here.
# Nothing is taken from the phone's /vendor (issue LiteRT-LM #2226: /vendor's libQnnSystem 1.7.0 is too old).
# Debug builds only: app/src/debug/jniLibs/arm64-v8a (git-ignored). Safe to run again (.part, sha256, .done marker).
# AI-0b (owner 2026-11-25): the six files of PR #407 (its own Dispatch library too) also go to app/src/debug/assets/npu/pr407
# (git-ignored); the app copies them to its files folder when the owner picks the "PR #407" library set in the AI panel.
set -euo pipefail
cd "$(dirname "$0")/.."
C=895b13bafbb45b78d732a827aa352e84a0df8ae9
BASE="https://raw.githubusercontent.com/google-ai-edge/litert-samples/$C/samples/litert/qualcomm/llm_chatbot_npu/app/src/main/jniLibs/arm64-v8a"
OUT=app/src/debug/jniLibs/arm64-v8a
mkdir -p "$OUT"
SET=app/src/debug/assets/npu/pr407
mkdir -p "$SET"
[ -f "$OUT/.done" ] && grep -q "$C sets2" "$OUT/.done" && { echo "QNN libs present ($OUT/.done)"; exit 0; }
while read -r sum f; do
  if [ -f "$OUT/$f" ] && [ "$(sha256sum "$OUT/$f" | cut -d' ' -f1)" = "$sum" ]; then continue; fi
  echo "fetching $f"
  for try in 1 2 3 4; do curl -sSfL -o "$OUT/$f.part" "$BASE/$f" && break; sleep $((try * 2)); done
  got=$(sha256sum "$OUT/$f.part" | cut -d' ' -f1)
  [ "$got" = "$sum" ] || { echo "PROBLEM: $f sha256 $got, expected $sum"; rm -f "$OUT/$f.part"; exit 1; }
  mv "$OUT/$f.part" "$OUT/$f"
done <<'LIST'
45ca57e55d52976e5d2dadfc0e874499fc0671c169a28077772c25264f9d81f6 libGemmaModelConstraintProvider.so
090e993822564851eab1405aff171643b21e644e3f696c95c96f2732aaed813a libQnnHtp.so
41f83395ed4b1bcfc43417a1b82f3f137c825747711c9ab4c9d50034ed198f98 libQnnHtpV79Skel.so
005bd3de462851ce3dde55260d7d8560d6d07dbc309f554780b1f6412e6d9df1 libQnnHtpV79Stub.so
7e69258e1278cc9b2bb62dbc6e2a52c227a100d6505a13fd6324a87993d0bba8 libQnnSystem.so
LIST
# PR #407's own Dispatch library (a different build from Maven's 2.4.0): only in the PR #407 set
f=libLiteRtDispatch_Qualcomm.so; sum=9c039e24d7b80c5a213455cb29f9c2766125dca5f135fa9111c3ef224792e95f
if ! { [ -f "$SET/$f" ] && [ "$(sha256sum "$SET/$f" | cut -d' ' -f1)" = "$sum" ]; }; then
  echo "fetching $f (PR #407)"
  for try in 1 2 3 4; do curl -sSfL -o "$SET/$f.part" "$BASE/$f" && break; sleep $((try * 2)); done
  got=$(sha256sum "$SET/$f.part" | cut -d' ' -f1)
  [ "$got" = "$sum" ] || { echo "PROBLEM: $f sha256 $got, expected $sum"; rm -f "$SET/$f.part"; exit 1; }
  mv "$SET/$f.part" "$SET/$f"
fi
for f in libGemmaModelConstraintProvider.so libQnnHtp.so libQnnHtpV79Skel.so libQnnHtpV79Stub.so libQnnSystem.so; do cp "$OUT/$f" "$SET/$f"; done
echo "$C sets2 $(date -u +%FT%TZ)" > "$OUT/.done"
echo "OK: QNN 2.44.0 libs in $OUT and the PR #407 set in $SET"
