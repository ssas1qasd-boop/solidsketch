#!/usr/bin/env bash
# plan=qairt-layer-check (owner 2026-12-12 15:35 UTC "ابدأ لسرعة"): per-tensor dump of the phone's quantized AR-128 on the QDC SM8750 vs float ONNX intermediates; prints the first diverging tensor.
# Run 48992545345 lost the QDC tunnel after a 40-min export, so probe the tunnel first and fail fast.
T=${QDC_TARGET:-sa1097963.sa.svc.cluster.local:5037}; mkdir -p /mnt/q
umask 077; printf '%s\n' "$QDC_SSH_KEY" > /tmp/qdc_key; umask 022
ssh -i /tmp/qdc_key -o StrictHostKeyChecking=accept-new -o ExitOnForwardFailure=yes -L "5037:$T" -N sshtunnel@ssh.qdc.qualcomm.com > /mnt/q/probe_ssh.txt 2>&1 & SP=$!
ok=0; for i in $(seq 1 20); do sleep 3; v=$(python3 -c 'import socket;s=socket.create_connection(("127.0.0.1",5037),10);s.sendall(b"000chost:version");r=s.recv(64);print(r[:12])' 2>&1); case "$v" in *OKAY*) ok=1; break;; esac; done
kill $SP 2>/dev/null; wait $SP 2>/dev/null; rm -f /tmp/qdc_key
echo "QDC probe: ok=$ok last=$v"; sed 's/^/    ssh: /' /mnt/q/probe_ssh.txt | head -5
[ "$ok" = 1 ] || { echo "PROBLEM: the QDC device's adb endpoint does not answer (session ended or target changed)"; exit 1; }
QC_FLOAT_ONLY=1 QC_DEVICE=1 QC_LAYERS=1 exec bash "$(dirname "$0")/quant-check.sh" "$@"
