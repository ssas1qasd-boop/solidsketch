#!/usr/bin/env bash
# plan=qairt-ctx16k-ar1 (owner 2026-12-17 01:56 UTC, "أيوه ابدأ"): NPU fit probe for a 16384 context. AR-1 graph only, no LoRA,
# Gemma 4 E2B 35 layers, SWA 512, a16w8 -> offline HTP v79 (SM8750, S25 Ultra chip) context binary. Quality is not tested here;
# the question is only whether the 16384 graph builds for the HTP and loads/runs fully on the NPU (QDC step comes later).
# PROBE_CTX=12288 runs the same probe at 12288. Does not touch the npu-h2loop branch or its artifacts.
set -uo pipefail
O=${1:-out}; S=${QAIRT_SDK:?}; H=$(cd "$(dirname "$0")" && pwd); CTX=${PROBE_CTX:-16384}; SEQ=${PROBE_SEQ:-1}; mkdir -p "$O"
D=/mnt/q/probe; mkdir -p "$D"
echo "## probe ctx=$CTX $(date -u +%H:%M)"
S2_CTX=$CTX S2_NOLORA=1 S2_SEQS=$SEQ S2_PHASE=dlc S2_AP=qairt-ctx16k bash "$H/npu-stage2.sh" "$D" || { echo "PROBLEM: AR-$SEQ DLC at ctx $CTX failed (log above)"; exit 1; }
G=ar${SEQ}_cl${CTX}; DLC=$D/${G}_q.dlc; ls -la "$DLC" || exit 1
B=$S/bin/x86_64-linux-clang; L=$S/lib/x86_64-linux-clang
export QAIRT_SDK_ROOT="$S" QNN_SDK_ROOT="$S" LD_LIBRARY_PATH="$L:${LD_LIBRARY_PATH:-}"
printf '{"devices":[{"soc_model":69,"dsp_arch":"v79"}]}' > "$D/htp.json"
printf '{"backend_extensions":{"shared_library_path":"%s","config_file_path":"%s"}}' "$L/libQnnHtpNetRunExtensions.so" "$D/htp.json" > "$D/be.json"
N=probe_${G}
echo "## context $(date -u +%H:%M)"
"$B/qnn-context-binary-generator" --backend "$L/libQnnHtp.so" --model "$L/libQnnModelDlc.so" --dlc_path "$DLC" \
  --output_dir "$D/bin" --config_file "$D/be.json" --binary_file "$N" > "$D/context.log" 2>&1; rc=$?
echo "context rc=$rc $(date -u +%H:%M)"; grep -iE "error|fail|spill|vtcm|memory|size" "$D/context.log" | head -40; tail -15 "$D/context.log"
[ $rc = 0 ] || { echo "PROBLEM: HTP v79 context binary for $G failed"; exit 1; }
"$B/qnn-context-binary-utility" --context_binary "$D/bin/$N.bin" --json_file "$D/bin/$N.json" > /dev/null 2>&1 || true
ls -la "$D/bin"
python3 - "$D/bin/$N.json" <<'PY'
import json, sys
d = json.load(open(sys.argv[1]))["info"]
def walk(x, p=""):
    if isinstance(x, dict):
        for k, v in x.items(): walk(v, p + "/" + k)
    elif isinstance(x, list):
        for i, v in enumerate(x[:400]): walk(v, p + f"[{i}]")
    elif any(s in p.lower() for s in ("mem", "size", "spill", "vtcm", "graphname", "socmodel", "dsparch")) and "tensor" not in p.lower():
        print(p, "=", x)
walk(d)
ins = [t["info"] for g in d["graphs"] for t in g["info"]["graphInputs"]]
for t in ins: print("input", t["name"], t.get("dimensions"), t.get("dataType"))
PY
cp "$D/bin/$N.bin" "$D/bin/$N.json" "$O/"; cp "$D/context.log" "$O/"; du -sh "$O"
