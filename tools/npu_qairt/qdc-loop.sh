#!/usr/bin/env bash
# plan=qdc-loop-<batch>[~n1,n2] (owner 2026-12-14 16:23 "1000 سؤال ... كل 100 تقرير PDF" + 16:24 "انت بتجرب علي الموديل المعدل صح ؟"):
# the questions go through the NEW APK's own Kotlin (branch h2l-apk: dictionary commands, planner, AiAgents with the request
# check, normTask, the 3 corrected tries, AiLlama with 200 tokens), only the model turns run on the QDC phone (genie-t2t-run of
# the bundle that qairt-qdc-aihub pushed to $D). The test is QdcAppLoopTest in the app worktree $APP. Key: secret -> env, never printed.
set -uo pipefail
P=${1:?batch}; BATCH=${P%%~*}; ONLY=""; [ "$P" != "$BATCH" ] && ONLY=${P#*~}
H=$(cd "$(dirname "$0")" && pwd); APP=${APP:-/tmp/app}; O=${O:-$PWD/qdc-loop-out}; mkdir -p "$O"; Q=$RUNNER_TEMP/q; mkdir -p "$Q"
T=${QDC_TARGET:-sa1110647.sa.svc.cluster.local:5037}; D=${QDC_DIR:-/data/local/tmp/ss_aq}
sec() { echo; echo "=================== QDC loop $* ==================="; }
[ -f "$H/qdc_$BATCH.txt" ] || { echo "PROBLEM: no tools/npu_qairt/qdc_$BATCH.txt"; exit 1; }
[ -n "${QDC_SSH_KEY:-}" ] || { echo "PROBLEM: QDC key secret (QDC_HSH_KEY) is empty in this job"; exit 1; }

sec "1 ssh tunnel (as qdc.sh)"
curl -sSLo "$Q/pt.zip" https://dl.google.com/android/repository/platform-tools-latest-linux.zip && unzip -qo "$Q/pt.zip" -d "$Q"
ADB=$Q/platform-tools/adb; adb kill-server 2>/dev/null; "$ADB" kill-server 2>/dev/null
K=/tmp/qdc_key; (umask 077; printf '%s\n' "$QDC_SSH_KEY" > "$K")
ssh -i "$K" -o StrictHostKeyChecking=accept-new -o ExitOnForwardFailure=yes -o ServerAliveInterval=30 \
  -L "5037:$T" -N sshtunnel@ssh.qdc.qualcomm.com > "$O/ssh.txt" 2>&1 & SP=$!
end() { kill $SP 2>/dev/null; rm -f "$K"; }
for i in $(seq 1 30); do (exec 3<>/dev/tcp/127.0.0.1/5037) 2>/dev/null && break; sleep 1; done
kill -0 $SP 2>/dev/null || { echo "PROBLEM: tunnel did not start"; sed 's/[A-Za-z0-9+\/=]\{40,\}/<redacted>/g' "$O/ssh.txt" | tail -5; end; exit 1; }
for try in 1 2 3 4 5 6; do
SV=$(python3 - <<'PY' 2>/dev/null
import socket
s = socket.create_connection(("127.0.0.1", 5037), 20); s.sendall(b"000chost:version")
r = s.recv(64); print(int(r[8:12], 16) if r[:4] == b"OKAY" else -1)
PY
)
[ -n "$SV" ] && break; echo "adb server not answering yet (try $try)"; sleep 45; done
CV=$("$ADB" version | sed -n 's/.*version 1\.0\.\([0-9]*\).*/\1/p' | head -1); echo "adb server $SV, client $CV"
[ "$SV" = "$CV" ] || { echo "PROBLEM: adb version mismatch (or no answer), stopping so the device's adb server is not killed"
  echo "ssh says:"; sed 's/[A-Za-z0-9+\/=]\{40,\}/<redacted>/g' "$O/ssh.txt" | tail -8; end; exit 1; }
A() { timeout ${QDC_T:-900} "$ADB" "$@"; }
A shell 'getprop ro.product.model; getprop ro.soc.model' | tee "$O/device.txt"
[ -n "${QDC_PROBE:-}" ] && { echo "probe ok: the session answers"; end; exit 0; }

sec "2 the bundle on the phone + the app's 200-token config"
A shell "ls $D/b/genie_config.json $D/lib/genie-t2t-run" || { echo "PROBLEM: the bundle is not on the device (run qairt-qdc-aihub first)"; end; exit 1; }
A pull "$D/b/genie_config.json" "$O/genie_config.json" > /dev/null
CTX=$(python3 - "$O/genie_config.json" "$O/genie_config_app.json" <<'PY'
import json, sys
c = json.load(open(sys.argv[1])); c["dialog"]["max-num-tokens"] = 200   # AiLlama's maxTokens on the phone
json.dump(c, open(sys.argv[2], "w"), indent=1); print(c["dialog"]["context"]["size"])
PY
); echo "context size $CTX, max-num-tokens 200"
A push "$O/genie_config_app.json" "$D/b/" | tail -1
A shell "LD_LIBRARY_PATH=$D/lib $D/lib/genie-t2t-run --help 2>&1" > "$O/help.txt"; grep -q prompt_file "$O/help.txt" && PF=1 || PF=0; echo "prompt_file: $PF"

sec "3 the APK's code path, $BATCH ${ONLY:+only $ONLY}"
cp "$H/qdc_$BATCH.txt" "$O/"
( cd "$APP" && QDC_LOOP_BATCH="$O/qdc_$BATCH.txt" QDC_LOOP_ONLY="$ONLY" QDC_LOOP_OUT="$O/loop_$BATCH.jsonl" QDC_ADB="$ADB" QDC_DIR="$D" \
  QDC_CTX="$CTX" QDC_PF="$PF" QDC_T="${QDC_T:-900}" \
  bash ./gradlew testDebugUnitTest -Pabis=x86_64 --tests '*QdcAppLoopTest' -i 2>&1 | tee "$O/gradle.txt" | grep -E "^\s*(LOOP |JSONL )|QDC loop:|FAILED|Exception|error:|BUILD" )
[ -s "$O/loop_$BATCH.jsonl" ] || { echo "gradle said:"; grep -E "What went wrong|^e: |Caused by|FAILURE|> |Could not|not found" -A4 "$O/gradle.txt" | grep -v QDC_SSH | head -80; tail -40 "$O/gradle.txt" | grep -v QDC_SSH; }
echo "results: $(wc -l < "$O/loop_$BATCH.jsonl" 2>/dev/null || echo 0) questions in loop_$BATCH.jsonl"
end; sec "END"
