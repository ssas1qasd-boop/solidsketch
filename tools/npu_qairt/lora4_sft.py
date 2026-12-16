#!/usr/bin/env python3
"""Option 1 (owner 2026-12-16 07:04 "اختياري رقم ١"): the 4 role adapters in the layout qairt-lora-model-creator gives a use case.
The creator ran once, on the worker graph (lora_graphs.py LG_PART=role): its role.safetensors is the template (names, shapes,
dtypes, the integer *_indices). Every role is written from its own HF adapter with the same mapping trunk_lora.load_trained /
lora_graphs.mlp_lora use (q/k/v: lora_A = A, lora_B = the rows of head h; o_proj_conv and mlp: A, B), so no extra export is needed.
Where the creator puts the HF scaling (alpha / r) is not assumed: the worker built here must equal the creator's worker for one of
the placements A*1,B*1 | A*1,B*s | A*s,B*1, otherwise PROBLEM and nothing is written. Run qairt-lora4-ar128 (2026-12-16) showed
the creator keeps the weights unscaled; whether its graph still multiplies by alpha/r is read from base_model.onnx next to the
template (graph_scale): a constant Mul = s on every branch -> weights stay unscaled; no constant Mul -> s goes into B, so that
lora_alpha = 1 (the calibrated value, Genie applyLora sets no strength) gives the HF result.
usage: lora4_sft.py <creator role.safetensors> <out dir> worker=<dir> retry=<dir> judge=<dir> plan=<dir>   (worker first)"""
import json, re, sys
import numpy as np
from safetensors.numpy import load_file, save_file

KEY = re.compile(r"^(.+)_lora([AB])_Conv.*weight$")
SHA = re.compile(r"layers[._](\d+)[._]self_attn[._]([qkv])_proj_sha[._](\d+)$")
OPJ = re.compile(r"layers[._](\d+)[._]self_attn[._]o_proj_conv$")
MLP = re.compile(r"layers[._](\d+)[._]mlp[._](gate|up|down)_proj$")


def hf(d):
    """{(layer, proj): (A [r,in], B [out,r])} of the language model + the HF scaling."""
    sd = load_file(f"{d}/adapter_model.safetensors"); ac = json.load(open(f"{d}/adapter_config.json")); out = {}
    for k, A in sd.items():
        if re.search(r"vision|audio", k): continue
        m = re.search(r"layers\.(\d+)\.(?:self_attn|mlp)\.(\w+?)_proj\.lora_A\.(?:[^.]+\.)?weight$", k)
        if m: out[(int(m.group(1)), m.group(2))] = (A.astype(np.float32), sd[k.replace("lora_A", "lora_B")].astype(np.float32))
    r, al = ac.get("r", 16), ac.get("lora_alpha", 32)
    return out, al / (r ** 0.5 if ac.get("use_rslora") else r)


def graph_scale(onnx_path, aps):
    """Constant factors on each LoRA branch (loraA Conv .. the Add into the base path) of the creator graph: {ap: [values]}."""
    import onnx
    from onnx import numpy_helper
    g = onnx.load(onnx_path, load_external_data=False).graph
    const = {i.name: numpy_helper.to_array(i) for i in g.initializer if not i.data_location}
    for n in g.node:
        if n.op_type == "Constant" and n.attribute: const[n.output[0]] = numpy_helper.to_array(n.attribute[0].t)
    cons = {}
    for n in g.node:
        for i in n.input: cons.setdefault(i, []).append(n)
    out = {}
    for ap in aps:
        st = [n for n in g.node if n.op_type == "Conv" and n.name.startswith(f"{ap}_loraA_Conv")]
        if len(st) != 1: raise SystemExit(f"PROBLEM: {ap}: {len(st)} loraA Conv nodes in {onnx_path}")
        seen, todo, f, adds = set(), [st[0]], [], 0
        while todo:
            n = todo.pop()
            if id(n) in seen: continue
            seen.add(id(n))
            if n.op_type == "Add": adds += 1; continue
            if n.op_type == "Mul":
                f += [float(np.asarray(const[i]).reshape(-1)[0]) for i in n.input if i in const and np.asarray(const[i]).size == 1]
            for o in n.output: todo += cons.get(o, [])
        if adds == 0: raise SystemExit(f"PROBLEM: {ap}: branch reaches no Add")
        out[ap] = f
    return out


