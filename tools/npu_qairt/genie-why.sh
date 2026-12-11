#!/usr/bin/env bash
# plan=qairt-genie-why (owner 2026-12-11 13:38/13:42 UTC "I want the fix, not another likely cause"): on the phone all 7
# tries stop at GenieDialog_create -1 right after "qnn-htp: Model Init complete" + "model destruct complete", with no
# error line. This finds the exact failing step offline, with the same QAIRT 2.52 SDK and the same bundle the phone has
# (artifact qairt-npu-nolora-ctx of run 48331115591). Everything is printed to the job log. No secrets printed.
# Usage: QAIRT_SDK=<root> bash tools/npu_qairt/genie-why.sh [out]
set -uo pipefail
S=$QAIRT_SDK; O=${1:-qairt-out}; mkdir -p "$O"; O=$(cd "$O" && pwd); B=/mnt/q/b
export LD_LIBRARY_PATH="$S/lib/x86_64-linux-clang:${LD_LIBRARY_PATH:-}"
sec() { echo; echo "=================== WHY $* ==================="; }

sec "A1 Genie sources in the SDK (count, size)"
find "$S" -type f \( -name '*.cpp' -o -name '*.hpp' -o -name '*.h' -o -name '*.cc' \) -ipath '*genie*' > "$O/genie-src.txt"
wc -l < "$O/genie-src.txt"; xargs -r -a "$O/genie-src.txt" du -cb 2>/dev/null | tail -1
sed 's#^#  #' "$O/genie-src.txt" | head -300
sec "A2 every Genie source file in full (WHYSRC markers)"
TOT=$(xargs -r -a "$O/genie-src.txt" du -cb 2>/dev/null | tail -1 | cut -f1)
if [ "${TOT:-0}" -lt 40000000 ]; then while read -r f; do echo "WHYSRC-BEGIN $f"; cat "$f"; echo; echo "WHYSRC-END $f"; done < "$O/genie-src.txt"
else echo "too big ($TOT bytes): grep only"; fi
sec "A3 greps in the whole SDK"
grep -rln "Model Init complete\|model destruct complete" "$S" 2>/dev/null | head -20
grep -rn "perlayer\|per-layer\|n-per-layer-embd" "$S/examples" "$S/include" 2>/dev/null | cut -c1-300 | head -200
ls -la "$S/include/Genie" 2>/dev/null; ls "$S/lib/x86_64-linux-clang" | grep -i genie; ls "$S/bin/x86_64-linux-clang" | grep -i genie
strings "$S/lib/aarch64-android/libGenie.so" | grep -i -E "perlayer|per-layer|tokenizer|n-vocab|embedding|failed|invalid|unsupported|not support|mismatch" | sort -u | head -300

sec "B1 the phone's bundle (artifact qairt-npu-nolora-ctx of run 48331115591)"
mkdir -p "$B"; gh run download 48331115591 -n qairt-npu-nolora-ctx -D "$B" 2>&1 | tail -3
C=$(find "$B" -name genie_config.json | head -1); G=$(dirname "$C"); echo "bundle dir: $G"; ls -l "$G"
sha256sum "$G"/genie_config.json "$G"/tokenizer.json; echo "--- genie_config.json"; cat "$C"
sec "B2 tokenizer.json"
python3 -m pip install -q tokenizers > /dev/null 2>&1
python3 - "$G/tokenizer.json" <<'PY'
import json, sys
t = json.load(open(sys.argv[1])); print("top-level keys:", list(t))
m = t.get("model", {}); print("model.type:", m.get("type"), "| model keys:", list(m))
v = m.get("vocab"); print("vocab:", type(v).__name__, len(v) if v is not None else None)
if isinstance(v, list): print("vocab[0:3]:", v[:3])
if isinstance(v, dict): print("max id:", max(v.values()))
mg = m.get("merges") or []; print("merges:", len(mg), "| merges[0]:", repr(mg[0])[:80] if mg else None)
at = t.get("added_tokens") or []; print("added_tokens:", len(at), "max id:", max([a["id"] for a in at] or [-1]))
for k in ("normalizer", "pre_tokenizer", "post_processor", "decoder"):
    x = t.get(k); print(k, ":", json.dumps(x)[:400] if x is not None else None)
print("version:", t.get("version"), "| truncation:", t.get("truncation"), "| padding:", t.get("padding"))
print("model flags:", {k: m.get(k) for k in m if k not in ("vocab", "merges")})
try:
    from tokenizers import Tokenizer
    tk = Tokenizer.from_file(sys.argv[1]); print("HF tokenizers load OK, vocab size", tk.get_vocab_size(), "encode:", tk.encode("<start_of_turn>user\nhi").ids)
except Exception as e: print("HF tokenizers load FAILED:", e)
PY

sec "C1 ctx bin graph I/O (qnn-context-binary-utility)"
CB=$(ls "$G"/*.serialized.bin | head -1)
"$S/bin/x86_64-linux-clang/qnn-context-binary-utility" --context_binary "$CB" --json_file "$O/ctx.json" > "$O/ctxu.txt" 2>&1; tail -5 "$O/ctxu.txt"
python3 - "$O/ctx.json" <<'PY'
import json, sys
try: j = json.load(open(sys.argv[1]))
except Exception as e: print("no json:", e); sys.exit()
info = j.get("info", j); gs = info.get("graphs", [])
print("context info keys:", list(info)[:20])
for g in gs:
    gi = g.get("info", g); print("\nGRAPH", gi.get("graphName"))
    for kind in ("graphInputs", "graphOutputs"):
        ts = gi.get(kind, []); print(" ", kind, len(ts))
        for t in ts:
            ti = t.get("info", t); print("   ", ti.get("name"), ti.get("dimensions"), ti.get("dataType"), json.dumps((ti.get("quantizeParams") or {}).get("scaleOffset"))[:80])
PY

sec "D1 genie-t2t-run on x86 with the phone's exact config, verbose log + strace of file opens"
sudo apt-get install -y -q strace > /dev/null 2>&1
T=$(ls "$S"/bin/x86_64-linux-clang/genie-t2t-run* 2>/dev/null | head -1); "$T" --help 2>&1 | head -60
cd "$G"; timeout 2400 strace -f -e trace=openat,open -o "$O/strace.txt" "$T" -c genie_config.json --log verbose -p "<start_of_turn>user
hi<end_of_turn>
<start_of_turn>model
" > "$O/t2t.txt" 2>&1; echo "genie-t2t-run exit $?"; grep -v "QnnDsp <V>\|FWL_MTSB" "$O/t2t.txt" | tail -120
echo "--- files opened (tokenizer / lut / ctx / json), in order"; grep -E "tokenizer|lut|serialized|\.json" "$O/strace.txt" | grep -v ENOENT | cut -c1-220 | head -60
echo "--- last 40 opens"; tail -40 "$O/strace.txt" | cut -c1-220
cd - > /dev/null
sec "END"
