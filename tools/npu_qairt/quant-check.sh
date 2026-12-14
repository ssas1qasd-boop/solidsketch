#!/usr/bin/env bash
# plan=qairt-quant-check (owner 2026-12-12 12:12 UTC "شغله"): is the quantized AR-128 graph that went into the phone ctx bin
# (artifact qairt-npu-nolora-ar128, run 48801406616, w8/a16 + io_overrides) still the same model? Same training row 0 through
# the float graph (fresh nolora export -> converter, no quantizer) and through that quantized DLC, both with qnn-net-run on x86;
# quant_check.py compares top-1, cosine and next-token accuracy. Bad quantized + good float -> the build; both good -> Genie on the phone.
set -uo pipefail
O=${1:-out}; S=${QAIRT_SDK:?}; H=$(cd "$(dirname "$0")" && pwd); W=/mnt/q/qc; mkdir -p "$W" "$O"; G=ar128_cl8192
step() { local n=$1; shift; echo "## $n $(date -u +%H:%M)"; "$@" > "$W/$n.log" 2>&1; local rc=$?; echo "rc=$rc $(date -u +%H:%M)"; tail -${TL:-15} "$W/$n.log" | cut -c1-400 | sed 's/^/    /'; cp "$W/$n.log" "$O/" 2>/dev/null; return $rc; }
python3.12 "$H/tests/test_quant_check.py" || exit 1
SWAP_G=${SWAP_G:-32} . "$H/venv.sh"; echo "model: $MD"; df -h / | tail -1
AD=/mnt/q/s2ad; [ -f "$AD/adapter_model.safetensors" ] || kaggle datasets download -d "$KU/solidsketch-lora-z-final" -p "$AD" --unzip 2>&1 | tail -1
AD=$(dirname "$(find "$AD" -name adapter_model.safetensors | head -1)")
CD=/mnt/q/s2cal; [ -n "$(find "$CD" -name train.jsonl 2>/dev/null)" ] || kaggle datasets download -d "$KU/solidsketch-ai-train-z2c" -p "$CD" --unzip 2>&1 | tail -1
CF=$(find "$CD" -name train.jsonl | head -1); echo "row from: $CF (training rows only)"
export QAIRT_SDK_ROOT="$S" QNN_SDK_ROOT="$S" PYTHONPATH="$S/lib/python:${PYTHONPATH:-}" LD_LIBRARY_PATH="$S/lib/x86_64-linux-clang:${LD_LIBRARY_PATH:-}"
B=$S/bin/x86_64-linux-clang; L=$S/lib/x86_64-linux-clang
if [ "${QC_ART:-}" != none ]; then  # QC_ART=none: no earlier DLC needed (aihub-qdq.sh quantizes the cut itself)
A=$(gh api "repos/$GITHUB_REPOSITORY/actions/artifacts?name=${QC_ART:-qairt-npu-nolora-ar128}&per_page=1" -q '.artifacts[0].workflow_run.id'); echo "quantized DLC from run $A"
gh run download "$A" -R "$GITHUB_REPOSITORY" -n "${QC_ART:-qairt-npu-nolora-ar128}" -D "$W/dl" || exit 1; ls -la "$W/dl"
fi
[ "${QC_SKIP_GRAPHS:-0}" = 1 ] && [ -f "$W/g/input_list.txt" ] || TL_NOLORA=1 TL_ADAPTERS="worker=$AD" TL_CALIB="$CF" TL_NCAL=${QC_NCAL:-1} step graphs /mnt/q/vh/bin/python -u "${QC_GRAPHS:-$H/trunk_lora.py}" "$MD" "$W/g" 35 128 8192 || exit 1
head -1 "$W/g/input_list.txt" > "$W/one.txt"; tr ' ' '\n' < "$W/one.txt" | head -5
[ "${QC_FLOAT_ONLY:-0}" = 1 ] || step convert_float python3.12 "$B/qairt-converter" --input_network "$W/g/nolora/nolora.onnx" --output_path "$W/float.dlc" --quantization_overrides "$H/io_overrides.json" || exit 1
df -h / | tail -1
run() { local n=$1 dlc=$2 be=$3; TL=8 step "run_$n" timeout ${QC_T:-5400} "$B/qnn-net-run" --backend "$L/$be" --model "$L/libQnnModelDlc.so" --dlc_path "$dlc" --input_list "$W/one.txt" --output_dir "$W/r_$n"; }
# run 48973028073: the float DLC does not compose on the QNN CPU backend (Reshape validation) -> float reference with onnxruntime
if [ "${QC_FLOAT_ONLY:-0}" != 1 ]; then
QD="$W/dl/${G}_q.dlc"; QR=""
for be in libQnnCpu.so libQnnHtp.so; do run "q_${be%.so}" "$QD" "$be" && QR=$(find "$W/r_q_${be%.so}" -name "*.raw" -size +900k | head -1); [ -n "$QR" ] && { echo "quantized ran on $be: $QR"; ls -la "$(dirname "$QR")" | head; break; }; done
[ -n "$QR" ] || { echo "PROBLEM: the quantized DLC ran on neither x86 backend"; exit 1; }
fi
rm -f "$W/float.dlc"
FR="$W/float_logits.raw"; step float_ort /mnt/q/vh/bin/python -u "$H/quant_check.py" ort "$W/g/nolora/nolora.onnx" "$W/one.txt" "$FR" || exit 1
if [ "${QC_HOST_LAYERS:-0}" = 1 ]; then  # owner 12-13 10:50 path 1: per-tensor dump on Qualcomm's x86 HTP simulator (no QDC minutes) vs float ONNX
  QD="$W/dl/${G}_q.dlc"; HONE=$W/one.txt; HO=$W/g/nolora/nolora.onnx; IO=${QC_IO:-$H/io_overrides.json}
  if [ -n "${QC_CUT:-}" ]; then  # path 1 run 49104168005: the whole graph does not finalize on the simulator with --debug -> first layers alone, same calibration rows and flags as npu-stage2.sh
    /mnt/q/vh/bin/python "$H/tests/test_layer_cut.py" || exit 1
    TL=5 step cut /mnt/q/vh/bin/python -u "$H/layer_check.py" cut "$HO" "$QC_CUT" "$W/g/nolora/cut.onnx" "$W/g/input_list.txt" "$W/cut_list.txt" || exit 1
    HO=$W/g/nolora/cut.onnx; head -1 "$W/cut_list.txt" > "$W/cut_one.txt"; HONE=$W/cut_one.txt
    step cconv python3.12 "$B/qairt-converter" --input_network "$HO" --output_path "$W/cut.dlc" --quantization_overrides "$IO" || exit 1
    step cquant python3.12 "$B/qairt-quantizer" --input_dlc "$W/cut.dlc" --output_dlc "$W/cut_q.dlc" --input_list "$W/cut_list.txt" --act_bitwidth 16 --weights_bitwidth 8 --use_per_channel_quantization || exit 1
    QD=$W/cut_q.dlc; grep -ci "rmsnorm" "$W/cconv.log" || true
  fi
  rm -rf "$W/dbg"; df -h / | tail -1
  # path 1 run 49100540803: default x86 HTP target rejected node_matmul -> simulate the phone's SM8750 / v79 as the ctx build does
  printf '{"devices":[{"soc_model":69,"dsp_arch":"v79"}]}' > "$W/htp.json"
  printf '{"backend_extensions":{"shared_library_path":"%s","config_file_path":"%s"}}' "$L/libQnnHtpNetRunExtensions.so" "$W/htp.json" > "$W/hbe.json"
  ( while sleep 15; do a=$(df --output=avail -k "$W" | tail -1); [ "$a" -lt 6000000 ] && { pkill -f "qnn-net-run.*--debug"; echo "disk guard: stopped the dump at $(du -sh "$W/dbg" | cut -f1), the first layers are kept"; break; }; done ) & DG=$!
  TL=8 step hrun timeout ${QC_T:-12600} "$B/qnn-net-run" --backend "$L/libQnnHtp.so" --model "$L/libQnnModelDlc.so" --dlc_path "$QD" --input_list "$HONE" --output_dir "$W/dbg" --debug --config_file "$W/hbe.json"
  kill $DG 2>/dev/null
  (cd "$W/dbg" 2>/dev/null && find . -name '*.raw' -exec stat -c '%s %n' {} +) > "$W/dev_names.txt"; wc -l < "$W/dev_names.txt"; du -sh "$W/dbg" 2>/dev/null
  [ -s "$W/dev_names.txt" ] || { echo "PROBLEM: no per-tensor dumps from the x86 HTP simulator"; exit 1; }
  TL=25 step lprep /mnt/q/vh/bin/python -u "$H/layer_check.py" prep "$HO" "$W/dev_names.txt" "${HO%.onnx}_dbg.onnx" "$W/sel.json" || exit 1
  TL=90 step lcmp /mnt/q/vh/bin/python -u "$H/layer_check.py" cmp "${HO%.onnx}_dbg.onnx" "$W/one.txt" "$W/sel.json" "$W/dbg"
  grep -c -i "rmsnorm" "$W/hrun.log" || true; exit 0