def build(tmpl, aps, heads, d):
    """Tensors for adapter d in the template's names, unscaled: {ap: (A, B)} with conv shapes."""
    w, s = hf(d); res = {}; miss = []
    for ap in aps:
        m = SHA.search(ap); o = OPJ.search(ap); p = MLP.search(ap)
        if m:
            i, pj, h = int(m.group(1)), m.group(2), int(m.group(3)); A, B = w.get((i, pj), (None, None))
            if A is not None: hd = B.shape[0] // heads[(i, pj)]; B = B[h * hd:(h + 1) * hd]
        elif o: A, B = w.get((int(o.group(1)), "o"), (None, None))
        elif p: A, B = w.get((int(p.group(1)), p.group(2)), (None, None))
        else: raise SystemExit(f"PROBLEM: attach point name not understood: {ap}")
        if A is None: miss.append(ap); continue
        res[ap] = (A[:, :, None, None], B[:, :, None, None])
    if miss: raise SystemExit(f"PROBLEM: {d}: {len(miss)} attach points without an HF LoRA tensor, e.g. {miss[:4]}")
    for ap, (A, B) in res.items():
        ta, tb = tmpl[aps[ap]["A"]], tmpl[aps[ap]["B"]]
        if A.shape != ta.shape or B.shape != tb.shape:
            raise SystemExit(f"PROBLEM: {d}: {ap} shapes A {A.shape} B {B.shape} vs creator A {ta.shape} B {tb.shape}")
    return res, s


def main():
    tp, od = sys.argv[1], sys.argv[2]; roles = dict(a.split("=", 1) for a in sys.argv[3:])
    tmpl = load_file(tp); aps = {}
    for k in tmpl:
        m = KEY.match(k)
        if m: aps.setdefault(m.group(1), {})[m.group(2)] = k
    bad = [a for a, v in aps.items() if set(v) != {"A", "B"}]
    if bad: raise SystemExit(f"PROBLEM: attach points without both A and B in the template: {bad[:4]}")
    heads = {}
    for ap in aps:
        m = SHA.search(ap)
        if m: heads[(int(m.group(1)), m.group(2))] = heads.get((int(m.group(1)), m.group(2)), 0) + 1
    other = [k for k in tmpl if not KEY.match(k)]
    print(f"template {tp}: {len(tmpl)} tensors, {len(aps)} attach points, other tensors {len(other)} "
          f"(dtypes {sorted({str(tmpl[k].dtype) for k in other})}), weight dtypes {sorted({str(tmpl[v['A']].dtype) for v in aps.values()})}", flush=True)
    first = next(iter(roles)); res, s = build(tmpl, aps, heads, roles[first])
    best = None
    for ca, cb, nm in ((1.0, 1.0, "no scaling in the weights"), (1.0, s, "B * alpha/r"), (s, 1.0, "A * alpha/r")):
        err = 0.0
        for ap, (A, B) in res.items():
            ta, tb = tmpl[aps[ap]["A"]].astype(np.float32), tmpl[aps[ap]["B"]].astype(np.float32)
            for x, t in ((A * ca, ta), (B * cb, tb)):
                err = max(err, float(np.abs(x - t).max() / (np.abs(t).max() + 1e-12)))
        print(f"{first} vs creator, {nm}: max relative error {err:.3g}", flush=True)
        if err < 1e-3 and best is None: best = (ca != 1.0, cb != 1.0, nm)
    if best is None: raise SystemExit("PROBLEM: no scaling placement reproduces the creator's worker tensors; nothing written")
    sa, sb, nm = best; print(f"placement: {nm}", flush=True)
    import os
    gs = graph_scale(os.path.join(os.path.dirname(tp), "base_model.onnx"), aps)
    kinds = {tuple(round(v, 4) for v in f) for f in gs.values()}
    print(f"constant factors on the branches (loraA .. Add): {sorted(kinds)}; HF scale {s:g}", flush=True)
    if kinds == {(round(s, 4),)}: print("graph multiplies by alpha/r itself -> weights as placed", flush=True)
    elif kinds == {()}:
        if sa or sb: raise SystemExit("PROBLEM: creator weights scaled and no constant in the graph: not expected, nothing written")
        sb = True; print("graph has no alpha/r constant -> alpha/r goes into B (lora_alpha stays 1.0)", flush=True)
    else: raise SystemExit("PROBLEM: branch constants not understood, nothing written")
    for r, d in roles.items():
        res, s = build(tmpl, aps, heads, d) if r != first else (res, s); out = {k: tmpl[k] for k in other}
        for ap, (A, B) in res.items():
            out[aps[ap]["A"]] = (A * (s if sa else 1.0)).astype(tmpl[aps[ap]["A"]].dtype)
            out[aps[ap]["B"]] = (B * (s if sb else 1.0)).astype(tmpl[aps[ap]["B"]].dtype)
        assert set(out) == set(tmpl)
        save_file(out, f"{od}/{r}.safetensors")
        print(f"{r}: {d} (scale {s:g}) -> {od}/{r}.safetensors, {len(out)} tensors, "
              f"mean |B| {np.mean([np.abs(out[v['B']]).mean() for v in aps.values()]):.4g}", flush=True)


if __name__ == "__main__":
    main()
