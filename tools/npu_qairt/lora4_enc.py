#!/usr/bin/env python3
"""Option 1 (owner 2026-12-16 07:04 "اختياري رقم ١"): one set of quantization overrides for the creator graph that serves the 4 roles
(--quant_updatable_mode none: every adapter shares the DLC's encodings).
  * base activations: AI Hub ranges of the stage 4 model (job jgnjx68qp) widened to cover the 4 AI Hub merged-role models
    (base + stage 4 + role), same tensor names, so a switched role is not clipped where its merged model went;
  * base weights: the stage 4 AI Hub ranges where the names match (the quantizer derives the rest from the weights);
  * graph I/O: h2l's data-derived encodings (io_overrides.json) last, as in the build that passed on the device (KV in = out);
  * LoRA branch (tensors only the creator graph has: lora weights, alpha input and the branch outputs): float16, so each role's
    weights and activations keep their own values (Qualcomm's LoRA docs: float for the adapter part).
usage: lora4_enc.py <creator base_model.onnx> <io_overrides.json> <float base.onnx> <out.json> <s4 aihub_enc.json> <role aihub_enc.json>..."""
import json, os, sys
import numpy as np, onnx

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import h2l_enc as E

F16 = {"bitwidth": 16, "dtype": "float"}


def sym16(lo, hi):
    """16-bit encoding centred on 0 (offset -32768, AI Hub's form for these tensors): covers [lo, hi]. HTP's 16-bit MatMul wants
    its second input this way (ctx run 49852882367: node_matmul_32 in[1] cat_33 had offset -32767 after widening -> validateOpConfig failed)."""
    m = max(-float(lo), float(hi), 1e-12); s = m / 32767.0
    return {"bitwidth": 16, "dtype": "int", "is_symmetric": "False", "min": -32768 * s, "max": 32767 * s, "offset": -32768, "scale": s}


def main():
    cp, iop, fp, op, s4p, *rps = sys.argv[1:]
    g = onnx.load(cp, load_external_data=False).graph
    tn = {o for n in g.node for o in n.output if o} | {i.name for i in g.input}
    wi = {x.name: x for x in g.initializer}
    fg = onnx.load(fp, load_external_data=False).graph
    base_names = {o for n in fg.node for o in n.output if o} | {i.name for i in fg.input} | {x.name for x in fg.initializer}
    s4 = json.load(open(s4p)); roles = [json.load(open(p))["activation_encodings"] for p in rps]
    act, par, wid, kept, part = {}, {}, [], 0, 0
    for k, v in s4["activation_encodings"].items():
        if k not in tn: continue
        vs = [v] + [r[k] for r in roles if k in r]
        if len(vs) < len(roles) + 1: part += 1
        e = v[0]
        if len(v) == 1 and all(len(x) == 1 for x in vs) and e.get("bitwidth") == 16 and e.get("is_symmetric") != "True":
            lo, hi = min(x[0]["min"] for x in vs), max(x[0]["max"] for x in vs)
            if lo < e["min"] - 1e-12 or hi > e["max"] + 1e-12:
                act[k] = [sym16(lo, hi) if e.get("offset") == -32768 else E.encoding(lo, hi)]; wid.append((act[k][0]["max"] - act[k][0]["min"]) / max(e["max"] - e["min"], 1e-12))
                continue
        act[k] = v; kept += 1
    par = {k: v for k, v in s4["param_encodings"].items() if k in wi}
    io = json.load(open(iop)); n_io = 0
    for k, v in io.get("activation_encodings", {}).items():
        if k in tn: n_io += k in act; act[k] = v
    # HTP 16-bit MatMul: second input centred (offset -32768); a KV name keeps one encoding for its _in and _out (Genie copies out -> in)
    mm1, sym, no_enc = sorted({n.input[1] for n in g.node if n.op_type == "MatMul" and len(n.input) > 1}), [], []
    for t in mm1:
        e = act.get(t)
        if not e: no_enc.append(t); continue
        if len(e) == 1 and e[0].get("bitwidth") == 16 and e[0].get("dtype", "int") == "int" and e[0].get("offset") != -32768:
            kb = E.kv_base(t); grp = [k for k in act if E.kv_base(k) == kb] if kb else [t]
            lo, hi = min(act[k][0]["min"] for k in grp), max(act[k][0]["max"] for k in grp)
            for k in grp: act[k] = [sym16(lo, hi)]
            sym.append(t)
    print(f"MatMul second inputs {len(mm1)}: made centred (offset -32768) {len(sym)} {sym[:8]}; without an encoding {len(no_enc)} {no_enc[:4]}", flush=True)
    # LoRA branch: what the creator added (not in the float base graph); integer index tensors stay as they are
    br_t = sorted(t for t in tn if t not in base_names and t not in wi)
    br_w = sorted(k for k, x in wi.items() if k not in base_names and x.data_type in (onnx.TensorProto.FLOAT, onnx.TensorProto.FLOAT16))
    for t in br_t:
        if t in act: raise SystemExit(f"PROBLEM: branch tensor {t} already has an AI Hub range")
        act[t] = [dict(F16)]
    for w in br_w: par[w] = [dict(F16)]
    bad = [t for t in mm1 if t in act and act[t][0].get("bitwidth") == 16 and act[t][0].get("dtype", "int") == "int" and act[t][0].get("offset") != -32768]
    if bad: raise SystemExit(f"PROBLEM: MatMul second inputs still not centred: {bad[:8]}")
    json.dump({"activation_encodings": act, "param_encodings": par}, open(op, "w"), indent=0)
    nb = len([t for t in tn if t in base_names])
    print(f"creator graph: {len(tn)} tensors ({nb} also in the float base), {len(wi)} initializers", flush=True)
    print(f"AI Hub stage 4 activations used {kept + len(wid)} (base tensors without one: {nb - kept - len(wid) - n_io}); "
          f"{part} missing in some role model; widened for the roles: {len(wid)}"
          + (f", width ratio median {np.median(wid):.3f} max {max(wid):.3f}" if wid else ""), flush=True)
    print(f"stage 4 weight ranges {len([k for k in par if k not in br_w])}; graph I/O from h2l {len(io.get('activation_encodings', {}))} "
          f"({n_io} replaced an AI Hub range)", flush=True)
    print(f"LoRA branch float16: {len(br_t)} tensors (e.g. {br_t[:3]}), {len(br_w)} weights (e.g. {br_w[:2]})", flush=True)
    if not br_w or not any("lora" in w.lower() for w in br_w): raise SystemExit("PROBLEM: no LoRA weight found in the creator graph")


if __name__ == "__main__":
    main()
