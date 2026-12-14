#!/usr/bin/env bash
# plan=qairt-qdc (owner 2026-12-12 12:57 UTC "طيب جربه كده" + QDC session 13:20 UTC): run the phone's exact Genie
# bundle on a real Snapdragon 8 Elite (QDC, SM8750 / HTP v79) WITHOUT the app, with genie-t2t-run:
#   A) a plain question (does the model say anything sane at all?)
#   B) the app's exact prompt from the owner's phone log 2026-12-12 13:55 (qdc_app_prompt.txt)
# Garbage here too => the fault is in the model build, not the app.
# The SSH key comes from secret QDC_SSH_KEY (env); it is written to a 600 file and never printed.
# QDC_TARGET (host:port of the device's adb server behind QDC's ssh gateway) comes from the owner's QDC session.
set -uo pipefail
S=$QAIRT_SDK; O=${1:-qairt-out}; mkdir -p "$O"; O=$(cd "$O" && pwd); H=$(cd "$(dirname "$0")" && pwd); B=/mnt/q/qdc
T=${QDC_TARGET:-sa1107349.sa.svc.cluster.local:5037}; D=${QDC_DIR:-/data/local/tmp/ss}; R=${QDC_CTX_RUN:-49095363992}
sec() { echo; echo "=================== QDC $* ==================="; }
[ -n "${QDC_SSH_KEY:-}" ] || { echo "PROBLEM: secret QDC_SSH_KEY is empty in this job"; exit 1; }

sec "1 bundle of ctx run $R (the one the phone has)"
mkdir -p "$B"; gh run download "$R" -R "$GITHUB_REPOSITORY" -n "${QDC_ART:-qairt-npu-nolora-ctx}" -D "$B" 2>&1 | tail -3
C=$(find "$B" -name genie_config.json | head -1); G=$(dirname "$C"); ls -l "$G"; du -sh "$G"
python3 - "$C" "$G/genie_config_qdc.json" <<'PY'
import json, sys
c = json.load(open(sys.argv[1])); c["dialog"]["max-num-tokens"] = 80
json.dump(c, open(sys.argv[2], "w"), indent=1); print("phone config, only max-num-tokens 500 -> 80")
PY

sec "2 ssh tunnel to the QDC device's adb server"
# the job's disk cleanup removes /usr/local/lib/android, so take Google's current platform-tools
curl -sSLo /mnt/q/pt.zip https://dl.google.com/android/repository/platform-tools-latest-linux.zip && unzip -qo /mnt/q/pt.zip -d /mnt/q
ADB=/mnt/q/platform-tools/adb; "$ADB" kill-server 2>/dev/null; "$ADB" version | head -2
K=/tmp/qdc_key; umask 077; printf '%s\n' "$QDC_SSH_KEY" > "$K"
# Safe facts about the key (never the key): its type line and the public fingerprint, to compare with QDC's.
sed -n '1{s/[A-Za-z0-9+\/=]\{20,\}/<redacted>/g;p}' "$K" | cut -c1-60; echo "key lines: $(wc -l < "$K")"
ssh-keygen -l -f "$K" 2>&1 | sed 's/^/key fingerprint: /' | head -2
ssh -i "$K" -o StrictHostKeyChecking=accept-new -o ExitOnForwardFailure=yes -o ServerAliveInterval=30 \
  -L "5037:$T" -N sshtunnel@ssh.qdc.qualcomm.com > "$O/ssh.txt" 2>&1 & SP=$!
for i in $(seq 1 30); do (exec 3<>/dev/tcp/127.0.0.1/5037) 2>/dev/null && break; sleep 1; done
kill -0 $SP 2>/dev/null || { echo "PROBLEM: tunnel did not start"; sed 's/[A-Za-z0-9+\/=]\{40,\}/<redacted>/g' "$O/ssh.txt" | tail -5; rm -f /tmp/qdc_key; exit 1; }
# A client whose version differs from the server's would KILL the device's adb server: compare first, raw protocol.
for try in 1 2 3 4 5 6; do  # a fresh QDC session's adb server can take a few minutes to accept connections
SV=$(python3 - <<'PY' 2>/dev/null
import socket
s = socket.create_connection(("127.0.0.1", 5037), 20); s.sendall(b"000chost:version")
r = s.recv(64); print(int(r[8:12], 16) if r[:4] == b"OKAY" else -1)
PY
)
[ -n "$SV" ] && break; echo "adb server not answering yet (try $try)"; sleep 45; done
[ -n "$SV" ] || { echo "PROBLEM: the device's adb server never answered through the tunnel"; sed 's/[A-Za-z0-9+\/=]\{40,\}/<redacted>/g' "$O/ssh.txt" | tail -5; }
CV=$("$ADB" version | sed -n 's/.*version 1\.0\.\([0-9]*\).*/\1/p' | head -1); echo "adb server $SV, client $CV"
[ "$SV" = "$CV" ] || { echo "PROBLEM: adb version mismatch, stopping so the device's adb server is not killed"; kill $SP; rm -f /tmp/qdc_key; exit 1; }
"$ADB" devices -l; A() { timeout ${QDC_T:-1800} "$ADB" "$@"; }
A shell 'getprop ro.product.model; getprop ro.soc.model; getprop ro.build.version.release; id; df -h /data | tail -1'

