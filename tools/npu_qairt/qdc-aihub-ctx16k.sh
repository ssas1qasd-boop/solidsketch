#!/usr/bin/env bash
set -uo pipefail
# plan=qairt-qdc-aihub-ctx16k (owner 2026-12-17 01:56 UTC "أيوه ابدأ"): run the 16384 AR-1 probe ctx bin (artifact qairt-ctx16k-ar1)
# on the QDC SM8750 phone with qnn-net-run + HTP backend only (no CPU/GPU backend is pushed), 3 inferences, basic profile.
# Run only after the 1000-question QDC test has finished. Own device folder, deleted at the end. Key: secret, never printed.
S=$QAIRT_SDK; O=${1:-qairt-out}; mkdir -p "$O"; O=$(cd "$O" && pwd); H=$(cd "$(dirname "$0")" && pwd); B=/mnt/q/qdc
T=${QDC_TARGET:-$(cat "$H/lora4_q/qdc_target.txt" 2>/dev/null)}; D=${QDC_DIR:-/data/local/tmp/ss_c16}
sec() { echo; echo "=================== QDC $* ==================="; }
[ -n "${QDC_SSH_KEY:-}" ] || { echo "PROBLEM: secret QDC_SSH_KEY is empty in this job"; exit 1; }
sec "1 probe ctx bin"
R=${PROBE_RUN:-$(gh api "repos/$GITHUB_REPOSITORY/actions/artifacts?name=qairt-ctx16k-ar1&per_page=1" -q '.artifacts[0].workflow_run.id')}; echo "probe run $R"
mkdir -p "$B"; gh run download "$R" -R "$GITHUB_REPOSITORY" -n qairt-ctx16k-ar1 -D "$B" 2>&1 | tail -3
CB=$(ls "$B"/probe_*.bin | head -1); CJ=${CB%.bin}.json; ls -l "$B"
python3 - "$CJ" "$B/in" <<'PY'
import json, sys, os
d = json.load(open(sys.argv[1]))["info"]; out = sys.argv[2]; os.makedirs(out, exist_ok=True)
sz = {"UFIXED_POINT_16": 2, "SFIXED_POINT_16": 2, "UINT_16": 2, "INT_16": 2, "FLOAT_16": 2, "UFIXED_POINT_8": 1, "SFIXED_POINT_8": 1,
      "UINT_8": 1, "INT_8": 1, "BOOL_8": 1, "UINT_32": 4, "INT_32": 4, "FLOAT_32": 4, "INT_64": 8, "UINT_64": 8}
line = []
for g in d["graphs"]:
    for t in g["info"]["graphInputs"]:
        t = t["info"]; n = 1
        for x in t["dimensions"]: n *= x
        b = n * sz.get(str(t["dataType"]).replace("QNN_DATATYPE_", ""), 2)
        open(f"{out}/{t['name']}.raw", "wb").write(bytes(b)); line.append(f"{t['name']}:=in/{t['name']}.raw")
        print("input", t["name"], t["dimensions"], t["dataType"], b, "bytes")
open(f"{out}/list.txt", "w").write("\n".join([" ".join(line)] * 3) + "\n")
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
sec "3 push HTP-only runtime + probe"
A shell "rm -rf $D; mkdir -p $D/lib $D/in $D/out; cat /proc/meminfo | head -3"
for f in "$S/bin/aarch64-android/qnn-net-run" "$S"/lib/aarch64-android/libQnnHtp.so "$S"/lib/aarch64-android/libQnnHtpV79*.so \
         "$S"/lib/aarch64-android/libQnnSystem.so "$S"/lib/hexagon-v79/unsigned/libQnnHtpV79*.so; do [ -f "$f" ] && A push "$f" "$D/lib/" | tail -1; done
A push "$CB" "$D/" | tail -1; for f in "$B"/in/*; do A push "$f" "$D/in/" > /dev/null; done; A shell "chmod 755 $D/lib/qnn-net-run; ls -l $D $D/lib"
sec "4 qnn-net-run on HTP v79, ctx $(basename "$CB")"
A shell "cd $D && export LD_LIBRARY_PATH=$D/lib ADSP_LIBRARY_PATH=$D/lib && (while sleep 2; do grep -E 'MemAvailable' /proc/meminfo; done) & W=\$!; \
  time $D/lib/qnn-net-run --backend $D/lib/libQnnHtp.so --retrieve_context $D/$(basename "$CB") --input_list in/list.txt \
  --use_native_input_files --use_native_output_files --profiling_level basic --output_dir out --log_level info 2>&1; echo rc=\$?; kill \$W" > "$O/run16k.txt"
grep -E "rc=|rror|ail|QnnHtp|HTP|graph|Graph|ontext|spill|Spill|real|MemAvailable" "$O/run16k.txt" | sort | uniq -c | sort -rn | head -60
tail -40 "$O/run16k.txt"; A shell "ls -l $D/out $D/out/* | head -20"
A pull "$D/out/qnn-profiling-data_0.log" "$O/" > /dev/null 2>&1 && "$S/bin/x86_64-linux-clang/qnn-profile-viewer" --input_log "$O/qnn-profiling-data_0.log" 2>&1 | head -60
sec "5 clean up device folder"; A shell "rm -rf $D; ls /data/local/tmp"
kill $SP 2>/dev/null; rm -f /tmp/qdc_key
