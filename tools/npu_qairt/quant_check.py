"""quant-check (owner 2026-12-12 12:12 UTC): float vs quantized AR-128 logits for one training row.
compare(): per position top-1 agreement, cosine, and (when every position has logits) next-token accuracy against the row's
own next tokens. A working model predicts many of its training row's next tokens; a broken one ~0."""
import json, sys
import numpy as np

V = 262144


def compare(f, q, ids=None):
    f = np.asarray(f, np.float32).reshape(-1, V); q = np.asarray(q, np.float32).reshape(-1, V)
    fa, qa = f.argmax(1), q.argmax(1)
    cos = (f * q).sum(1) / (np.linalg.norm(f, axis=1) * np.linalg.norm(q, axis=1) + 1e-9)
    fc, qc = f - f.mean(1, keepdims=True), q - q.mean(1, keepdims=True)
    ccos = (fc * qc).sum(1) / (np.linalg.norm(fc, axis=1) * np.linalg.norm(qc, axis=1) + 1e-9)
    r = {"positions": int(f.shape[0]), "top1_agree": float((fa == qa).mean()), "cos_mean": float(cos.mean()),
         "centered_cos_mean": float(ccos.mean()), "float_spread": float((f.max(1) - f.min(1)).mean()),
         "quant_spread": float((q.max(1) - q.min(1)).mean()),
         "quant_rows_corr_last_vs_first": float(np.corrcoef(q[0], q[-1])[0, 1]) if q.shape[0] > 1 else None,
         "float_rows_corr_last_vs_first": float(np.corrcoef(f[0], f[-1])[0, 1]) if f.shape[0] > 1 else None}
    if ids is not None and f.shape[0] == len(ids):
        nxt = np.asarray(ids[1:]); r["float_next_acc"] = float((fa[:-1] == nxt).mean()); r["quant_next_acc"] = float((qa[:-1] == nxt).mean())
    return r, fa, qa


if __name__ == "__main__" and sys.argv[1] == "ort":
    pass
elif __name__ == "__main__":
    md, cf, fr, qr = sys.argv[1:5]
    from transformers import AutoTokenizer
    tok = AutoTokenizer.from_pretrained(md); ids = None
    for line in open(cf, encoding="utf-8"):   # the same first training row trunk_lora.calib used (sample 0, st=0)
        if not line.strip(): continue
        row = json.loads(line); ms = row.get("messages")
        t = tok.apply_chat_template(ms, tokenize=False) if ms else row.get("text", "")
        x = list(tok(t, add_special_tokens=False)["input_ids"])
        if len(x) >= 128: ids = x[:128]; break
    f, q = np.fromfile(fr, np.float32), np.fromfile(qr, np.float32)
    r, fa, qa = compare(f, q, ids)
    print("RESULT", json.dumps(r))
    show = lambda a: [tok.decode([int(i)]) for i in a]
    print("float top1 (last 12 positions):", show(fa[-12:])); print("quant top1 (last 12 positions):", show(qa[-12:]))
    if ids: print("row next tokens (last 12):", show(ids[-11:]))
    for nm, a in (("float", f), ("quant", q)):
        last = a.reshape(-1, V)[-1]; top = np.argsort(-last)[:8]; print(nm, "last-position top8:", [(tok.decode([int(i)]), round(float(last[i]), 2)) for i in top])


def ort_float(onnx_path, input_line, out_raw):
    """Float reference with onnxruntime (run 48973028073: the float DLC does not compose on the QNN CPU backend, Reshape)."""
    import onnxruntime as ort
    so = ort.SessionOptions(); so.graph_optimization_level = ort.GraphOptimizationLevel.ORT_DISABLE_ALL
    s = ort.InferenceSession(onnx_path, so, providers=["CPUExecutionProvider"])
    files = dict(p.split(":=", 1) for p in input_line.split())
    DT = {"tensor(float)": np.float32, "tensor(float16)": np.float16, "tensor(int64)": np.int64, "tensor(int32)": np.int32}
    feed = {i.name: np.fromfile(files[i.name], np.float32).reshape([d if isinstance(d, int) else 1 for d in i.shape]).astype(DT.get(i.type, np.float32)) for i in s.get_inputs()}
    outs = s.get_outputs(); k = next(j for j, o in enumerate(outs) if o.shape and o.shape[-1] == V)
    r = s.run([outs[k].name], feed)[0]; r.astype(np.float32).tofile(out_raw); print("float logits", outs[k].name, r.shape)


if __name__ == "__main__" and sys.argv[1] == "ort":
    ort_float(sys.argv[2], open(sys.argv[3]).readline(), sys.argv[4])
