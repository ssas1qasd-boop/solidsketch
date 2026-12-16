#!/usr/bin/env python3
"""Inspection for plan qairt-aihub-lora-explore (no files written). usage: lora_explore.py <graph dir> <role adapter dir> <aihub_enc.json>"""
import json, os, re, sys
from collections import Counter
import numpy as np, onnx
from onnx import numpy_helper

G, RD, EJ = sys.argv[1:4]; C = f"{G}/creator"


def names(g):
    t = {i.name for i in g.input} | {o.name for o in g.output} | {x.name for x in g.initializer}
    for n in g.node: t.update(n.output)
    return t


print("creator files:", sorted(os.listdir(C)))
cb = onnx.load(f"{C}/base_model.onnx", load_external_data=False).graph
fb = onnx.load(f"{G}/base/base.onnx", load_external_data=False).graph
print("creator graph inputs:", [(i.name, [d.dim_value for d in i.type.tensor_type.shape.dim]) for i in cb.input])
print("float base inputs:", [i.name for i in fb.input])
print("creator ops:", dict(Counter(n.op_type for n in cb.node)))
print("float base ops:", dict(Counter(n.op_type for n in fb.node)))
cons = {}
for n in cb.node:
    for i in n.input: cons.setdefault(i, []).append(n)
prod = {o: n for n in cb.node for o in n.output}
for pat in (r"^layers\.0\.self_attn\.q_proj_sha\.0$", r"^layers\.0\.mlp\.gate_proj$", r"^layers\.20\.mlp\.down_proj$"):
    hit = [n for n in cb.node if re.search(pat, n.name)]
    print(f"\n-- attach point {pat}: {len(hit)} node(s)")
    for n in hit[:1]:
        print("  ", n.op_type, n.name, list(n.input), "->", list(n.output))
        front = [n]
        for depth in range(5):
            nxt = []
            for f in front:
                for o in f.output:
                    for c in cons.get(o, []):
                        print("   " + "  " * depth + f"{c.op_type} {c.name} in={list(c.input)[:3]} out={list(c.output)}"); nxt.append(c)
            front = nxt[:6]
            if not front: break
    lora = [n for n in cb.node if pat.strip("^$").replace("\\", "") in n.name and n is not (hit[0] if hit else None)]
    print("   nodes whose name contains it:", [(n.op_type, n.name) for n in lora[:12]])
ln = open(f"{C}/lora_tensor_names.txt").read().split() if os.path.exists(f"{C}/lora_tensor_names.txt") else []
print(f"\nlora_tensor_names: {len(ln)}; mlp {sum('mlp' in x for x in ln)}; attn {sum('self_attn' in x for x in ln)}; sample {ln[:6]}")
from safetensors.numpy import load_file
st = [f for f in os.listdir(C) if f.endswith(".safetensors")]
hf = load_file(f"{RD}/adapter_model.safetensors"); ac = json.load(open(f"{RD}/adapter_config.json"))
r, al = ac.get("r", 16), ac.get("lora_alpha", 32); sc = al / (r ** 0.5 if ac.get("use_rslora") else r)
print("HF role adapter: r", r, "alpha", al, "rslora", ac.get("use_rslora"), "scale", sc)
for f in st:
    d = load_file(f"{C}/{f}"); ks = sorted(d)
    print(f"{f}: {len(ks)} tensors; mlp {sum('mlp' in k for k in ks)}; shapes {Counter(str(d[k].shape) for k in ks).most_common(6)}")
    print("   keys sample:", ks[:4], ks[-2:])
    print("   in lora_tensor_names:", sum(k in set(ln) for k in ks), "of", len(ks))
    for want, hk, rows in (("layers.0.self_attn.q_proj_sha.0", "layers.0.self_attn.q_proj.lora_B", True), ("layers.0.mlp.gate_proj", "layers.0.mlp.gate_proj.lora_B", False),
                           ("layers.0.self_attn.q_proj_sha.0", "layers.0.self_attn.q_proj.lora_A", False), ("layers.0.mlp.gate_proj", "layers.0.mlp.gate_proj.lora_A", False)):
        isB = hk.endswith("lora_B")
        ck = [k for k in ks if want in k and (("lora_B" in k or "up" in k.split(want)[-1]) if isB else ("lora_A" in k or "down" in k.split(want)[-1]))]
        hkk = [k for k in hf if hk in k and "vision" not in k and "audio" not in k]
        if not ck or not hkk: print(f"   {want} {'B' if isB else 'A'}: creator {ck[:2]} HF {hkk[:1]} (no pair)"); continue
        a = d[ck[0]].astype(np.float64).reshape(-1); h = hf[hkk[0]].astype(np.float64)
        if rows: h = h[:a.size // h.shape[1]] if h.ndim == 2 else h
        h = h.reshape(-1)
        if a.size != h.size: print(f"   {want} {'B' if isB else 'A'}: sizes creator {a.size} HF {h.size}"); continue
        nz = np.abs(h) > 1e-8; ratio = np.median(a[nz] / h[nz]) if nz.any() else float("nan")
        print(f"   {want} {'B' if isB else 'A'}: creator {ck[0]} vs HF {hkk[0]}: median ratio {ratio:.6g} (max |diff| {np.max(np.abs(a - h * ratio)):.3g})")
ct, ft = names(cb), names(fb)
print(f"\ntensor names: creator {len(ct)}, float base {len(ft)}, common {len(ct & ft)}; only creator {len(ct - ft)} e.g. {sorted(ct - ft)[:8]}; only float {len(ft - ct)} e.g. {sorted(ft - ct)[:8]}")
if os.path.exists(EJ):
    e = json.load(open(EJ)); ae, pe = e["activation_encodings"], e["param_encodings"]
    print(f"AI Hub worker enc: activations {len(ae)} (in creator {sum(k in ct for k in ae)}, in float base {sum(k in ft for k in ae)}); "
          f"params {len(pe)} (in creator {sum(k in ct for k in pe)}, in float base {sum(k in ft for k in pe)})")
    miss = sorted(k for k in ct - set(ae) - set(pe) if k in {o for n in cb.node for o in n.output})
    print(f"creator activations with no AI Hub range: {len(miss)}; by kind {Counter(re.sub(r'[0-9]+', 'N', x)[:60] for x in miss).most_common(12)}")
else:
    print("PROBLEM: no aihub_enc.json at", EJ)
