#!/usr/bin/env bash
# plan qairt-lora4-diag: qairt-lora4-ctx run 49852882367 failed at the context step: "node_matmul_32 ... has incorrect Value -32767,
# expected equal to -32768" (QnnBackend_validateOpConfig, graph ar128_cl8192). Read-only look at the qairt-lora4-ar128 DLC + ov.json:
# which MatMul ops take a 16-bit second input whose offset is not -32768, which tensor that is, and where its range came from.
set -uo pipefail
O=${1:-out}; S=${QAIRT_SDK:?}; B=$S/bin/x86_64-linux-clang; W=/mnt/q/d; mkdir -p "$W" "$O"
export QAIRT_SDK_ROOT="$S" QNN_SDK_ROOT="$S" PYTHONPATH="$S/lib/python:${PYTHONPATH:-}" LD_LIBRARY_PATH="$S/lib/x86_64-linux-clang:${LD_LIBRARY_PATH:-}"
A=$(gh api "repos/$GITHUB_REPOSITORY/actions/artifacts?name=qairt-lora4-ar128&per_page=1" -q '.artifacts[0].workflow_run.id'); echo "ar128 artifact from run $A"
gh run download "$A" -R "$GITHUB_REPOSITORY" -n qairt-lora4-ar128 -D "$W" || { echo "PROBLEM: download"; exit 1; }
DI=$(ls "$B"/qairt-dlc-info "$B"/snpe-dlc-info 2>/dev/null | head -1)
python3.12 "$DI" --help > "$O/dlcinfo_help.txt" 2>&1; grep -iE "encod|-i |--input" "$O/dlcinfo_help.txt" | head -8
python3.12 "$DI" -i "$W/ar128_cl8192_q.dlc" --display_all_encodings > "$W/di.txt" 2>&1 || python3.12 "$DI" -i "$W/ar128_cl8192_q.dlc" > "$W/di.txt" 2>&1
echo "dlc-info: $(wc -l < "$W/di.txt") lines"; head -c 3000 "$W/di.txt" | cut -c1-400
python3.12 - "$W/di.txt" "$W/ov.json" <<'EOF'
import json, re, sys
lines = open(sys.argv[1], errors="replace").read().split("\n"); ov = json.load(open(sys.argv[2]))["activation_encodings"]
rows, cur = [], None   # op table: "| idx | name | type | inputs ... |", continuation rows have an empty idx
for l in lines:
    if not l.startswith("|"): continue
    c = [x.strip() for x in l.strip().strip("|").split("|")]
    if len(c) < 4: continue
    if c[0].isdigit(): cur = {"i": int(c[0]), "name": c[1], "type": c[2], "cells": [c[3:]]}; rows.append(cur)
    elif cur is not None and not c[0] and not c[1]: cur["cells"].append(c[3:])
def ins(r): return [x[0].split(" (")[0] for x in r["cells"] if x and x[0]]
def enc(t): return ov.get(t, [{}])[0]
mm = [r for r in rows if r["type"].lower() == "matmul"]
print(f"ops {len(rows)}; MatMul {len(mm)}")
for r in rows:
    if "matmul_32" in r["name"].lower():
        print("FOUND", r["i"], r["name"]); [print("   ", " | ".join(x)[:400]) for x in r["cells"]]
        for t in ins(r):
            print(f"  ov.json {t}: {enc(t) if t in ov else 'not in ov.json'}")
            for l in [l for l in lines if t in l and not l.startswith("|")][:6]: print("   di:", l[:300])
bad = []
for r in mm:
    i = ins(r)
    if len(i) < 2: continue
    e = enc(i[1])
    if e.get("bitwidth") == 16 and e.get("dtype", "int") == "int" and e.get("offset") not in (None, -32768): bad.append((r, i[1], e))
print(f"MatMul with a 16-bit in[1] whose ov.json offset is not -32768: {len(bad)}")
for r, t, e in bad[:40]:
    print(f"  {r['i']} {r['name']}: in[1] {t} offset {e.get('offset')} min {e.get('min')} max {e.get('max')} sym {e.get('is_symmetric')}; in[0] {ins(r)[0]}")
print("in[1] names of the first 12 MatMul:", [ins(r)[1:2] for r in mm[:12]])
c = {}
for k, v in ov.items():
    o = v[0].get("offset"); c[o] = c.get(o, 0) + (o in (-32767, -32768))
print("ov.json 16-bit offsets -32768:", sum(1 for v in ov.values() if v[0].get("offset") == -32768), " -32767:", sum(1 for v in ov.values() if v[0].get("offset") == -32767),
      " is_symmetric True:", sum(1 for v in ov.values() if str(v[0].get("is_symmetric")) == "True"))
print("ov.json tensors at -32767:", [k for k, v in ov.items() if v[0].get("offset") == -32767][:30])
EOF
grep -n -iE "matmul_32" "$W/di.txt" | head -8 | cut -c1-400