sec "3 push SDK aarch64 Genie + HTP v79 libs and the bundle"
A shell "mkdir -p $D/lib $D/b"
for f in "$S/bin/aarch64-android/genie-t2t-run" "$S"/lib/aarch64-android/libGenie*.so "$S"/lib/aarch64-android/libQnnHtp.so \
         "$S"/lib/aarch64-android/libQnnHtpV79*.so "$S"/lib/aarch64-android/libQnnSystem.so "$S"/lib/aarch64-android/libQnnHtpNetRunExtensions.so \
         "$S"/lib/hexagon-v79/unsigned/libQnnHtpV79*.so; do [ -f "$f" ] && A push "$f" "$D/lib/" | tail -1; done
t0=$(date +%s)
for f in "$G"/*; do A push "$f" "$D/b/" | tail -1 || { echo "PROBLEM: push failed for $(basename "$f")"; }; done
echo "bundle push took $(( $(date +%s) - t0 )) s for $(du -sh "$G" | cut -f1)"
A push "$H/qdc_app_prompt.txt" "$D/b/" | tail -1
printf '%s' "<|turn>user
What is the capital of France? Answer in one short sentence.<turn|>
<|turn>model
" > "$O/q_plain.txt"; A push "$O/q_plain.txt" "$D/b/" | tail -1
A shell "chmod 755 $D/lib/genie-t2t-run; ls -l $D/lib $D/b"

run() {  # $1 name, $2 prompt file on device
  sec "4 genie-t2t-run $1"
  if [ "$PF" = 1 ]; then P="--prompt_file $2"; else P='-p "$(cat '"$2"')"'; fi
  A shell "cd $D/b && export LD_LIBRARY_PATH=$D/lib ADSP_LIBRARY_PATH=$D/lib && $D/lib/genie-t2t-run -c genie_config_qdc.json $P 2>&1" > "$O/t2t_$1.txt"
  echo "exit $?"; grep -v "QnnDsp <V>\|FWL_MTSB" "$O/t2t_$1.txt" | grep -i -E "error|fail|\[BEGIN\]|\[END\]|\[KPIS\]|token|Init" | cut -c1-400 | head -40
  echo "--- tail"; grep -v "QnnDsp <V>\|FWL_MTSB" "$O/t2t_$1.txt" | tail -25 | cut -c1-600
}
A shell "LD_LIBRARY_PATH=$D/lib $D/lib/genie-t2t-run --help 2>&1" > "$O/help.txt"; head -40 "$O/help.txt"
grep -q prompt_file "$O/help.txt" && PF=1 || PF=0; echo "prompt_file option: $PF"
run plain q_plain.txt
run app qdc_app_prompt.txt
if [ -n "${QDC_BATCH:-}" ]; then   # owner 2026-12-14 09:16 "جرب الموديل اللي خلص علي كوالكم، شوية أسئلة كمان": name|plain|app|text per line
  sec "5 batch $QDC_BATCH"
  while IFS='|' read -r n k q; do [ -n "$n" ] || continue
    python3 - "$k" "$q" "$H/qdc_app_prompt.txt" "$O/q_$n.txt" <<'PY'
import sys
k, q, app, out = sys.argv[1:5]
if k == "plain": t = "<|turn>user\n" + q + "<turn|>\n<|turn>model\n"
else:
    extra = ""
    if k == "retry":   # question§first reply§app error: the second turn after the app refuses the first reply (2026-12-14)
        q, said, err = q.split("\u00a7"); k = "app"
        extra = said + "<turn|>\n<|turn>user\nTool error: " + err + ". Answer with exactly one corrected line of JSON.<turn|>\n<|turn>model\n"
    if k != "app": app = app.replace(".txt", "_" + k[4:] + ".txt")   # app_fix1 -> qdc_app_prompt_fix1.txt (qairt-qdc-aihub-why)
    t = open(app, encoding="utf-8").read(); old = "cylinder diameter 5o mm , height 10 mm at x 0 , y 0"
    assert t.count(old) == 2; t = t.replace(old, q) + extra
open(out, "w", encoding="utf-8").write(t)
PY
    A push "$O/q_$n.txt" "$D/b/" > /dev/null; t0=$(date +%s.%N)
    A shell "cd $D/b && export LD_LIBRARY_PATH=$D/lib ADSP_LIBRARY_PATH=$D/lib && $D/lib/genie-t2t-run -c genie_config_qdc.json $([ "$PF" = 1 ] && echo "--prompt_file q_$n.txt" || echo "-p \"\$(cat q_$n.txt)\"") 2>&1" < /dev/null > "$O/t2t_$n.txt"
    dt=$(python3 -c "import time;print(f'{time.time()-$t0:.1f}')")
    r=$(grep -v "QnnDsp <V>\|FWL_MTSB" "$O/t2t_$n.txt" | sed -n '/\[BEGIN\]/,/\[END\]/p' | tr '\n' ' ' | sed 's/\[BEGIN\]: *//; s/\[END\].*//' | cut -c1-400)
    echo "BATCH $n ($k, ${dt}s) Q: $q"; echo "BATCH $n A: $r"
  done < "$H/$QDC_BATCH"
fi
# files stay on the device (QDC session ~12 h) so a fixed model can be compared without a second push
kill $SP 2>/dev/null; rm -f /tmp/qdc_key
sec "END"
