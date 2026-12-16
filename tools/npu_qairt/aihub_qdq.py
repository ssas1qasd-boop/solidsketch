#!/usr/bin/env python3
"""Path 2, AI Hub model (owner 2026-12-14 03:10 "نزل موديل ال Ai hub و اعمل المقارنة و ابني ال genie"): use the QDQ ONNX that
Qualcomm AI Hub's quantize job (AIMET, w8/a16) made from our float no-LoRA AR-128 graph.
The QDQ graph is not converted itself: its Quantize/Dequantize ranges are written as a QAIRT/AIMET encodings JSON keyed by the
float graph's tensor names, and the SAME float graphs (AR-128 and AR-1) are converted with that JSON as --quantization_overrides.
So both graphs share AI Hub's ranges (Genie Check 4 needs the same I/O encodings in both), and the graph I/O keeps the h2l
data-derived shared encodings on top (as the working h2l build).
usage: aihub_qdq.py fetch <job_id> <dir>                  -> downloads the job's target model, prints the .onnx path
       aihub_qdq.py enc <qdq.onnx> <out.json>             -> AI Hub encodings as an overrides JSON
       aihub_qdq.py merge <aihub.json> <io.json> <float.onnx> <out.json> -> keep names in the float graph, io.json wins"""
import json, os, sys, zipfile
import numpy as np

QR = {2: (0, 255), 3: (-128, 127), 4: (0, 65535), 5: (-32768, 32767), 6: (-2**31, 2**31 - 1), 12: (0, 2**32 - 1)}  # onnx dtype -> range
BITS = {2: 8, 3: 8, 4: 16, 5: 16, 6: 32, 12: 32}


def fetch(job_id, d):
    import qai_hub as hub
    os.makedirs(d, exist_ok=True)
    j = hub.get_job(job_id); s = j.get_status(); print(f"job {j.job_id} status={s.code}", flush=True)
    if not s.finished:   # the h2l step only submits; wait here for AI Hub's quantize job (about an hour)
        s = j.wait(); print(f"job {j.job_id} status={s.code} after waiting", flush=True)
    if not s.success: sys.exit(f"PROBLEM: job {job_id} is {s.code}, no model to fetch")
    p = j.get_target_model().download(os.path.join(d, "aihub_model"))
    print("downloaded:", p, flush=True)
    if os.path.isfile(p) and zipfile.is_zipfile(p):
        zipfile.ZipFile(p).extractall(d); os.remove(p)
    on = [os.path.join(r, f) for r, _, fs in os.walk(d) for f in fs if f.endswith(".onnx")]
    for r, _, fs in os.walk(d):
        for f in fs: print(f"  {os.path.relpath(os.path.join(r, f), d)} {os.path.getsize(os.path.join(r, f))/1e6:.1f} MB")
    if len(on) != 1: sys.exit(f"PROBLEM: expected one .onnx in the AI Hub model, found {on}")
    open(os.path.join(d, "onnx_path.txt"), "w").write(on[0] + "\n"); print("ONNX", on[0])


def _enc(scale, zp, dt):
    qmin, qmax = QR[dt]; s = float(scale); z = int(zp)
    return {"bitwidth": BITS[dt], "dtype": "int", "is_symmetric": "True" if (z == 0 and qmin < 0) else "False",
            "min": s * (qmin - z), "max": s * (qmax - z), "offset": int(qmin - z), "scale": s}


def enc(qdq, out):
    import onnx
    from onnx import numpy_helper as nh
    m = onnx.load(qdq, load_external_data=False); g = m.graph
    base = os.path.dirname(os.path.abspath(qdq))
    init = {x.name: x for x in g.initializer}
    def arr(n):   # small tensors (scales / zero points); external data loaded on demand
        t = init.get(n)
        if t is None:
            for nd in g.node:
                if nd.op_type == "Constant" and nd.output[0] == n: return nh.to_array(nd.attribute[0].t)
            return None
        return nh.to_array(t, base_dir=base)
    def dt(n, zp_name):
        t = init.get(zp_name)
        if t is not None: return t.data_type
        for nd in g.node:
            if nd.op_type == "Constant" and nd.output[0] == zp_name: return nd.attribute[0].t.data_type
        return 2
    act, par, ops = {}, {}, {}
    for nd in g.node: ops[nd.op_type] = ops.get(nd.op_type, 0) + 1
    print("QDQ graph ops:", {k: v for k, v in sorted(ops.items(), key=lambda x: -x[1])[:12]}, flush=True)
    for nd in g.node:
        if nd.op_type not in ("QuantizeLinear", "DequantizeLinear") or len(nd.input) < 2: continue
        x, sn = nd.input[0], nd.input[1]; zn = nd.input[2] if len(nd.input) > 2 else ""
        s = arr(sn); z = arr(zn) if zn else None; t = dt(x, zn) if zn else 2
        if s is None or t not in QR: continue
        s = np.atleast_1d(s).astype(np.float64); z = np.zeros_like(s, dtype=np.int64) if z is None else np.atleast_1d(z).astype(np.int64)
        e = [_enc(a, b, t) for a, b in zip(s, np.broadcast_to(z, s.shape))]
        if nd.op_type == "QuantizeLinear" and x not in init:
            act.setdefault(x, e)                                  # activation: the tensor the Q node reads
        elif x in init:   # float weight -> Q -> DQ (AI Hub keeps float weights) or int weight -> DQ
            if BITS[t] == 32: continue                            # int32 bias: the quantizer derives it
            key = x
            for suf in ("_quantized", "_q", "_int8", "_qdq"):
                if key.endswith(suf): key = key[: -len(suf)]; break
            par[key] = e; par.setdefault(nd.output[0], e)          # weight: keep both the int name and the DQ output name
    json.dump({"activation_encodings": act, "param_encodings": par}, open(out, "w"))
    bw = {}
    for v in act.values(): bw[v[0]["bitwidth"]] = bw.get(v[0]["bitwidth"], 0) + 1
    print(f"AI Hub encodings: {len(act)} activations (bitwidths {bw}), {len(par)} weight names; e.g. act {list(act)[:3]} param {list(par)[:3]}", flush=True)


def merge(aj, ioj, fl, out):
    import onnx
    a = json.load(open(aj)); io = json.load(open(ioj)); g = onnx.load(fl, load_external_data=False).graph
    tn = {o for n in g.node for o in n.output} | {i.name for i in g.input}; wn = {x.name for x in g.initializer}
    act = {k: v for k, v in a["activation_encodings"].items() if k in tn}
    par = {k: v for k, v in a["param_encodings"].items() if k in wn}
    n_io = 0
    for k, v in io.get("activation_encodings", {}).items():
        if k in act and act[k] != v: n_io += 1
        act[k] = v
    for k, v in io.get("param_encodings", {}).items(): par[k] = v
    json.dump({"activation_encodings": act, "param_encodings": par}, open(out, "w"), indent=0)
    na = sum(1 for k in a["activation_encodings"] if k in tn)
    print(f"COVERAGE float graph: {len(tn)} tensors, AI Hub ranges for {na}; {len(wn)} weights, AI Hub ranges for {len(par)}; "
          f"graph I/O from h2l: {len(io.get('activation_encodings', {}))} ({n_io} replaced an AI Hub range)", flush=True)
    if na == 0: sys.exit("PROBLEM: no AI Hub activation name matches the float graph; e.g. float " + str(sorted(tn)[:5]))


if __name__ == "__main__":
    {"fetch": fetch, "enc": enc, "merge": merge}[sys.argv[1]](*sys.argv[2:])
