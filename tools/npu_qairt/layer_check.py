"""Layer-by-layer check (owner 2026-12-12 15:35 UTC "ابدأ لسرعة"): the phone's quantized AR-128 graph dumped per tensor on the
QDC SM8750 (qnn-net-run --debug) vs the float ONNX on onnxruntime, same training row. Prints the first tensor that diverges."""
import json, os, re, sys
import numpy as np


def san(n):
    return re.sub(r"[^A-Za-z0-9_]", "_", n)


def prep(onnx_in, dev_list, out_onnx, sel_out, maxn=400, maxbytes=4e9):
    import onnx
    m = onnx.load(onnx_in, load_external_data=False)
    dev = {}
    for line in open(dev_list):
        parts = line.split(None, 1)
        if len(parts) != 2 or not parts[0].isdigit():
            continue
        p = parts[1].strip().lstrip("./")
        rel = p.split("/", 1)[1] if p.startswith("Result_") and "/" in p else p
        dev[san(rel[:-4] if rel.endswith(".raw") else rel)] = (p, int(parts[0]))
    order, seen = [], set()
    for node in m.graph.node:
        for o in node.output:
            if not o or o in seen:
                continue
            seen.add(o); s = san(o)
            for key in (s, s.lstrip("_"), "_" + s):
                if key in dev:
                    order.append((o, dev[key])); break
    print("onnx tensors", len(seen), "device tensors", len(dev), "matched", len(order))
    if not order:
        print("device names e.g.", list(dev)[:8]); print("onnx names e.g.", [san(x) for x in list(seen)[:8]]); sys.exit(1)
    idx = range(len(order)) if len(order) <= maxn else sorted(set(list(range(150)) + list(np.linspace(150, len(order) - 1, maxn - 150).astype(int))))
    sel, tot = [], 0
    for i in idx:
        o, (p, sz) = order[i]
        if tot + sz > maxbytes:
            continue
        sel.append((int(i), o, p)); tot += sz
    have = {o.name for o in m.graph.output}
    for _, o, _ in sel:
        if o not in have:
            m.graph.output.extend([onnx.ValueInfoProto(name=o)])
    onnx.save(m, out_onnx)
    json.dump(sel, open(sel_out, "w"))
    open(sel_out + ".paths", "w").write("\n".join(p for _, _, p in sel) + "\n")
    print("selected", len(sel), "bytes", tot)


def cmp(onnx_p, input_line, sel_f, devdir):
    import onnxruntime as ort
    sel = json.load(open(sel_f))
    so = ort.SessionOptions(); so.graph_optimization_level = ort.GraphOptimizationLevel.ORT_DISABLE_ALL
    s = ort.InferenceSession(onnx_p, so, providers=["CPUExecutionProvider"])
    files = dict(p.split(":=", 1) for p in input_line.split())
    DT = {"tensor(float)": np.float32, "tensor(float16)": np.float16, "tensor(int64)": np.int64, "tensor(int32)": np.int32}
    feed = {i.name: np.fromfile(files[i.name], np.float32).reshape([d if isinstance(d, int) else 1 for d in i.shape]).astype(DT.get(i.type, np.float32)) for i in s.get_inputs()}
    res = s.run([o for _, o, _ in sel], feed)
    first, n = None, 0
    for (i, o, p), r in zip(sel, res):
        fp = os.path.join(devdir, p)
        if not os.path.exists(fp):
            continue
        f = np.asarray(r, np.float32).ravel(); q = np.fromfile(fp, np.float32)
        if q.size != f.size:
            print(f"{i:5d} size {q.size} vs {f.size} {o}"); continue
        nf, nq = np.linalg.norm(f), np.linalg.norm(q)
        c = float(f @ q / (nf * nq)) if nf > 0 and nq > 0 else (1.0 if nf == nq else 0.0)
        rel = float(np.linalg.norm(q - f) / nf) if nf > 0 else float(nq)
        n += 1
        line = f"{i:5d} cos={c:.4f} rel={rel:.3f} f=[{f.min():.3g},{f.max():.3g}] q=[{q.min():.3g},{q.max():.3g}] {o}"
        if c < 0.98 and np.corrcoef(np.sort(f), np.sort(q))[0, 1] > 0.999:
            line += "  (same values, other memory layout: not an error)"; c = 1.0   # run 49108416390: conv2d dumps are NHWC vs ONNX NCHW
        if first is None and c < 0.98:
            first = line
        if first is None or n % 5 == 0 or c < 0.98 and n < 400:
            print(line)
    print("COMPARED", n); print("FIRST_BAD", first)


def cut(onnx_in, frac, out_onnx, list_in, list_out):
    """Keep the first `frac` of the nodes (topological order) and make every tensor that crosses the cut a graph output,
    so the first layers can be quantized and simulated alone (run 49104168005: the whole 2.3 GB graph does not finalize
    on the x86 HTP simulator with --debug). Weights stay in the same external data files (same folder)."""
    import onnx
    m = onnx.load(onnx_in, load_external_data=False); g = m.graph
    k = max(1, int(len(g.node) * float(frac))); pre, post = g.node[:k], g.node[k:]
    made = {o for n in pre for o in n.output if o}
    used_after = {i for n in post for i in n.input} | {o.name for o in g.output}
    outs = [o for n in pre for o in n.output if o and o in used_after]
    need = {i for n in pre for i in n.input}
    vi = {v.name: v for v in list(g.value_info) + list(g.output)}
    inits = [x for x in g.initializer if x.name in need]
    ins = [x for x in g.input if x.name in need and x.name not in {i.name for i in inits}]
    new = onnx.helper.make_graph(list(pre), g.name + "_cut", ins, [vi.get(o) or onnx.ValueInfoProto(name=o) for o in outs], inits)
    nm = onnx.helper.make_model(new, opset_imports=m.opset_import, ir_version=m.ir_version)
    if any(not o.type.HasField("tensor_type") for o in nm.graph.output):
        inf = {v.name: v for v in onnx.shape_inference.infer_shapes(nm).graph.value_info}
        for o in nm.graph.output:
            if not o.type.HasField("tensor_type") and o.name in inf:
                o.CopyFrom(inf[o.name])
    onnx.save(nm, out_onnx)
    keep = {x.name for x in ins}
    with open(list_out, "w") as f:
        for line in open(list_in):
            f.write(" ".join(p for p in line.split() if p.split(":=", 1)[0] in keep) + "\n")
    print(f"cut: {k}/{len(g.node)} nodes, {len(ins)} inputs, {len(outs)} outputs, {len(inits)} weights; last node {pre[-1].name}")


if __name__ == "__main__":
    {"prep": lambda a: prep(*a), "cut": lambda a: cut(*a), "cmp": lambda a: cmp(a[0], open(a[1]).readline(), a[2], a[3])}[sys.argv[1]](sys.argv[2:])
