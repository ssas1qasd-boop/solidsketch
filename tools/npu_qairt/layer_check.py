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
        if first is None and c < 0.98:
            first = line
        if first is None or n % 5 == 0 or c < 0.98 and n < 400:
            print(line)
    print("COMPARED", n); print("FIRST_BAD", first)


if __name__ == "__main__":
    {"prep": lambda a: prep(*a), "cmp": lambda a: cmp(a[0], open(a[1]).readline(), a[2], a[3])}[sys.argv[1]](sys.argv[2:])
