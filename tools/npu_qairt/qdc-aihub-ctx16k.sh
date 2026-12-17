#!/usr/bin/env bash
set -uo pipefail
# plan=qairt-qdc-aihub-ctx16k (owner 2026-12-17 01:56 UTC "أيوه ابدأ" + 02:12 speed question): run the 8192/16384 AR-1/AR-128 probe ctx bins
# on the QDC SM8750 phone with qnn-net-run + HTP backend only (no CPU/GPU backend is pushed), 10 (AR-1) / 5 (AR-128) inferences each, basic profile + MemAvailable.
# Run only after the 1000-question QDC test has finished. Own device folder, deleted at the end. Key: secret, never printed.
S=$QAIRT_SDK; O=${1:-qairt-out}; mkdir -p "$O"; O=$(cd "$O" && pwd); H=$(cd "$(dirname "$0")" && pwd); B=/mnt/q/qdc
T=${QDC_TARGET:-$(cat "$H/lora4_q/qdc_target.txt" 2>/dev/null)}; D=${QDC_DIR:-/data/local/tmp/ss_c16}
sec() { echo; echo "=================== QDC $* ==================="; }
[ -n "${QDC_SSH_KEY:-}" ] || { echo "PROBLEM: secret QDC_SSH_KEY is empty in this job"; exit 1; }
sec "1 probe ctx bins (8192 vs 16384, AR-1 and AR-128, for the speed table)"
PROBES=${PROBES:-qairt-ctx8k-ar1 qairt-ctx16k-ar1 qairt-ctx8k-ar128 qairt-ctx16k-ar128}; mkdir -p "$B"; GOT=""
for P in $PROBES; do
  R=$(gh api "repos/$GITHUB_REPOSITORY/actions/artifacts?name=$P&per_page=1" -q '.artifacts[0].workflow_run.id'); echo "$P run $R"
  [ -n "$R" ] && [ "$R" != null ] || { echo "PROBLEM: no artifact $P, skipping it"; continue; }
  gh run download "$R" -R "$GITHUB_REPOSITORY" -n "$P" -D "$B/$P" 2>&1 | tail -2
  CB=$(ls "$B/$P"/probe_*.bin 2>/dev/null | head -1); [ -n "$CB" ] || { echo "PROBLEM: $P has no ctx bin"; continue; }
  N=10; case $P in *ar128) N=5;; esac
  python3 - "${CB%.bin}.json" "$B/$P/in" "$N" <<'PY2' || continue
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
open(f"{out}/list.txt", "w").write("\n".join([" ".join(line)] * int(sys.argv[3])) + "\n")
PY2
  GOT="$GOT $P"
done
[ -n "$GOT" ] || { echo "PROBLEM: no probe ctx bin to run"; exit 1; }; echo "will run:$GOT"; ls -lR "$B" | grep -E "\.bin$"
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
sec "3 push HTP-only runtime"
A shell "rm -rf $D; mkdir -p $D/lib; cat /proc/meminfo | head -3"
for f in "$S/bin/aarch64-android/qnn-net-run" "$S"/lib/aarch64-android/libQnnHtp.so "$S"/lib/aarch64-android/libQnnHtpV79*.so \
         "$S"/lib/aarch64-android/libQnnSystem.so "$S"/lib/hexagon-v79/unsigned/libQnnHtpV79*.so; do [ -f "$f" ] && A push "$f" "$D/lib/" | tail -1; done
A shell "chmod 755 $D/lib/qnn-net-run; ls -l $D/lib"
for P in $GOT; do
  CB=$(ls "$B/$P"/probe_*.bin | head -1); E=$D/$P
  sec "4 $P: qnn-net-run on HTP v79, ctx $(basename "$CB")"
  A shell "mkdir -p $E/in $E/out"; A push "$CB" "$E/" | tail -1; for f in "$B/$P"/in/*; do A push "$f" "$E/in/" > /dev/null; done
  A shell "cd $E && export LD_LIBRARY_PATH=$D/lib ADSP_LIBRARY_PATH=$D/lib; echo MEM_BEFORE \$(grep MemAvailable /proc/meminfo); \
    (while sleep 1; do echo MEM_DURING \$(grep MemAvailable /proc/meminfo); done) & W=\$!; \
    time $D/lib/qnn-net-run --backend $D/lib/libQnnHtp.so --retrieve_context $E/$(basename "$CB") --input_list in/list.txt \
    --use_native_input_files --use_native_output_files --profiling_level basic --output_dir out --log_level info 2>&1; echo rc=\$?; kill \$W" > "$O/run_$P.txt"
  grep -E "rc=|rror|ail|QnnHtp|HTP|graph|Graph|ontext|spill|Spill|real" "$O/run_$P.txt" | sort | uniq -c | sort -rn | head -40
  grep MEM_BEFORE "$O/run_$P.txt"; grep MEM_DURING "$O/run_$P.txt" | awk '{print $3}' | sort -n | head -1 | sed 's/^/MEM_MIN_DURING kB /'
  tail -15 "$O/run_$P.txt"
  A pull "$E/out/qnn-profiling-data_0.log" "$O/prof_$P.log" > /dev/null 2>&1 && \
    "$S/bin/x86_64-linux-clang/qnn-profile-viewer" --input_log "$O/prof_$P.log" > "$O/prof_$P.txt" 2>&1; grep -iE "execute|init|finalize|average|accelerator|us$" "$O/prof_$P.txt" | head -30
  A shell "rm -rf $E"
done
sec "5 clean up device folder"; A shell "rm -rf $D; ls /data/local/tmp"
kill $SP 2>/dev/null; rm -f /tmp/qdc_key