fi
if [ "${QC_DEVICE:-0}" = 1 ]; then  # owner 14:47 "ابدأ بسرعة": the phone's quantized AR-128 graph on the real SM8750 (QDC), same row
  T=${QDC_TARGET:-sa1107349.sa.svc.cluster.local:5037}; D=${QC_DIR:-/data/local/tmp/ss}
  curl -sSLo /mnt/q/pt.zip https://dl.google.com/android/repository/platform-tools-latest-linux.zip && unzip -qo /mnt/q/pt.zip -d /mnt/q; ADB=/mnt/q/platform-tools/adb; "$ADB" kill-server 2>/dev/null
  umask 077; printf '%s\n' "$QDC_SSH_KEY" > /tmp/qdc_key; umask 022
  ssh -i /tmp/qdc_key -o StrictHostKeyChecking=accept-new -o ExitOnForwardFailure=yes -o ServerAliveInterval=30 -L "5037:$T" -N sshtunnel@ssh.qdc.qualcomm.com > "$W/ssh.txt" 2>&1 & SP=$!
  for i in $(seq 1 30); do (exec 3<>/dev/tcp/127.0.0.1/5037) 2>/dev/null && break; sleep 1; done; rm -f /tmp/qdc_key
  for i in $(seq 1 20); do SV=$(python3 -c 'import socket;s=socket.create_connection(("127.0.0.1",5037),20);s.sendall(b"000chost:version");r=s.recv(64);print(int(r[8:12],16) if r[:4]==b"OKAY" else -1)' 2>/dev/null); [ -n "$SV" ] && [ "$SV" != -1 ] && break; sleep 3; done  # run 48997341265: one-shot check raced the tunnel
  CV=$("$ADB" version | sed -n 's/.*version 1\.0\.\([0-9]*\).*/\1/p' | head -1); echo "adb server $SV client $CV"; [ "$SV" = "$CV" ] || { echo "PROBLEM: adb mismatch/tunnel down"; sed "s/^/    ssh: /" "$W/ssh.txt" | head -5; exit 1; }
  A() { timeout ${QDC_T:-3600} "$ADB" "$@"; }; A devices
  A shell "mkdir -p $D/lib $D/nr/in"
  for f in "$S/bin/aarch64-android/qnn-net-run" "$S/lib/aarch64-android/libQnnModelDlc.so" "$S/lib/aarch64-android/libQnnHtpPrepare.so" "$S/lib/aarch64-android/libQnnHtp.so" \
           "$S"/lib/aarch64-android/libQnnHtpV79*.so "$S/lib/aarch64-android/libQnnSystem.so" "$S"/lib/hexagon-v79/unsigned/libQnnHtpV79*.so; do [ -f "$f" ] && A push "$f" "$D/lib/" | tail -1; done
  A push "$W/dl/${G}_q.dlc" "$D/nr/q.dlc" | tail -1
  L2=""; for kv in $(cat "$W/one.txt"); do n=${kv%%:=*}; f=${kv#*:=}; A push "$f" "$D/nr/in/$(basename "$f")" > /dev/null || echo "push fail $n"; L2="$L2 $n:=$D/nr/in/$(basename "$f")"; done
  echo "${L2# }" > "$W/dev_list.txt"; A push "$W/dev_list.txt" "$D/nr/list.txt" | tail -1
  A shell "chmod 755 $D/lib/qnn-net-run; cd $D/nr && rm -rf out && export LD_LIBRARY_PATH=$D/lib ADSP_LIBRARY_PATH=$D/lib && $D/lib/qnn-net-run --backend $D/lib/libQnnHtp.so --model $D/lib/libQnnModelDlc.so --dlc_path q.dlc --input_list list.txt --output_dir out 2>&1 | tail -25; echo rc=\$?; find out -name '*.raw' | head" | tee "$W/dev_run.txt" | cut -c1-300
  grep -q "Finalize failure" "$W/dev_run.txt" && { echo "PROBLEM: graph did not finalize on the device, no logits"; exit 1; }
  OF=$(grep -o 'out/[^ ]*logits[^ ]*\.raw' "$W/dev_run.txt" | head -1); [ -n "$OF" ] || OF=$(grep -o 'out/[^ ]*\.raw' "$W/dev_run.txt" | head -1)
  [ -n "$OF" ] && A pull "$D/nr/$OF" "$W/dev_logits.raw" | tail -1 && QR=$W/dev_logits.raw; ls -l "$W/dev_logits.raw" 2>/dev/null
  if [ "${QC_LAYERS:-0}" = 1 ]; then  # owner 15:35 "ابدأ لسرعة": per-tensor dump on the device vs float intermediates
    A shell "cd $D/nr && rm -rf dbg && export LD_LIBRARY_PATH=$D/lib ADSP_LIBRARY_PATH=$D/lib && $D/lib/qnn-net-run --backend $D/lib/libQnnHtp.so --model $D/lib/libQnnModelDlc.so --dlc_path q.dlc --input_list list.txt --output_dir dbg --debug > dbg.log 2>&1; echo rc=\$?; tail -3 dbg.log; cd dbg && find . -name '*.raw' | wc -l; du -sh ." | cut -c1-300
    A shell "cd $D/nr/dbg && find . -name '*.raw' -exec stat -c '%s %n' {} +" > "$W/dev_names.txt"; wc -l < "$W/dev_names.txt"
    TL=25 step lprep /mnt/q/vh/bin/python -u "$H/layer_check.py" prep "$W/g/nolora/nolora.onnx" "$W/dev_names.txt" "$W/g/nolora/nolora_dbg.onnx" "$W/sel.json" || exit 1
    A push "$W/sel.json.paths" "$D/nr/sel.txt" | tail -1; mkdir -p "$W/dbg"
    A exec-out "cd $D/nr/dbg && tar cf - -T $D/nr/sel.txt" | tar xf - -C "$W/dbg" || while read -r p; do mkdir -p "$W/dbg/$(dirname "$p")"; A pull "$D/nr/dbg/$p" "$W/dbg/$p" > /dev/null; done < "$W/sel.json.paths"
    du -sh "$W/dbg"; A shell "rm -rf $D/nr/dbg"
    TL=90 step lcmp /mnt/q/vh/bin/python -u "$H/layer_check.py" cmp "$W/g/nolora/nolora_dbg.onnx" "$W/one.txt" "$W/sel.json" "$W/dbg"
  fi
  kill $SP 2>/dev/null; [ -n "${QR:-}" ] || { echo "PROBLEM: no logits from the device"; exit 1; }
fi
[ -n "${QR:-}" ] || QR=$FR   # float-only (owner 13:44 step 1): float judged alone against the row
/mnt/q/vh/bin/python "$H/quant_check.py" "$MD" "$CF" "$FR" "$QR" 2>&1 | tee "$O/quant_check.txt"
